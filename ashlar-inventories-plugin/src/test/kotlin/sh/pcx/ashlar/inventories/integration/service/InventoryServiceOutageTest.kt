package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.OutageArrivals
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.SharedSlotService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.StorageService.Availability
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.OutageStorage
import java.io.File
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * [InventoryService] while storage cannot be reached (protected mode), over real SQLite storage
 * behind an [OutageStorage], with MockBukkit players: nothing is loaded over, switched or saved
 * over while storage is down, and once it is back each online player is brought to the state they
 * should be in, once, with nothing lost or duplicated.
 */
@DisplayName("InventoryService during a storage outage")
class InventoryServiceOutageTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var worldA: World
    private lateinit var worldB: World
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val storages = mutableListOf<StorageService>()
    private val messages = CopyOnWriteArrayList<String>()

    private val groups = mapOf(
        "alpha" to Group("alpha", worlds = setOf("world_a"), settings = GroupSettings(separateGameModeInventories = true)),
        "beta" to Group("beta", worlds = setOf("world_b"), settings = GroupSettings(separateGameModeInventories = true))
    )

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("InventoryServiceOutageTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldB = server.addSimpleWorld("world_b")
    }

    @AfterEach
    fun tearDown() = runBlocking {
        storages.forEach { it.shutdown() }
        scope.cancel()
        MockBukkit.unmock()
    }

    private val folder: File get() = tempDir.toFile()

    private inner class Fixture {
        val config = MainConfig(
            storage = StorageConfig(type = StorageType.SQLITE, sqlite = SqliteConfig(file = DB)),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false, saveOnWorldChange = true, saveOnGamemodeChange = true)
        )
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getGroup(any()) } answers { groups[firstArg<String>()] }
            every { getGroupForWorld(any<String>()) } answers { groupFor(firstArg()) }
            every { getGroupForWorld(any<World>()) } answers { groupFor(firstArg<World>().name) }
            every { getGroupForPlayer(any()) } answers { groupFor(firstArg<Player>().world.name) }
            every { getGroupForPlayer(any(), any()) } answers { groupFor(secondArg()) }
        }
        val messageService = mockk<MessageService>(relaxed = true) {
            every { send(any(), any(), *anyVararg()) } answers { messages.add(secondArg()) }
        }
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder
            every { this@mockk.server } returns this@InventoryServiceOutageTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                }
            }
            every { configManager.mainConfig } returns this@Fixture.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { service }
        }
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope).apply { reconnectDelayMillis = { 50L } }
        val service = InventoryService(plugin, scope, storage, groupService, messageService)

        private fun groupFor(world: String) = groups.values.first { world in it.worlds }

        /** Starts the storage service on [backend], wired as ServiceManager wires it. */
        suspend fun start(backend: Storage) = also {
            storage.addAvailabilityListener(object : StorageService.AvailabilityListener {
                override suspend fun onRecovered(firstConnect: Boolean) = service.reconcileAfterOutage()
            })
            storage.initialize(backend, File(folder, PendingJournal.FILE_NAME))
            storages += storage
        }
    }

    private lateinit var outage: OutageStorage<Storage>

    private suspend fun fixture(down: Boolean = false): Fixture {
        val fx = Fixture()
        outage = OutageStorage.wrap(Storage::class.java, SqliteStorage(fx.plugin, DB), setOf("shutdown"))
        outage.down = down
        return fx.start(outage.storage())
    }

    private fun player(world: World): PlayerMock = server.addPlayer().also {
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
    }

    private fun PlayerMock.items(): Map<Int, Pair<Material, Int>> =
        (0..35).mapNotNull { slot ->
            inventory.getItem(slot)?.takeIf { !it.type.isAir }?.let { slot to (it.type to it.amount) }
        }.toMap()

    /** What storage holds for [player] in [group] (survival), read through a storage of its own. */
    private suspend fun stored(player: PlayerMock, group: String, mode: GameMode = GameMode.SURVIVAL): Map<Int, Pair<Material, Int>>? {
        val checker = SqliteStorage(Fixture().plugin, DB)
        checker.initialize()
        try {
            return checker.loadPlayerData(player.uniqueId, group, mode)?.mainInventory
                ?.mapValues { it.value.type to it.value.amount }
        } finally {
            checker.shutdown()
        }
    }

    /** Stores [items] as [player]'s [group] inventory before the test starts, as an earlier run did. */
    private suspend fun storeBefore(player: PlayerMock, group: String, items: Map<Int, ItemStack>) {
        val writer = SqliteStorage(Fixture().plugin, DB)
        writer.initialize()
        writer.savePlayerData(PlayerData(player.uniqueId, player.name, group, GameMode.SURVIVAL).apply {
            items.forEach { (slot, item) -> mainInventory[slot] = item }
        })
        writer.shutdown()
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            server.scheduler.performTicks(1)
            Thread.sleep(10)
        }
        // Let anything the reconcile queued on the player's thread run.
        server.scheduler.performTicks(2)
    }

    private fun arrivalsFile() = File(folder, OutageArrivals.FILE_NAME)

    @Test
    fun `down at start - a joining player keeps what they carry, and keeps their outage changes once storage is back`() = runBlocking {
        val player = player(worldA)
        storeBefore(player, "alpha", mapOf(0 to ItemStack(Material.DIAMOND, 5)))
        // What the server itself kept of them since their last visit: the same as their record.
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        val fx = fixture(down = true)
        assertEquals(Availability.CONNECTING, fx.storage.availability)

        fx.service.handlePlayerJoin(player)
        assertNull(fx.service.getCurrentGroup(player), "not loaded")
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), player.items())
        assertEquals(listOf("storage-unavailable-join"), messages)
        await("the arrival on disk") { arrivalsFile().exists() }

        // During the outage: two diamonds go into a chest, some dirt is picked up.
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 3))
        player.inventory.setItem(1, ItemStack(Material.DIRT, 4))
        assertFalse(fx.service.saveInventory(player), "nothing is saved for them meanwhile")

        outage.down = false
        await("storage back and the player loaded") { fx.service.getCurrentGroup(player) == "alpha" && !fx.service.isSwitching(player.uniqueId) }

        val expected = mapOf(0 to (Material.DIAMOND to 3), 1 to (Material.DIRT to 4))
        assertEquals(expected, player.items(), "the two diamonds in the chest are not handed back, the dirt stays")
        assertEquals(expected, stored(player, "alpha"), "and that is what is stored")
        assertEquals(1, messages.count { it == "storage-restored" })
        await("the arrival settled") { !arrivalsFile().exists() }
        assertEquals(0, fx.service.awaitingStorageCount())
    }

    @Test
    fun `down at start - a record changed meanwhile wins, as on a normal join`() = runBlocking {
        val player = player(worldA)
        storeBefore(player, "alpha", mapOf(0 to ItemStack(Material.EMERALD, 2)))
        // The server's own copy is older than the record (another server saved them since).
        player.inventory.setItem(0, ItemStack(Material.STONE, 1))
        val fx = fixture(down = true)

        fx.service.handlePlayerJoin(player)
        assertEquals(mapOf(0 to (Material.STONE to 1)), player.items())

        outage.down = false
        await("storage back and the player loaded") { fx.service.getCurrentGroup(player) == "alpha" && !fx.service.isSwitching(player.uniqueId) }

        assertEquals(mapOf(0 to (Material.EMERALD to 2)), player.items())
        assertEquals(mapOf(0 to (Material.EMERALD to 2)), stored(player, "alpha"))
    }

    @Test
    fun `a new player who joins during the outage and moves on keeps their items in the group they arrived in`() = runBlocking {
        val player = player(worldA)
        player.inventory.setItem(0, ItemStack(Material.IRON_INGOT, 6))
        val fx = fixture(down = true)

        fx.service.handlePlayerJoin(player)
        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        assertEquals(mapOf(0 to (Material.IRON_INGOT to 6)), player.items(), "nothing switched meanwhile")

        outage.down = false
        await("storage back and the player in beta") {
            fx.service.getCurrentGroup(player) == "beta" && !fx.service.isSwitching(player.uniqueId)
        }

        assertEquals(mapOf(0 to (Material.IRON_INGOT to 6)), stored(player, "alpha"), "kept as their alpha inventory")
        assertTrue(player.items().isEmpty(), "and beta starts empty, as a first visit does")
    }

    @Test
    fun `lost mid-run - a world change is held, and done once storage is back`() = runBlocking {
        val player = player(worldA)
        storeBefore(player, "beta", mapOf(0 to ItemStack(Material.EMERALD, 3)))
        val fx = fixture()
        fx.service.handlePlayerJoin(player)
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        outage.down = true
        assertFalse(fx.service.saveInventory(player), "refused: storage is down")
        await("the loss noticed") { fx.storage.availability == Availability.LOST }

        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        assertEquals("alpha", fx.service.getCurrentGroup(player), "held")
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), player.items(), "they keep the alpha inventory")
        assertTrue("storage-unavailable-switch" in messages)

        outage.down = false
        await("switched to beta") { fx.service.getCurrentGroup(player) == "beta" && !fx.service.isSwitching(player.uniqueId) }

        assertEquals(mapOf(0 to (Material.EMERALD to 3)), player.items())
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), stored(player, "alpha"), "the alpha inventory saved once storage was back")
        assertEquals(1, messages.count { it == "storage-restored" })

        // A second recovery pass changes nothing: each player is brought up to date once.
        fx.service.reconcileAfterOutage()
        Thread.sleep(100)
        server.scheduler.performTicks(2)
        assertEquals("beta", fx.service.getCurrentGroup(player))
        assertEquals(mapOf(0 to (Material.EMERALD to 3)), player.items())
        assertEquals(1, messages.count { it == "storage-restored" })
    }

    @Test
    fun `lost mid-run - a gamemode change is held, and its slot switched once storage is back`() = runBlocking {
        val player = player(worldA)
        val fx = fixture()
        fx.service.handlePlayerJoin(player)
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        outage.down = true
        assertFalse(fx.service.saveInventory(player))
        await("the loss noticed") { fx.storage.availability == Availability.LOST }

        player.gameMode = GameMode.CREATIVE
        fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), player.items(), "held: the survival inventory stays")

        outage.down = false
        await("the creative slot loaded") { player.items().isEmpty() && !fx.service.isSwitching(player.uniqueId) }

        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), stored(player, "alpha", GameMode.SURVIVAL), "survival saved")
        assertNull(stored(player, "alpha", GameMode.CREATIVE), "nothing written to creative")
    }

    @Test
    fun `a player who joins and leaves during the outage keeps their changes at the next join, also after a restart`() = runBlocking {
        val player = player(worldA)
        storeBefore(player, "alpha", mapOf(0 to ItemStack(Material.DIAMOND, 5)))
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        val fx = fixture(down = true)

        fx.service.handlePlayerJoin(player)
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 1))
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        await("the arrival on disk") { arrivalsFile().exists() }
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), stored(player, "alpha"), "nothing saved on quit")

        // The server restarts with storage back; the player's own copy still has one diamond.
        runBlocking { fx.storage.shutdown() }
        storages -= fx.storage
        val restarted = fixture(down = false)
        assertEquals(1, restarted.service.arrivals.size, "read back from ${OutageArrivals.FILE_NAME}")

        restarted.service.handlePlayerJoin(player)

        assertEquals(mapOf(0 to (Material.DIAMOND to 1)), player.items(), "the four diamonds put away are not handed back")
        assertEquals(mapOf(0 to (Material.DIAMOND to 1)), stored(player, "alpha"))
        await("the arrival settled") { !arrivalsFile().exists() }
    }

    /** A loaded player in alpha whose move to beta is held by a lost connection, then who quits there. */
    private suspend fun quitInBetaHoldingAlpha(fx: Fixture, player: PlayerMock) {
        fx.service.handlePlayerJoin(player)
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        outage.down = true
        assertFalse(fx.service.saveInventory(player), "refused: storage is down")
        await("the loss noticed") { fx.storage.availability == Availability.LOST }

        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        assertEquals("alpha", fx.service.getCurrentGroup(player), "held")

        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        await("the departure on disk") { arrivalsFile().exists() }
        assertEquals(1, fx.service.arrivals.departureCount)
    }

    @Test
    fun `lost mid-run - a player who quits holding alpha in beta's world and rejoins there before storage is back is not duplicated into beta`() = runBlocking {
        val player = player(worldA)
        val fx = fixture()
        quitInBetaHoldingAlpha(fx, player)

        // Back in beta's world, still during the outage: what they carry is alpha's inventory.
        fx.service.handlePlayerJoin(player)
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), player.items(), "they keep what they carry")
        assertEquals("alpha", fx.service.arrivals[player.uniqueId]?.group, "checked against alpha, the group they hold")
        assertEquals(0, fx.service.arrivals.departureCount)

        outage.down = false
        await("storage back and the player in beta") {
            fx.service.getCurrentGroup(player) == "beta" && !fx.service.isSwitching(player.uniqueId)
        }

        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), stored(player, "alpha"), "the diamonds are alpha's")
        assertTrue(stored(player, "beta").isNullOrEmpty(), "and not beta's too")
        assertTrue(player.items().isEmpty(), "beta starts empty, as a first visit does")
        await("the arrival settled") { !arrivalsFile().exists() }
    }

    @Test
    fun `lost mid-run - a player who quits holding alpha in beta's world and rejoins there after storage is back does not carry alpha into beta`() = runBlocking {
        val player = player(worldA)
        val fx = fixture()
        quitInBetaHoldingAlpha(fx, player)

        // Storage comes back while they are away; the server restarts before they return.
        outage.down = false
        await("storage back") { fx.storage.availability == Availability.CONNECTED && !fx.storage.hasJournalledSaves() }
        runBlocking { fx.storage.shutdown() }
        storages -= fx.storage
        val restarted = fixture(down = false)
        assertEquals(1, restarted.service.arrivals.departureCount, "read back from ${OutageArrivals.FILE_NAME}")

        restarted.service.handlePlayerJoin(player)

        assertEquals("beta", restarted.service.getCurrentGroup(player))
        assertTrue(player.items().isEmpty(), "alpha's diamonds stay in alpha")
        assertEquals(mapOf(0 to (Material.DIAMOND to 5)), stored(player, "alpha"))
        assertEquals(0, restarted.service.arrivals.departureCount)
        await("the departure settled") { !arrivalsFile().exists() }
    }

    private companion object {
        const val DB = "data/inventories.db"
    }
}
