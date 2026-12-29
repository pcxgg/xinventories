package sh.pcx.ashlar.inventories.unit.listener

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.listener.WorldChangeWatcher
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

@DisplayName("WorldChangeWatcher (Folia world changes)")
class WorldChangeWatcherTest {

    /** Runs entity tasks only when [tick] is called, like one server tick. */
    private class TickScheduler : PlatformScheduler {
        private class Pending(val entity: Entity, val retired: Runnable?, val task: Runnable) {
            var cancelled = false
        }

        private var pending = mutableListOf<Pending>()
        var online = true

        fun tick() {
            val due = pending
            pending = mutableListOf()
            due.filterNot { it.cancelled }.forEach { if (online) it.task.run() else it.retired?.run() }
        }

        val scheduled: Int get() = pending.count { !it.cancelled }

        override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle {
            val p = Pending(entity, retired, task)
            pending += p
            return TaskHandle { p.cancelled = true }
        }

        override fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable) =
            runForEntityLater(entity, 0, retired, task)

        override fun runGlobal(task: Runnable) = error("unused")
        override fun runGlobalLater(delayTicks: Long, task: Runnable) = error("unused")
        override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable) = error("unused")
        override fun runAt(location: Location, task: Runnable) = error("unused")
        override fun runAsync(task: Runnable) = error("unused")
        override fun runAsyncLater(delayTicks: Long, task: Runnable) = error("unused")
        override fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable) = error("unused")
        override fun isGlobalThread() = true
        override fun isOwnedByCurrentThread(entity: Entity) = true
        override fun isOwnedByCurrentThread(location: Location) = true
        override fun cancelAll() {}
    }

    private data class Change(val player: Player, val from: World, val last: Location)

    private lateinit var scheduler: TickScheduler
    private lateinit var changes: MutableList<Change>
    private lateinit var watcher: WorldChangeWatcher

    private val overworld = world("world")
    private val nether = world("world_nether")
    private var currentWorld: World = overworld
    private var currentLocation = Location(overworld, 1.0, 64.0, 2.0)
    private val playerId = UUID.randomUUID()
    private val player = mockk<Player>(relaxed = true).also {
        every { it.uniqueId } returns playerId
        every { it.name } returns "pw_test"
        every { it.world } answers { currentWorld }
        every { it.location } answers { currentLocation.clone() }
    }

    private fun world(name: String): World = mockk<World>(relaxed = true).also {
        val uid = UUID.randomUUID()
        every { it.name } returns name
        every { it.uid } returns uid
    }

    private fun moveTo(world: World, x: Double) {
        currentWorld = world
        currentLocation = Location(world, x, 70.0, 0.0)
    }

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("WorldChangeWatcherTest"))
        scheduler = TickScheduler()
        changes = mutableListOf()
        watcher = WorldChangeWatcher({ scheduler }) { p, from, last -> changes += Change(p, from, last) }
    }

    @Test
    fun `reports a world change once, with the world left and the last location seen there`() {
        watcher.start(player, onOwnThread = true)
        scheduler.tick()
        currentLocation = Location(overworld, 5.0, 64.0, 6.0)
        scheduler.tick()
        moveTo(nether, 0.5)
        scheduler.tick()
        scheduler.tick()

        assertEquals(1, changes.size)
        val change = changes.single()
        assertSame(player, change.player)
        assertSame(overworld, change.from)
        assertSame(overworld, change.last.world)
        assertEquals(5.0, change.last.x)
    }

    @Test
    fun `reports each change of a round trip`() {
        watcher.start(player, onOwnThread = true)
        moveTo(nether, 0.5)
        scheduler.tick()
        moveTo(overworld, 1.5)
        scheduler.tick()

        assertEquals(listOf(overworld, nether), changes.map { it.from })
        assertSame(nether, changes[1].last.world)
    }

    @Test
    fun `a player already online is only compared from the first check on`() {
        watcher.start(player)
        moveTo(nether, 0.5)
        scheduler.tick()
        assertTrue(changes.isEmpty(), "the first check only records the world")
        moveTo(overworld, 0.5)
        scheduler.tick()
        assertEquals(listOf(nether), changes.map { it.from })
    }

    @Test
    fun `stop cancels the check and a quit retires it`() {
        watcher.start(player, onOwnThread = true)
        assertEquals(1, watcher.watching)
        watcher.stop(playerId)
        assertEquals(0, scheduler.scheduled)
        moveTo(nether, 0.5)
        scheduler.tick()
        assertTrue(changes.isEmpty())

        watcher.start(player, onOwnThread = true)
        scheduler.online = false
        scheduler.tick()
        assertEquals(0, watcher.watching, "a retired task forgets the player")
        assertEquals(0, scheduler.scheduled)
    }

    @Test
    fun `starting again replaces the earlier watch`() {
        watcher.start(player, onOwnThread = true)
        watcher.start(player, onOwnThread = true)
        assertEquals(1, scheduler.scheduled)
        moveTo(nether, 0.5)
        scheduler.tick()
        assertEquals(1, changes.size)
    }

    @Test
    fun `a failing handler does not stop the watch`() {
        var calls = 0
        watcher = WorldChangeWatcher({ scheduler }) { _, _, _ ->
            calls++
            error("boom")
        }
        watcher.start(player, onOwnThread = true)
        moveTo(nether, 0.5)
        scheduler.tick()
        moveTo(overworld, 0.5)
        scheduler.tick()
        assertEquals(2, calls)
        assertEquals(1, scheduler.scheduled)
    }
}
