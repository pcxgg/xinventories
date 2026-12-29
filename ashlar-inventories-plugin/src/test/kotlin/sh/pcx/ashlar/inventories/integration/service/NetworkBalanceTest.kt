package sh.pcx.ashlar.inventories.integration.service

import io.mockk.coEvery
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
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.EconomyConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.SharedSlotService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.SyncService
import sh.pcx.ashlar.inventories.internal.service.SyncSupport
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * Inventory saves write the group's balance as the server has it in memory. On a network two
 * servers share one database, and a balance can change on the other one: an inventory save must
 * never put back an older balance over one another server wrote since.
 *
 * Two servers, "lobby" and "survival", each with its own [StorageService], [EconomyService] and (the
 * lobby) [InventoryService], over one SQLite database. Network sync is the plugin's own wiring
 * ([SyncSupport.onRemoteChange], what Redis delivers to the other servers) on a bus that hands every
 * save's update notice from one server to the other at once.
 */
@DisplayName("Balances on a network: a save never writes back an older balance")
class NetworkBalanceTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var world: World
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val storages = mutableListOf<StorageService>()
    private val survival = Group("survival", worlds = setOf("world"))

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("NetworkBalanceTest"), debug = false)
        world = server.addSimpleWorld("world")
    }

    @AfterEach
    fun tearDown() = runBlocking {
        storages.forEach { it.shutdown() }
        storages.clear()
        scope.cancel()
        MockBukkit.unmock()
    }

    /** One backend of the network. [peer] receives the update notices of this one's saves. */
    private inner class Backend(val id: String, folder: File) {
        var peer: Backend? = null

        /** Balance writes scheduled by [economy], run when the test says (instead of after a second). */
        val scheduled = mutableListOf<suspend () -> Unit>()

        val config = MainConfig(
            storage = StorageConfig(type = StorageType.SQLITE, sqlite = SqliteConfig(file = "data/inventories.db")),
            // Saves wait in the cache for the write-behind, as on a real server (here it never comes
            // during a test): only what a server writes through reaches the other one at once.
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 600),
            features = FeaturesConfig(asyncSaving = true, saveOnWorldChange = true, saveOnGamemodeChange = true),
            economy = EconomyConfig(enabled = true, separateByGroup = true)
        )
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getGroup(any()) } answers { survival.takeIf { it.name == firstArg<String>() } }
            every { getAllGroups() } returns listOf(survival)
            every { getGroupForWorld(any<String>()) } returns survival
            every { getGroupForWorld(any<World>()) } returns survival
            every { getGroupForPlayer(any()) } returns survival
            every { getGroupForPlayer(any(), any()) } returns survival
            every { resolveSettings(any()) } returns survival.settings
        }

        /** Network sync as Redis carries it: this server's saves reach [peer] at once. */
        val sync = mockk<SyncService>(relaxed = true) {
            every { isEnabled } returns true
            every { isReachable } returns true
            every { serverId } returns id
            coEvery { acquireLock(any(), any()) } returns true
            coEvery { readHandoff(any()) } returns null
            every { broadcastUpdate(any(), any(), any()) } answers {
                peer?.let { SyncSupport.onRemoteChange(it.storage, it.economy, firstArg(), secondArg()) }
            }
        }
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder
            every { this@mockk.server } returns this@NetworkBalanceTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                }
            }
            every { configManager.mainConfig } returns this@Backend.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns sync
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { inventories }
            every { serviceManager.economyService } answers { economy }
        }
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope)
        val economy = EconomyService(
            plugin, storage, groupService, { inventories.getCurrentGroup(it) },
            saveSoon = { block -> scheduled += block },
            inBackground = { block -> runBlocking { block() } }
        )
        val inventories = InventoryService(plugin, scope, storage, groupService, mockk<MessageService>(relaxed = true))

        suspend fun start() = also {
            storage.initialize()
            storages += storage
            economy.initialize()
        }

        /** Runs the balance writes scheduled so far, as a second after the change. */
        suspend fun writeBalances() {
            while (scheduled.isNotEmpty()) scheduled.removeAt(0).invoke()
        }

        /** The balance as it is stored now, read past every cache. */
        suspend fun stored(uuid: UUID): Double? {
            storage.onRemoteUpdate(uuid, null)
            return storage.loadPlayerData(uuid, survival.name, null)?.balances?.get(survival.name)
        }
    }

    private suspend fun network(): Pair<Backend, Backend> {
        val folder = File(tempDir.toFile(), "network").apply { mkdirs() }
        val lobby = Backend("lobby", folder).start()
        val other = Backend("survival", folder).start()
        lobby.peer = other
        other.peer = lobby
        return lobby to other
    }

    private fun steve(): PlayerMock = server.addPlayer("Steve").also {
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
    }

    @Test
    @DisplayName("a balance another server set while the player is here survives the next save here")
    fun balanceSetElsewhereWhilePlayerIsHere(): Unit = runBlocking {
        val (lobby, other) = network()
        val player = steve()
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId)
        lobby.economy.setBalance(player.uniqueId, "survival", 100.0)
        lobby.writeBalances()
        assertEquals(100.0, lobby.stored(player.uniqueId))

        // Staff on the other server set the balance of the player, who is on the lobby.
        other.economy.setBalance(player.uniqueId, "survival", 250.0)
        other.writeBalances()
        assertEquals(250.0, other.stored(player.uniqueId))

        // The lobby saves the player (an autosave, /ashinv save, a world change).
        assertTrue(lobby.inventories.saveInventory(player))

        assertEquals(250.0, lobby.stored(player.uniqueId), "the lobby's save wrote back its older balance")
        assertEquals(250.0, lobby.economy.getBalanceAsync(player.uniqueId, "survival"))
        assertEquals(250.0, other.economy.getBalanceAsync(player.uniqueId, "survival"))
    }

    @Test
    @DisplayName("a player back on a server they left keeps the balance they earned on the other one")
    fun balanceChangedOnTheOtherServerWhileAway(): Unit = runBlocking {
        val (lobby, other) = network()
        val player = steve()

        // On the lobby with 100.
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId)
        lobby.economy.setBalance(player.uniqueId, "survival", 100.0)
        lobby.writeBalances()
        lobby.inventories.handlePlayerQuit(player, lobby.inventories.capturePlayerData(player))

        // On survival they earn 150 more.
        other.inventories.handlePlayerJoin(player)
        other.economy.warm(player.uniqueId)
        assertEquals(100.0, other.economy.getBalanceAsync(player.uniqueId, "survival"))
        other.economy.deposit(player.uniqueId, "survival", 150.0)
        other.writeBalances()
        other.inventories.handlePlayerQuit(player, other.inventories.capturePlayerData(player))
        assertEquals(250.0, other.stored(player.uniqueId))

        // Back on the lobby, which still remembers 100 from before.
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId)
        assertEquals(250.0, lobby.economy.getBalanceAsync(player.uniqueId, "survival"))
        assertTrue(lobby.inventories.saveInventory(player))
        assertEquals(250.0, lobby.stored(player.uniqueId), "the lobby's save wrote back its older balance")
    }

    @Test
    @DisplayName("a balance changed here and not written yet is not replaced by another server's save")
    fun pendingLocalChangeIsKept(): Unit = runBlocking {
        val (lobby, other) = network()
        val player = steve()
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId)
        lobby.economy.setBalance(player.uniqueId, "survival", 100.0)
        lobby.writeBalances()

        // A deposit on the lobby that is not written yet, then a save of the other server arrives.
        lobby.economy.deposit(player.uniqueId, "survival", 40.0)
        other.economy.setBalance(player.uniqueId, "survival", 100.0)
        other.writeBalances()

        assertEquals(140.0, lobby.economy.getBalance(player.uniqueId, "survival"))
        lobby.writeBalances()
        assertEquals(140.0, lobby.stored(player.uniqueId))
    }

    @Test
    @DisplayName("a join on a network reads the balance again even when the update notice was missed")
    fun joinRereadsWhenTheNoticeWasMissed(): Unit = runBlocking {
        val (lobby, other) = network()
        val player = steve()
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId)
        lobby.economy.setBalance(player.uniqueId, "survival", 100.0)
        lobby.writeBalances()
        lobby.inventories.handlePlayerQuit(player, lobby.inventories.capturePlayerData(player))

        // Redis lost the other server's notices: the lobby still holds 100 in memory.
        other.peer = null
        other.economy.setBalance(player.uniqueId, "survival", 320.0)
        other.writeBalances()
        lobby.storage.onRemoteUpdate(player.uniqueId, null)
        assertEquals(100.0, lobby.economy.getBalance(player.uniqueId, "survival"))

        // The join (ConnectionListener) reads it again, since network sync is on.
        lobby.inventories.handlePlayerJoin(player)
        lobby.economy.warm(player.uniqueId, refresh = true)
        assertEquals(320.0, lobby.economy.getBalance(player.uniqueId, "survival"))
        assertTrue(lobby.inventories.saveInventory(player))
        assertEquals(320.0, lobby.stored(player.uniqueId))
    }
}
