package sh.pcx.ashlar.inventories.integration.service

import io.mockk.Runs
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bukkit.entity.Entity
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import redis.clients.jedis.Jedis
import redis.embedded.RedisServer
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.NetworkSyncConfig
import sh.pcx.ashlar.inventories.internal.config.TransferLockSyncConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.HandoffRecord
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.HANDOFF_KEY_PREFIX
import sh.pcx.ashlar.inventories.internal.service.HeartbeatConfig
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.LockInfo
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.RedisConfig
import sh.pcx.ashlar.inventories.internal.service.RedisSyncService
import sh.pcx.ashlar.inventories.internal.service.STOPPED_KEY_PREFIX
import sh.pcx.ashlar.inventories.internal.service.ServiceManager
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.SyncConfig
import sh.pcx.ashlar.inventories.internal.service.TransferLockConfig
import sh.pcx.ashlar.inventories.internal.service.lockWaitMillis
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The plugin's disable on a network (Redis sync): a server that stops while a player's quit is
 * still writing their saves hands the player over before Redis is closed.
 *
 * Found by the proxy network spec (Paper 26.3 behind Velocity, a real Redis), 2026-12-09: the lobby
 * stopped while a player switched away from it. The disable closed Redis while the quit's save
 * was still being written; the quit then failed to store its handoff record ("not connected to
 * Redis"), kept the lock for a retry, and the disable cancelled the retry. Runs here against a real
 * (embedded) Redis, the quit held in its storage write until the disable has begun.
 */
@DisplayName("Shutdown: a quit in flight is handed over before Redis closes")
class ShutdownHandoffTest {

    private val port = ServerSocket(0).use { it.localPort }
    private val redis = RedisServer(port)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val errors = CopyOnWriteArrayList<String>()
    private val warnings = CopyOnWriteArrayList<String>()

    private lateinit var server: ServerMock
    private lateinit var plugin: MockedPlugin
    private lateinit var storageService: StorageService
    private lateinit var inventoryService: InventoryService
    private lateinit var sync: RedisSyncService

    private val versions = mapOf("survival_SURVIVAL" to 9L)

    @BeforeEach
    fun setUp() {
        mockkObject(Logging)
        every { Logging.debug(any<() -> String>()) } just Runs
        every { Logging.debug(any<String>()) } just Runs
        every { Logging.info(any()) } just Runs
        every { Logging.warning(any()) } answers { warnings += firstArg<String>() }
        every { Logging.severe(any()) } answers { errors += firstArg<String>() }
        every { Logging.error(any<String>()) } answers { errors += firstArg<String>() }
        every { Logging.error(any<String>(), any()) } answers { errors += "${firstArg<String>()}: ${secondArg<Throwable?>()}" }
        redis.start()
        server = MockBukkit.mock()

        plugin = mockk(relaxed = true)
        val configManager = mockk<ConfigManager>(relaxed = true)
        every { plugin.configManager } returns configManager
        every { configManager.mainConfig } returns MainConfig(
            sync = NetworkSyncConfig(enabled = true, serverId = "lobby", transferLock = TransferLockSyncConfig(timeoutSeconds = 10))
        )
        every { plugin.plugin } returns plugin
        every { plugin.server } returns server
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Default
        every { plugin.globalDispatcher } returns Dispatchers.Default
        // Work for the player runs where it is (the test plays the player's own thread).
        every { plugin.scheduler } answers {
            object : PlatformScheduler by BukkitPlatformScheduler(plugin) {
                override fun isOwnedByCurrentThread(entity: Entity) = true
            }
        }

        storageService = mockk(relaxed = true)
        every { storageService.isAvailable } returns true
        coEvery { storageService.loadPlayerDataResult(any(), any(), any()) } returns LoadResult.Missing
        coEvery { storageService.savePlayerData(any()) } returns true
        coEvery { storageService.flushPlayer(any()) } returns true
        every { storageService.savedVersions(any()) } returns versions

        val group = Group(name = "survival", worlds = setOf("world"), settings = GroupSettings(), isDefault = true)
        val groupService = mockk<GroupService>(relaxed = true)
        every { groupService.getGroupForPlayer(any()) } returns group
        every { groupService.getGroupForPlayer(any(), any()) } returns group
        every { groupService.getGroup("survival") } returns group

        sync = redisSync("lobby")
        assertTrue(runBlocking { sync.initialize() })
        every { plugin.serviceManager.syncService } returns sync

        inventoryService = InventoryService(plugin, scope, storageService, groupService, mockk<MessageService>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        runCatching { runBlocking { sync.shutdown() } }
        scope.cancel()
        redis.stop()
        MockBukkit.unmock()
        clearAllMocks()
        unmockkAll()
    }

    private fun redisSync(id: String, lockSeconds: Int = 10) = RedisSyncService(
        plugin,
        scope,
        SyncConfig(
            enabled = true,
            serverId = id,
            redis = RedisConfig(host = "127.0.0.1", port = port, timeout = 2000),
            transferLock = TransferLockConfig(timeoutSeconds = lockSeconds),
            heartbeat = HeartbeatConfig(intervalSeconds = 3600, timeoutSeconds = 3600)
        )
    )

    private fun <T> jedis(block: (Jedis) -> T): T = Jedis("127.0.0.1", port).use(block)

    private fun lockOf(uuid: UUID): String? = jedis { it.get("xinventories:lock:$uuid") }

    /** The ServiceManager the disable calls, holding only what its shutdown hands over and closes. */
    private fun serviceManager(): ServiceManager {
        val manager = ServiceManager(plugin, scope)
        fun set(name: String, value: Any?) {
            ServiceManager::class.java.getDeclaredField(name).apply { isAccessible = true }.set(manager, value)
        }
        set("inventoryService", inventoryService)
        set("storageService", storageService)
        set("syncService", sync)
        set("initialized", true)
        return manager
    }

    private suspend fun joinedPlayer() = server.addPlayer().also { player ->
        inventoryService.handlePlayerJoin(player)
        assertNotNull(lockOf(player.uniqueId), "the join took the player's network lock")
    }

    @Test
    fun `the disable waits for a quit's save, then the handoff record is stored and the lock released before Redis closes`() = runBlocking {
        val player = joinedPlayer()
        val captured = inventoryService.capturePlayerData(player)
        val flushing = CompletableDeferred<Unit>()
        val written = CompletableDeferred<Unit>()
        coEvery { storageService.flushPlayer(player.uniqueId) } coAnswers {
            flushing.complete(Unit)
            written.await()
            true
        }

        // The player switches away: their quit save is being written when the server stops.
        player.disconnect()
        val quit = scope.launch { inventoryService.handlePlayerQuit(player, captured) }
        withTimeout(5_000) { flushing.await() }

        val stop = scope.async { serviceManager().stop(emptyList()) }
        delay(300)
        assertFalse(stop.isCompleted, "the disable waits for the quit in flight")
        assertTrue(sync.isEnabled, "Redis stays open while a quit is in flight")
        assertNotNull(lockOf(player.uniqueId))

        written.complete(Unit)
        withTimeout(15_000) { stop.await() }
        quit.join()

        // (The services this test does not start report that they could not be shut down.)
        assertEquals(emptyList<String>(), errors.filterNot { it.startsWith("Error shutting down") }, "nothing failed")
        val record = jedis { it.get("$HANDOFF_KEY_PREFIX${player.uniqueId}") }
        assertNotNull(record, "the next server finds the handoff record")
        assertEquals(versions, HandoffRecord.decode(record!!).versions)
        assertNull(lockOf(player.uniqueId), "the lock was released, not left to expire")
        assertNotNull(jedis { it.get("${STOPPED_KEY_PREFIX}lobby") }, "the stop is announced")
        assertFalse(sync.isEnabled, "and only then Redis was closed")
    }

    @Test
    fun `a lock whose quit is retrying when the server stops is released by the disable, not left to expire`() = runBlocking {
        val player = joinedPlayer()
        coEvery { storageService.flushPlayer(player.uniqueId) } returns false
        player.disconnect()
        inventoryService.handlePlayerQuit(player, inventoryService.capturePlayerData(player))
        assertNotNull(lockOf(player.uniqueId), "kept while the save cannot be written")

        coEvery { storageService.flushPlayer(player.uniqueId) } returns true
        withTimeout(15_000) { serviceManager().stop(emptyList()) }

        assertNull(lockOf(player.uniqueId))
        assertNotNull(jedis { it.get("$HANDOFF_KEY_PREFIX${player.uniqueId}") })
    }

    @Test
    fun `a stuck switch does not hang the disable - it gives up after its wait, says so, and still releases the lock`() = runBlocking {
        val player = joinedPlayer()
        // An operation that never ends holds the player's guard (the lobby-stop hang of
        // 2026-12-09: a switch waiting for a main-thread task that a stopping server never runs).
        scope.launch { inventoryService.switchGuard.withLock(player.uniqueId) { awaitCancellation() } }
        withTimeout(5_000) { while (!inventoryService.isSwitching(player.uniqueId)) delay(10) }

        val started = System.currentTimeMillis()
        val stuck = inventoryService.awaitIdle(500) {}
        assertTrue(System.currentTimeMillis() - started < 5_000)
        assertEquals(setOf(player.uniqueId), stuck)
        assertTrue(warnings.any { "after 500ms" in it && "\"" in it }, "the watchdog logs where the threads stand: $warnings")

        assertEquals(emptyList<UUID>(), inventoryService.finishForShutdown(500))
        assertNull(lockOf(player.uniqueId), "released although the stuck operation never gave the guard back")
    }

    @Test
    fun `a server waiting for a lock takes it over at once when its holder announced its stop after taking it`() = runBlocking {
        val uuid = UUID.randomUUID()
        val takenAt = System.currentTimeMillis() - 1_000
        jedis {
            it.setex("xinventories:lock:$uuid", 60, Json.encodeToString(LockInfo("gone", takenAt, uuid.toString())))
            it.set("${STOPPED_KEY_PREFIX}gone", (takenAt + 500).toString())
        }
        val started = System.currentTimeMillis()
        assertTrue(sync.acquireLock(uuid, 5_000))
        assertTrue(System.currentTimeMillis() - started < 2_000, "did not wait for the lock to expire")
        assertTrue(lockOf(uuid)!!.contains("\"lobby\""))
    }

    @Test
    fun `a stop announced before the lock was taken is an earlier run's, and the lock is respected`() = runBlocking {
        val uuid = UUID.randomUUID()
        val takenAt = System.currentTimeMillis()
        jedis {
            it.setex("xinventories:lock:$uuid", 60, Json.encodeToString(LockInfo("back", takenAt, uuid.toString())))
            it.set("${STOPPED_KEY_PREFIX}back", (takenAt - 60_000).toString())
        }
        assertFalse(sync.acquireLock(uuid, 600))
        assertTrue(lockOf(uuid)!!.contains("\"back\""))
    }

    @Test
    fun `a join waits long enough for the lock of a server that vanished to expire`() = runBlocking {
        val uuid = UUID.randomUUID()
        // Taken and never refreshed again: its holder crashed, or lost Redis while it stopped.
        jedis { it.setex("xinventories:lock:$uuid", 2, Json.encodeToString(LockInfo("crashed", System.currentTimeMillis(), uuid.toString()))) }
        assertTrue(sync.acquireLock(uuid, lockWaitMillis(2)))
    }
}
