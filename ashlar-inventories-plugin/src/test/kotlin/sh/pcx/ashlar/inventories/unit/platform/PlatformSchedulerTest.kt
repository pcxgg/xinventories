package sh.pcx.ashlar.inventories.unit.platform

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler
import io.papermc.paper.threadedregions.scheduler.EntityScheduler
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.EntityDispatcher
import sh.pcx.ashlar.inventories.internal.platform.GlobalDispatcher
import sh.pcx.ashlar.inventories.internal.platform.PlatformKind
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.platform.paper.RegionPlatformScheduler
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

@DisplayName("Platform scheduler")
class PlatformSchedulerTest {

    @Nested
    @DisplayName("Bukkit scheduler (Paper, Spigot)")
    inner class Bukkit {
        private lateinit var server: ServerMock
        private lateinit var plugin: Plugin
        private lateinit var scheduler: BukkitPlatformScheduler

        @BeforeEach
        fun setUp() {
            server = MockBukkit.mock()
            plugin = MockBukkit.createMockPlugin()
            scheduler = BukkitPlatformScheduler(plugin)
        }

        @AfterEach
        fun tearDown() = MockBukkit.unmock()

        @Test
        fun `entity tasks retire at once when nothing can be scheduled`() {
            val player = server.addPlayer()
            // Enabled, but the scheduler refuses (the plugin is being disabled). The kit's
            // SchedulerContractTest covers a plugin that is already disabled, and the rest of the
            // Bukkit scheduler's rules.
            val refusing = mockk<Plugin>(relaxed = true) {
                every { isEnabled } returns true
                every { this@mockk.server.scheduler.runTask(any<Plugin>(), any<Runnable>()) } throws
                    IllegalStateException("Plugin attempted to register task while disabled")
            }
            var retired = false
            assertNull(BukkitPlatformScheduler(refusing).runForEntity(player, { retired = true }) {})
            assertTrue(retired)
        }

        @Test
        fun `the main thread owns everything`() {
            val player = server.addPlayer()
            assertTrue(scheduler.isGlobalThread())
            assertTrue(scheduler.isOwnedByCurrentThread(player))
            assertTrue(scheduler.isOwnedByCurrentThread(player.location))
        }

        @Test
        fun `tasks still waiting for the main thread can be run at once, and each runs only once`() {
            // Seen on the e2e network (Paper 26.3 behind Velocity): a server stopped while a
            // player switched away from it hung in its disable for over 40 s. The save on the way
            // out waited for a task on the main thread, which was blocked in the disable waiting
            // for that save; the next server could not take the player's lock and refused them.
            // The disable now runs such tasks first.
            val player = server.addPlayer()
            val ran = mutableListOf<String>()
            scheduler.runGlobal { ran += "global" }
            scheduler.runForEntity(player, { ran += "retired" }) { ran += "entity" }
            scheduler.runGlobalLater(20) { ran += "later" }

            assertEquals(2, scheduler.runPendingNow())
            assertEquals(listOf("global", "entity"), ran)

            server.scheduler.performTicks(25)
            assertEquals(listOf("global", "entity", "later"), ran, "the server does not run them again")
            assertEquals(0, scheduler.runPendingNow())
        }

        @Test
        fun `Paper and Spigot get the Bukkit scheduler`() {
            assertTrue(PlatformScheduler.create(plugin, PlatformKind.PAPER) is BukkitPlatformScheduler)
            assertTrue(PlatformScheduler.create(plugin, PlatformKind.SPIGOT) is BukkitPlatformScheduler)
        }
    }

    @Nested
    @DisplayName("Folia region scheduler")
    inner class Region {
        private val plugin = mockk<Plugin>(relaxed = true)
        private val global = mockk<GlobalRegionScheduler>(relaxed = true)
        private val async = mockk<AsyncScheduler>(relaxed = true)
        private val entityScheduler = mockk<EntityScheduler>(relaxed = true)
        private val player = mockk<Player>(relaxed = true) { every { scheduler } returns entityScheduler }
        private val scheduler = RegionPlatformScheduler(plugin)

        @BeforeEach
        fun setUp() {
            every { plugin.isEnabled } returns true
            mockkStatic(org.bukkit.Bukkit::class)
            every { org.bukkit.Bukkit.getGlobalRegionScheduler() } returns global
            every { org.bukkit.Bukkit.getAsyncScheduler() } returns async
        }

        @AfterEach
        fun tearDown() = unmockkStatic(org.bukkit.Bukkit::class)

        @Test
        fun `Folia gets the region scheduler`() {
            assertTrue(PlatformScheduler.create(plugin, PlatformKind.FOLIA) is RegionPlatformScheduler)
        }

        @Test
        fun `tasks the halted regions never ran are run by the disable, each only once`() {
            // Seen in the load run on Folia 26.3: a player left in the tick the server stopped. The
            // switch they were in waited for a task on a region that was already halted, and their
            // quit's save waited for that switch until the disable gave up on it.
            val entityTasks = mutableListOf<Consumer<ScheduledTask>>()
            every { entityScheduler.run(plugin, capture(entityTasks), any()) } returns mockk(relaxed = true)
            every { player.isOnline } returns false
            val ran = mutableListOf<String>()
            val stranger = mockk<Player>(relaxed = true) {
                every { scheduler } returns entityScheduler
                every { isOnline } returns true
            }
            every { org.bukkit.Bukkit.isOwnedByCurrentRegion(stranger) } returns false
            // As on a real Folia: the thread that stops the server is not the global region's.
            every { org.bukkit.Bukkit.isGlobalTickThread() } returns false
            every { org.bukkit.Bukkit.isStopping() } returns true
            scheduler.runForEntity(player, { ran += "left" }) { ran += "applied to one who left" }
            scheduler.runForEntity(stranger, { ran += "retired" }) { ran += "another region's" }
            scheduler.runGlobal { ran += "global" }
            scheduler.runGlobalLater(20) { ran += "later" }

            assertEquals(0, scheduler.runPendingNow(), "the regions run their own tasks while the plugin is enabled")
            every { plugin.isEnabled } returns false
            assertEquals(2, scheduler.runPendingNow())
            assertEquals(setOf("left", "global"), ran.toSet())

            every { org.bukkit.Bukkit.isOwnedByCurrentRegion(stranger) } returns true
            assertEquals(1, scheduler.runPendingNow())
            entityTasks.forEach { it.accept(mockk()) }
            assertEquals(listOf("another region's", "global", "left"), ran.sorted(), "nothing runs twice")
        }

        @Test
        fun `entity tasks go to the entity's scheduler with the retired callback`() {
            val consumer = slot<Consumer<ScheduledTask>>()
            val onRetired = slot<Runnable>()
            every { entityScheduler.run(plugin, capture(consumer), capture(onRetired)) } returns mockk(relaxed = true)
            every { player.isOnline } returns true
            var ran = false
            var retired = false
            assertTrue(scheduler.runForEntity(player, { retired = true }) { ran = true } != null)
            consumer.captured.accept(mockk())
            assertTrue(ran)
            // What Folia calls when it retires the task instead (the entity was removed).
            assertTrue(scheduler.runForEntity(player, { retired = true }) {} != null)
            onRetired.captured.run()
            assertTrue(retired)
        }

        @Test
        fun `an entity already removed retires the task at once`() {
            every { entityScheduler.run(plugin, any(), any()) } returns null
            var retired = false
            assertNull(scheduler.runForEntity(player, { retired = true }) {})
            assertTrue(retired)
        }

        @Test
        fun `delays are at least one tick, async delays in milliseconds`() {
            scheduler.runGlobalLater(0) {}
            verify { global.runDelayed(plugin, any(), 1L) }
            scheduler.runForEntityLater(player, -5, null) {}
            verify { entityScheduler.runDelayed(plugin, any(), any(), 1L) }
            scheduler.runAsyncLater(4) {}
            verify { async.runDelayed(plugin, any(), 200L, TimeUnit.MILLISECONDS) }
            scheduler.runAsyncTimer(0, 20) {}
            verify { async.runAtFixedRate(plugin, any(), 0L, 1000L, TimeUnit.MILLISECONDS) }
        }

        @Test
        fun `thread checks ask Folia`() {
            every { org.bukkit.Bukkit.isGlobalTickThread() } returns false
            every { org.bukkit.Bukkit.isOwnedByCurrentRegion(player) } returns true
            assertFalse(scheduler.isGlobalThread())
            assertTrue(scheduler.isOwnedByCurrentThread(player))
        }
    }

    @Nested
    @DisplayName("dispatchers")
    inner class Dispatching {

        /** Runs global tasks on a separate "global" thread and entity tasks on a separate "entity" one. */
        private inner class FakeScheduler(var entityGone: Boolean = false, var refuse: Boolean = false) :
            PlatformScheduler by mockk(relaxed = true) {
            val globalThread = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "global") }
            val entityThread = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "entity") }

            override fun runGlobal(task: Runnable): TaskHandle {
                if (refuse) throw IllegalStateException("disabled")
                globalThread.execute(task)
                return TaskHandle {}
            }

            override fun runForEntity(entity: org.bukkit.entity.Entity, retired: Runnable?, task: Runnable): TaskHandle? {
                if (refuse) throw IllegalStateException("disabled")
                entityThread.execute { if (entityGone) retired?.run() else task.run() }
                return TaskHandle {}
            }

            override fun isGlobalThread() = Thread.currentThread().name.startsWith("global")
            override fun isOwnedByCurrentThread(entity: org.bukkit.entity.Entity) =
                Thread.currentThread().name.startsWith("entity")
        }

        private val player = mockk<Player>(relaxed = true) { every { uniqueId } returns UUID(0, 1) }

        /** The thread name without the " @coroutine#n" debug suffix. */
        private fun threadName() = Thread.currentThread().name.substringBefore(" @")

        @Test
        fun `entity work runs on the entity's thread`() = runBlocking {
            val fake = FakeScheduler()
            val thread = withContext(EntityDispatcher(fake, player)) { threadName() }
            assertEquals("entity", thread)
        }

        @Test
        fun `once the entity is gone work continues on the global thread`() = runBlocking {
            val fake = FakeScheduler(entityGone = true)
            val thread = withContext(EntityDispatcher(fake, player)) { threadName() }
            assertEquals("global", thread)
        }

        @Test
        fun `while disabling work runs in place instead of hanging`() = runBlocking {
            val fake = FakeScheduler(refuse = true)
            val ran = async(Dispatchers.IO) {
                withContext(EntityDispatcher(fake, player)) { "entity" } +
                    withContext(GlobalDispatcher(fake)) { "global" }
            }
            assertEquals("entityglobal", ran.await())
        }

        @Test
        fun `global work runs on the global thread`() = runBlocking {
            val fake = FakeScheduler()
            assertEquals("global", withContext(GlobalDispatcher(fake)) { threadName() })
        }

        @Test
        fun `dispatchers for the same player are equal, so switching between them does not dispatch`() {
            val fake = FakeScheduler()
            val other = mockk<Player>(relaxed = true) { every { uniqueId } returns UUID(0, 2) }
            assertEquals(EntityDispatcher(fake, player), EntityDispatcher(fake, player))
            assertNotEquals(EntityDispatcher(fake, player), EntityDispatcher(fake, other))
        }
    }
}
