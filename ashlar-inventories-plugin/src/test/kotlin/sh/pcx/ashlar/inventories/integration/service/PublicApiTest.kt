package sh.pcx.ashlar.inventories.integration.service

import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent as SwitchModel
import sh.pcx.ashlar.inventories.internal.service.RestrictionService
import sh.pcx.ashlar.inventories.internal.model.RestrictionViolationAction
import sh.pcx.ashlar.inventories.internal.model.RestrictionMode
import sh.pcx.ashlar.inventories.internal.model.RestrictionConfig
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.java.JavaPlugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.api.AshlarInventoriesApi
import sh.pcx.ashlar.inventories.api.NotRunningException
import sh.pcx.ashlar.inventories.api.StorageUnavailableException
import sh.pcx.ashlar.inventories.api.SwitchResult
import sh.pcx.ashlar.inventories.api.event.GroupChangeEvent
import sh.pcx.ashlar.inventories.api.event.InventorySwitchEvent
import sh.pcx.ashlar.inventories.api.event.PlayerDataModifyEvent
import sh.pcx.ashlar.inventories.api.event.TemporaryGroupAssignEvent
import sh.pcx.ashlar.inventories.internal.api.ApiEvents
import sh.pcx.ashlar.inventories.internal.api.AshlarInventoriesApiImpl
import sh.pcx.ashlar.inventories.internal.api.PublicReads
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.ops.Operations
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.WorldMembership
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.StoredRecords
import sh.pcx.ashlar.inventories.internal.service.TemporaryGroupService
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.math.BigDecimal
import java.nio.file.Path
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.function.BiFunction
import java.util.function.Consumer
import java.util.function.Function
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * The Java API, its events and the broker's operations over the real inventory and storage services
 * (YAML in a temp directory) with MockBukkit players.
 */
@DisplayName("Public API and operations over real storage")
class PublicApiTest {

    @TempDir
    lateinit var tempDir: Path

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private val groups = mapOf(
        "alpha" to Group("alpha", worlds = setOf("world_a"), settings = GroupSettings()),
        "beta" to Group("beta", worlds = setOf("world_b"), settings = GroupSettings())
    )

    private lateinit var server: ServerMock
    private lateinit var worldA: World
    private lateinit var worldB: World
    private lateinit var host: JavaPlugin
    private lateinit var plugin: MockedPlugin
    private lateinit var storage: StorageService
    private lateinit var service: InventoryService
    private lateinit var events: ApiEvents
    private lateinit var api: AshlarInventoriesApiImpl
    private lateinit var ops: Operations
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var ownsPlayers = true

    @BeforeEach
    fun setUp() = runBlocking {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("PublicApiTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldB = server.addSimpleWorld("world_b")
        host = MockBukkit.createMockPlugin("Consumer")

        fun groupFor(world: String) = groups.values.first { world in it.worlds }
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getAllGroups() } returns groups.values.toList()
            every { getGroup(any()) } answers { groups[firstArg<String>()] }
            every { getGroupForWorld(any<String>()) } answers { groupFor(firstArg()) }
            every { getGroupForWorld(any<World>()) } answers { groupFor(firstArg<World>().name) }
            every { getGroupForPlayer(any()) } answers { groupFor(firstArg<Player>().world.name) }
            every { getGroupForPlayer(any(), any()) } answers { groupFor(secondArg()) }
            every { dependsOnPlayer(any()) } returns false
            every { worldsOf(any()) } answers { firstArg<Group>().worlds }
            every { membership } returns WorldMembership(null)
        }
        val config = MainConfig(
            storage = StorageConfig(type = StorageType.YAML),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false, saveOnWorldChange = true, saveOnGamemodeChange = true)
        )
        plugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns File(tempDir.toFile(), "data").apply { mkdirs() }
            every { this@mockk.server } returns this@PublicApiTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = ownsPlayers
                }
            }
            every { configManager.mainConfig } returns config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.inventoryService } answers { service }
            every { serviceManager.storageService } answers { storage }
        }
        storage = spyk(StorageService(plugin, scope))
        storage.initialize()
        service = InventoryService(plugin, scope, storage, groupService, mockk(relaxed = true))
        val reads = PublicReads(plugin)
        events = ApiEvents().also { it.register(host) }
        api = AshlarInventoriesApiImpl(plugin, reads, events).also { it.register() }
        ops = Operations(plugin, reads)
        events.onGroupChange = ops::groupChanged
    }

    @AfterEach
    fun tearDown() = runBlocking {
        ops.stop()
        storage.shutdown()
        scope.cancel()
        MockBukkit.unmock()
    }

    private fun join(world: World = worldA): PlayerMock = server.addPlayer().also {
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
        runBlocking { service.handlePlayerJoin(it) }
        server.scheduler.performTicks(2)
    }

    private fun <T> CompletionStage<T>.get(): T = toCompletableFuture().get(10, TimeUnit.SECONDS)

    private fun PlayerMock.count(material: Material) =
        inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }

    private fun storedCount(player: UUID, group: String, material: Material) = runBlocking {
        storage.clearCache()
        storage.loadPlayerData(player, group, GameMode.SURVIVAL)?.mainInventory?.values?.filter { it.type == material }?.sumOf { it.amount }
    }

    private fun corrupt(player: UUID, group: String) {
        val folder = File(tempDir.toFile(), "data/data/players/$player").apply { mkdirs() }
        File(folder, "${group}_SURVIVAL.yml").writeText("uuid: [broken")
        File(folder, "$group.yml").writeText("uuid: [broken")
        storage.clearCache()
    }

    private fun failure(stage: CompletionStage<*>): Throwable =
        assertThrows(ExecutionException::class.java) { stage.toCompletableFuture().get(10, TimeUnit.SECONDS) }.cause!!

    // ---- the Java API ------------------------------------------------------------------------

    @Test
    fun `a switch stores what they carry, gives them the other inventory and is told in order`() {
        val player = join()
        player.inventory.setItem(3, ItemStack(Material.DIAMOND, 5))
        val heard = CopyOnWriteArrayList<String>()
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(e: InventorySwitchEvent) {
                heard += "switch ${e.from.name()}>${e.to.name()} ${e.reason} carrying ${e.current.items().values.sumOf { it.amount }}"
            }

            @EventHandler
            fun on(e: GroupChangeEvent) { heard += "change ${e.from.get().name()}>${e.to.name()}" }
        }, host)

        val result = api.switchInventory(host, player.uniqueId, "beta").get()

        assertEquals(SwitchResult.Status.SWITCHED, result.status())
        assertTrue(result.holdsGroup())
        assertEquals(0, player.count(Material.DIAMOND))
        assertEquals(5, storedCount(player.uniqueId, "alpha", Material.DIAMOND))
        assertEquals("beta", api.currentGroup(player.uniqueId).get().name())
        assertEquals(listOf("switch alpha>beta PLUGIN carrying 5", "change alpha>beta"), heard)
        verify { plugin.serviceManager.auditService?.logPluginAction("Consumer", player.uniqueId, player.name, any(), "beta", any()) }
        assertEquals(SwitchResult.Status.ALREADY_THERE, api.switchInventory(host, player.uniqueId, "beta").get().status())
    }

    @Test
    fun `a cancelled switch leaves everything and carries the reason to the caller`() {
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(e: InventorySwitchEvent) {
                e.isCancelled = true
                e.setCancelReason("in a fight")
            }
        }, host)

        val result = api.switchInventory(host, player.uniqueId, "beta").get()

        assertEquals(SwitchResult.Status.REFUSED, result.status())
        assertEquals(Optional.of("in a fight"), result.reason())
        assertFalse(result.holdsGroup())
        assertEquals(5, player.count(Material.DIAMOND))
        assertEquals("alpha", api.currentGroup(player.uniqueId).get().name())
        assertNull(storedCount(player.uniqueId, "beta", Material.DIAMOND))
    }

    @Test
    fun `a switch that cannot be made names why and moves nothing`() {
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        assertEquals(SwitchResult.Status.UNKNOWN_GROUP, api.switchInventory(host, player.uniqueId, "nowhere").get().status())
        assertEquals(SwitchResult.Status.NOT_ONLINE, api.switchInventory(host, UUID.randomUUID(), "beta").get().status())

        corrupt(player.uniqueId, "beta")
        assertEquals(SwitchResult.Status.REFUSED, api.switchInventory(host, player.uniqueId, "beta").get().status())

        every { storage.isAvailable } returns false
        assertInstanceOf(StorageUnavailableException::class.java, failure(api.switchInventory(host, player.uniqueId, "beta")))
        assertTrue(api.isHeld(player.uniqueId))
        assertEquals(5, player.count(Material.DIAMOND))
    }

    @Test
    fun `a player whose inventory was not loaded is held and is not switched`() {
        val player = server.addPlayer().also { it.teleport(worldA.spawnLocation) }
        corrupt(player.uniqueId, "alpha")
        runBlocking { service.handlePlayerJoin(player) }

        assertTrue(api.isHeld(player.uniqueId))
        assertTrue(api.currentGroup(player.uniqueId).isEmpty)
        assertTrue(api.currentSnapshot(player).isEmpty)
        assertEquals(SwitchResult.Status.HELD, api.switchInventory(host, player.uniqueId, "beta").get().status())
    }

    @Test
    fun `a record that cannot be read is a failure, never an empty answer`() {
        val nobody = UUID.randomUUID()
        assertTrue(api.snapshot(nobody, "alpha").get().isEmpty)
        corrupt(nobody, "alpha")
        assertInstanceOf(StorageUnavailableException::class.java, failure(api.snapshot(nobody, "alpha")))
        assertInstanceOf(StorageUnavailableException::class.java, failure(api.snapshot(nobody, "alpha", GameMode.SURVIVAL)))
    }

    @Test
    fun `a snapshot is a copy - changing it changes neither the player nor the record`() {
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        api.currentSnapshot(player).get().items().values.first().amount = 60
        assertEquals(5, player.count(Material.DIAMOND))
        assertTrue(runBlocking { service.saveInventory(player, "alpha") })
        api.snapshot(player.uniqueId, "alpha", GameMode.SURVIVAL).get().get().items().values.first().amount = 60
        assertEquals(5, api.snapshot(player.uniqueId, "alpha", GameMode.SURVIVAL).get().get().items().values.first().amount)
    }

    @Test
    fun `calls that need the player's thread refuse another one`() {
        val player = join()
        ownsPlayers = false
        assertThrows(IllegalStateException::class.java) { api.currentSnapshot(player) }
        assertThrows(IllegalStateException::class.java) { api.groupFor(player, worldB) }
        assertThrows(IllegalStateException::class.java) { api.lock(host, player.uniqueId, "x") }
        assertThrows(IllegalArgumentException::class.java) { api.lock(host, player.uniqueId, "x", Duration.ZERO) }
    }

    @Test
    fun `an instance kept past a stop says so everywhere, and the service is gone`() {
        val player = join()
        assertTrue(AshlarInventoriesApi.find().isPresent)
        api.unregister()
        assertTrue(AshlarInventoriesApi.find().isEmpty)
        assertThrows(NotRunningException::class.java) { AshlarInventoriesApi.get() }
        assertThrows(NotRunningException::class.java) { api.groups() }
        assertInstanceOf(NotRunningException::class.java, failure(api.switchInventory(host, player.uniqueId, "beta")))
    }

    // ---- stored records ----------------------------------------------------------------------

    @Test
    fun `a stored change is refused for the group an online player holds, allowed for another`() = runBlocking {
        val player = join()
        val records = StoredRecords(plugin)
        var ran = 0
        val refused = runCatching { records.change(player.uniqueId, "alpha") { ran++ } }.exceptionOrNull()
        assertEquals("failure-record-in-use", assertInstanceOf(LocalizedException::class.java, refused).key)
        assertEquals(0, ran)
        records.change(player.uniqueId, "beta") { ran++ }
        records.change(UUID.randomUUID(), "alpha") { ran++ }
        assertEquals(2, ran)
    }

    @Test
    fun `a plugin hears of a stored change off the server thread and can refuse it`() = runBlocking {
        val records = StoredRecords(plugin)
        val someone = UUID.randomUUID()
        val after = PlayerData(someone, "Someone", "alpha", GameMode.SURVIVAL).apply { mainInventory[0] = ItemStack(Material.DIAMOND, 2) }
        var asked = 0
        records.announce(someone, "alpha", "staff", after) { asked++; null }
        assertEquals(0, asked, "nothing is read for an event nobody hears")

        val heard = CopyOnWriteArrayList<String>()
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(e: PlayerDataModifyEvent) {
                heard += "${e.isAsynchronous} ${e.before.isPresent} ${e.after.get().items().values.sumOf { it.amount }} ${e.modifiedBy}"
                e.isCancelled = true
                e.setCancelReason("no")
            }
        }, host)
        val refused = runCatching { records.announce(someone, "alpha", "staff", after) { null } }.exceptionOrNull()
        assertEquals("failure-record-refused", assertInstanceOf(LocalizedException::class.java, refused).key)
        assertEquals(listOf("true false 2 staff"), heard)
    }

    // ---- temporary groups --------------------------------------------------------------------

    @Test
    fun `a temporary group that could not be entered is taken back, and one that ends gives the items back`() {
        val temporary = TemporaryGroupService(plugin, scope, storage, plugin.serviceManager.groupService, service, mockk(relaxed = true))
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        corrupt(player.uniqueId, "beta")
        runBlocking {
            assertTrue(temporary.assignTemporaryGroup(player, "beta", Duration.ofMinutes(5), "staff").isFailure)
            assertFalse(temporary.hasTemporaryGroup(player.uniqueId))
            assertEquals(5, player.count(Material.DIAMOND))

            File(tempDir.toFile(), "data/data/players/${player.uniqueId}").listFiles()!!.filter { it.name.startsWith("beta") }.forEach { it.delete() }
            storage.clearCache()
            assertTrue(temporary.assignTemporaryGroup(player, "beta", Duration.ofMinutes(5), "staff").isSuccess)
            assertEquals(0, player.count(Material.DIAMOND))
            assertEquals("alpha", temporary.getAssignment(player.uniqueId)!!.originalGroup)
            player.inventory.setItem(1, ItemStack(Material.DIRT, 9))

            assertTrue(temporary.removeTemporaryGroup(player.uniqueId))
        }
        assertEquals(5, player.count(Material.DIAMOND))
        assertEquals(0, player.count(Material.DIRT))
        assertEquals(9, storedCount(player.uniqueId, "beta", Material.DIRT))
    }

    @Test
    fun `a temporary group refused by a plugin changes nothing`() {
        val temporary = TemporaryGroupService(plugin, scope, storage, plugin.serviceManager.groupService, service, mockk(relaxed = true))
        val player = join()
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(e: TemporaryGroupAssignEvent) { e.isCancelled = true }
        }, host)
        assertTrue(runBlocking { temporary.assignTemporaryGroup(player, "beta", Duration.ofMinutes(5), "staff") }.isFailure)
        assertFalse(temporary.hasTemporaryGroup(player.uniqueId))
        assertEquals("alpha", api.currentGroup(player.uniqueId).get().name())
    }

    // ---- the broker's operations -------------------------------------------------------------

    /** What the broker is given, as it crosses to the other plugins. */
    private fun wire(): Map<String, Map<*, *>> = ops.offers().associate { offer ->
        offer.op() to offer.javaClass.getDeclaredMethod("verbs").apply { isAccessible = true }.invoke(offer) as Map<*, *>
    }

    @Suppress("UNCHECKED_CAST")
    private fun <F> verb(op: String, verb: String): F = wire().getValue(op)[verb] as F

    @Test
    fun `playergroup answers as the API does, without nulls on the wire`() {
        val player = join()
        val of: Function<UUID, Map<String, Any>> = verb("ashinv.playergroup.v1", "of")
        val wouldHold: BiFunction<UUID, String, Map<String, Any>> = verb("ashinv.playergroup.v1", "wouldHold")

        assertEquals(mapOf("inventoryGroup" to api.currentGroup(player.uniqueId).get().name(), "held" to false), of.apply(player.uniqueId))
        assertEquals(mapOf("held" to false), of.apply(UUID.randomUUID()), "offline: no group, nothing held")
        every { storage.isAvailable } returns false
        assertEquals(api.isHeld(player.uniqueId), of.apply(player.uniqueId)["held"])
        every { storage.isAvailable } returns true

        assertEquals(mapOf("inventoryGroup" to api.groupFor(player, worldB).name()), wouldHold.apply(player.uniqueId, worldB.name))
        assertEquals(emptyMap<String, Any>(), wouldHold.apply(player.uniqueId, "minecraft:nowhere"))
        ownsPlayers = false
        every { plugin.serviceManager.groupService.dependsOnPlayer("world_b") } returns true
        assertEquals(emptyMap<String, Any>(), wouldHold.apply(player.uniqueId, worldB.name), "not told rather than guessed")
    }

    private val YES = mapOf("ok" to true, "reason" to "", "text" to "")

    private fun prepare(player: UUID, to: String): Map<String, Any> {
        val prepare: Function<Map<String, Any>, CompletionStage<Map<String, Any>>> = verb("ashinv.handoff.v1", "prepare")
        return prepare.apply(mapOf("player" to player, "from" to "minecraft:world_a", "to" to to, "explicit" to true)).get()
    }

    @Test
    fun `a hand-off stores what they carry before it says yes`() {
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        assertEquals(YES, prepare(player.uniqueId, worldA.name))
        assertNull(storedCount(player.uniqueId, "alpha", Material.DIAMOND)?.takeIf { it > 0 }, "the same group: nothing to hand off")
        assertEquals(YES, prepare(player.uniqueId, worldB.name))
        assertEquals(5, storedCount(player.uniqueId, "alpha", Material.DIAMOND))
        assertEquals(5, player.count(Material.DIAMOND), "they keep carrying it until they move")
        assertEquals("alpha", api.currentGroup(player.uniqueId).get().name())
    }

    @Test
    fun `a hand-off that is not certain says no and why`() {
        val player = join()
        fun reason(player: UUID, to: String = worldB.name) = prepare(player, to).also { assertEquals(false, it["ok"]) }["reason"]
        assertEquals("offline", reason(UUID.randomUUID()))
        assertEquals("unknown-world", reason(player.uniqueId, "minecraft:nowhere"))

        coEvery { storage.flushPlayer(any()) } returns false
        assertEquals("not-saved", reason(player.uniqueId))
        coEvery { storage.flushPlayer(any()) } returns true

        every { storage.isAvailable } returns false
        assertEquals("storage-down", reason(player.uniqueId))
        every { storage.isAvailable } returns true

        corrupt(player.uniqueId, "beta")
        assertEquals("unreadable", reason(player.uniqueId))

        val held = server.addPlayer().also { it.teleport(worldA.spawnLocation) }
        corrupt(held.uniqueId, "alpha")
        runBlocking { service.handlePlayerJoin(held) }
        assertEquals("busy", reason(held.uniqueId))
        assertTrue(setOf("offline", "unknown-world", "not-saved", "storage-down", "unreadable", "busy") == Operations.REASONS.toSet())
    }

    @Test
    fun `a request without a player is refused, not guessed`() {
        val prepare: Function<Map<String, Any>, CompletionStage<Map<String, Any>>> = verb("ashinv.handoff.v1", "prepare")
        assertThrows(IllegalArgumentException::class.java) { prepare.apply(mapOf("from" to "a", "to" to "b")) }
        assertThrows(IllegalArgumentException::class.java) { prepare.apply(mapOf("player" to "Steve", "from" to "a", "to" to "b")) }
    }

    @Test
    fun `a group balance is absent where money is not kept by group, and a failure is never 0`() {
        val balance: Function<Map<String, Any>, CompletionStage<Map<String, Any>>> = verb("ashinv.groupbalance.v1", "balance")
        val someone = UUID.randomUUID()
        fun ask(group: String, vararg more: Pair<String, Any>) = balance.apply(mapOf("player" to someone, "inventoryGroup" to group, *more))
        val economy = plugin.serviceManager.economyService
        every { economy.hasGroupEconomy(any()) } returns false
        assertEquals(emptyMap<String, Any>(), ask("alpha").get())

        every { economy.hasGroupEconomy("alpha") } returns true
        every { economy.cachedBalance(any(), "alpha") } returns 12.5
        assertEquals(mapOf("balance" to BigDecimal.valueOf(12.5)), ask("alpha").get())
        assertEquals(api.balance(someone, "alpha").get().get(), ask("alpha").get()["balance"])
        assertEquals(emptyMap<String, Any>(), ask("beta").get())
        assertInstanceOf(IllegalArgumentException::class.java, failure(ask("alpha", "currency" to "gems")))
        every { economy.cachedBalance(any(), "alpha") } returns null
        corrupt(someone, "alpha")
        failure(ask("alpha"))
    }

    @Test
    fun `a move within the group is allowed while a switch still finishes`() {
        val player = join()
        val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
        val busy = scope.async { service.switchGuard.withLock(player.uniqueId) { finished.await() } }
        await { service.isSwitching(player.uniqueId) }
        assertEquals(YES, prepare(player.uniqueId, worldA.name))
        assertEquals("busy", prepare(player.uniqueId, worldB.name)["reason"])
        finished.complete(Unit)
        runBlocking { busy.await() }
    }

    @Test
    fun `a playergroup listener hears changes in order until it stops, and one that throws harms nobody`() {
        val player = join()
        val listen: java.util.function.BiConsumer<String, java.util.function.Consumer<Map<String, Any>>> = verb("ashinv.playergroup.v1", "listen")
        val unlisten: java.util.function.Consumer<String> = verb("ashinv.playergroup.v1", "unlisten")
        val heard = CopyOnWriteArrayList<Map<String, Any>>()
        listen.accept("Test:broken") { error("a broken listener") }
        listen.accept("Test:good") { heard += it }
        api.switchInventory(host, player.uniqueId, "beta").get()
        api.switchInventory(host, player.uniqueId, "alpha").get()
        await { heard.size == 2 }
        assertEquals(
            listOf(
                mapOf("player" to player.uniqueId, "from" to "alpha", "to" to "beta"),
                mapOf("player" to player.uniqueId, "from" to "beta", "to" to "alpha")
            ), heard
        )
        unlisten.accept("Test:good")
        api.switchInventory(host, player.uniqueId, "beta").get()
        Thread.sleep(200)
        assertEquals(2, heard.size)
    }

    private fun await(done: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!done()) {
            check(System.nanoTime() < end) { "not within 10 seconds" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `a last location is empty when none is stored and a failure when it cannot be read`() {
        val of: BiFunction<UUID, String, CompletionStage<Map<String, Any>>> = verb("ashinv.lastlocation.v1", "of")
        val someone = UUID.randomUUID()
        assertEquals(emptyMap<String, Any>(), of.apply(someone, "alpha").get())
        corrupt(someone, "alpha")
        failure(of.apply(someone, "alpha"))
    }

    // ---- what a refused or asked-for switch does to the items --------------------------------

    /** alpha takes TNT away from everybody who leaves it. */
    private fun stripTnt() {
        groups.getValue("alpha").restrictions = RestrictionConfig(
            mode = RestrictionMode.NONE, stripOnExit = listOf("TNT"), onViolation = RestrictionViolationAction.REMOVE
        )
        val restrictions = RestrictionService(plugin, scope, mockk(relaxed = true))
        every { plugin.serviceManager.restrictionService } returns restrictions
    }

    private fun moveToBeta(player: PlayerMock) = runBlocking {
        player.teleport(worldB.spawnLocation)
        service.handleWorldChange(player, "world_a", "world_b")
        server.scheduler.performTicks(2)
    }

    @Test
    fun `items a group takes away stay with a player whose switch a plugin refuses, and go when it happens`() {
        stripTnt()
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.TNT, 7))
        player.inventory.setItem(1, ItemStack(Material.DIAMOND, 5))
        var refuse = true
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(e: InventorySwitchEvent) {
                assertEquals(7, player.count(Material.TNT), "nothing is taken before the event")
                e.isCancelled = refuse
            }
        }, host)
        moveToBeta(player)
        assertEquals(7 to 5, player.count(Material.TNT) to player.count(Material.DIAMOND))

        refuse = false
        moveToBeta(player)
        assertEquals(0 to 0, player.count(Material.TNT) to player.count(Material.DIAMOND))
        assertEquals(5, storedCount(player.uniqueId, "alpha", Material.DIAMOND))
        assertEquals(0, storedCount(player.uniqueId, "alpha", Material.TNT))
    }

    @Test
    fun `items a group takes away stay with a player whose other inventory cannot be read`() {
        stripTnt()
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.TNT, 7))
        corrupt(player.uniqueId, "beta")
        moveToBeta(player)
        assertEquals("alpha", service.getCurrentGroup(player))
        assertEquals(7, player.count(Material.TNT))
    }

    @Test
    fun `a switch somebody asked for stores the old inventory even with save-on-world-change off`() {
        val config = plugin.configManager.mainConfig
        every { plugin.configManager.mainConfig } returns config.copy(features = config.features.copy(saveOnWorldChange = false))
        val player = join()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        runBlocking {
            assertEquals(InventoryService.SwitchOutcome.SWITCHED,
                service.switchTo(player, groups.getValue("beta"), SwitchModel.SwitchReason.API))
        }
        assertEquals(0, player.count(Material.DIAMOND))
        assertEquals(5, storedCount(player.uniqueId, "alpha", Material.DIAMOND))
    }

    @Test
    fun `a record loaded for a change that is then dropped is as it was`() = runBlocking {
        val someone = UUID.randomUUID()
        storage.savePlayerData(PlayerData(someone, "Someone", "alpha", GameMode.SURVIVAL).apply { mainInventory[0] = ItemStack(Material.DIAMOND, 2) })
        storage.loadPlayerDataForUpdate(someone, "alpha", GameMode.SURVIVAL)!!.clearInventory()
        assertEquals(2, storage.loadPlayerData(someone, "alpha", GameMode.SURVIVAL)!!.mainInventory[0]!!.amount)
    }

    @Test
    fun `saves and loads that reach storage are counted and timed for the statistics`() = runBlocking {
        val calls = CopyOnWriteArrayList<Triple<Boolean, Int, Boolean>>()
        storage.onStorageCall = { save, records, ms, ok -> assertTrue(ms >= 0); calls += Triple(save, records, ok) }
        val someone = UUID.randomUUID()
        storage.savePlayerDataImmediate(PlayerData(someone, "Someone", "alpha", GameMode.SURVIVAL))
        storage.clearCache()
        storage.loadPlayerData(someone, "alpha", GameMode.SURVIVAL)
        corrupt(someone, "beta")
        storage.loadPlayerData(someone, "beta", GameMode.SURVIVAL)
        assertEquals(listOf(Triple(true, 1, true), Triple(false, 1, true), Triple(false, 1, false)), calls)

        val metrics = sh.pcx.ashlar.inventories.internal.service.MetricsService(plugin, scope)
        calls.forEach { (save, records, ok) -> metrics.recordStorage(save, records, 6, ok) }
        val seen = metrics.getPerformanceMetrics()
        assertEquals(listOf(1L, 2L, 1L), listOf(seen.totalSaves, seen.totalLoads, seen.totalErrors))
        assertEquals(6.0, seen.avgSaveTimeMs)
    }
}
