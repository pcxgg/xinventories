package sh.pcx.ashlar.inventories.unit.service

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.bukkit.Server
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import sh.pcx.ashlar.inventories.internal.service.DistributedLockManager
import sh.pcx.ashlar.inventories.internal.service.HANDOFF_TTL_SECONDS
import sh.pcx.ashlar.inventories.internal.service.HeartbeatConfig
import sh.pcx.ashlar.inventories.internal.service.LockInfo
import sh.pcx.ashlar.inventories.internal.service.RedisSyncService
import sh.pcx.ashlar.inventories.internal.service.SyncConfig
import sh.pcx.ashlar.inventories.internal.service.TransferLockConfig
import sh.pcx.ashlar.inventories.internal.service.lockRefreshIntervalMillis
import sh.pcx.ashlar.inventories.internal.sync.RedisClient
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@DisplayName("Redis sync: threading and lock refresh")
class RedisSyncLockTest {
    // Every stub is set up before the service starts: initialize() starts a heartbeat on another
    // thread at once, and re-stubbing a mock while another thread calls it can leave that call with
    // no answer (an uncaught exception that fails whichever coroutine test runs next).

    private val uuid = UUID.fromString("00000000-0000-0000-0000-0000000000c2")
    private val ioExecutor = Executors.newSingleThreadExecutor { Thread(it, "test-redis-io") }
    private val io = ioExecutor.asCoroutineDispatcher()
    private lateinit var scope: CoroutineScope
    private lateinit var client: RedisClient
    private val callThreads = Collections.synchronizedList(mutableListOf<String>())

    @BeforeEach
    fun setUp() {
        mockkObject(Logging)
        every { Logging.debug(any<() -> String>()) } just Runs
        every { Logging.info(any()) } just Runs
        every { Logging.warning(any()) } just Runs
        every { Logging.severe(any()) } just Runs
        every { Logging.error(any<String>(), any()) } just Runs

        scope = CoroutineScope(SupervisorJob() + io)
        client = mockk(relaxed = true)
        every { client.connect() } answers { callThreads += currentThreadName(); true }
        every { client.isConnected() } returns true
        every { client.isReachable } returns true
        every { client.setNx(any(), any(), any()) } answers { callThreads += currentThreadName(); true }
        every { client.publish(any(), any()) } answers { callThreads += currentThreadName(); true }
    }

    /** The thread's name without the " @coroutine#n" suffix coroutine debug mode adds. */
    private fun currentThreadName() = Thread.currentThread().name.substringBefore(" @")

    @AfterEach
    fun tearDown() {
        // Wait for every coroutine the service started (the heartbeat runs on Dispatchers.IO) to
        // finish, so none of them calls this test's mocks while a later test runs.
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        ioExecutor.shutdownNow()
        unmockkObject(Logging)
    }

    private fun service(): RedisSyncService {
        val server = mockk<Server>(relaxed = true) { every { onlinePlayers } returns emptyList() }
        val plugin = mockk<MockedPlugin>(relaxed = true) { every { this@mockk.server } returns server }
        val config = SyncConfig(
            enabled = true,
            serverId = "here",
            transferLock = TransferLockConfig(timeoutSeconds = 30),
            heartbeat = HeartbeatConfig(intervalSeconds = 3600, timeoutSeconds = 3600)
        )
        return RedisSyncService(plugin, scope, config, io) { _, _ -> client }
    }

    @Test
    @DisplayName("connecting and taking a lock talk to Redis on the IO dispatcher, not the caller's thread")
    fun lockCallsLeaveTheCallerThread(): Unit = runBlocking {
        val sync = service()
        assertTrue(sync.initialize())
        assertTrue(sync.acquireLock(uuid, 1000))

        val caller = Thread.currentThread().name.substringBefore(" @")
        assertTrue(callThreads.isNotEmpty())
        assertTrue(callThreads.none { it == caller }, "Redis calls ran on $callThreads, caller was $caller")
        assertTrue("test-redis-io" in callThreads)
        sync.shutdown()
    }

    @Test
    @DisplayName("broadcasts return at once and publish on the IO dispatcher")
    fun broadcastIsAsync(): Unit = runBlocking {
        val updateThreads = Collections.synchronizedList(mutableListOf<String>())
        val published = CountDownLatch(1)
        every { client.publish(any(), any()) } answers {
            if (secondArg<SyncMessage>() is SyncMessage.DataUpdate) {
                updateThreads += Thread.currentThread().name.substringBefore(" @")
                published.countDown()
            }
            true
        }
        val sync = service()
        sync.initialize()

        sync.broadcastUpdate(uuid, "survival", 3)

        assertTrue(published.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("test-redis-io"), updateThreads)
        sync.shutdown()
    }

    @Test
    @DisplayName("the refresh pass extends the TTL of every lock this server holds")
    fun refreshExtendsHeldLocks(): Unit = runBlocking {
        every { client.get("xinventories:lock:$uuid") } returns
            Json.encodeToString(LockInfo("here", 0L, uuid.toString()))
        every { client.expire(any(), any()) } returns true
        val sync = service()
        sync.initialize()
        sync.acquireLock(uuid, 1000)

        sync.refreshLocksOnce()

        verify { client.expire("xinventories:lock:$uuid", 30) }
        sync.shutdown()
    }

    @Test
    @DisplayName("refresh interval is a third of the TTL, at least a second")
    fun refreshInterval() {
        assertEquals(10_000L, lockRefreshIntervalMillis(30))
        assertEquals(1000L, lockRefreshIntervalMillis(1))
        assertTrue(lockRefreshIntervalMillis(10) < 10_000L)
    }

    @Test
    @DisplayName("a held lock whose key expired is taken again on refresh")
    fun refreshRetakesExpiredLock() {
        val manager = DistributedLockManager(client, "here", 10)
        assertTrue(manager.acquireLock(uuid))
        every { client.get(any()) } returns null
        every { client.expire(any(), any()) } returns false

        assertTrue(manager.refreshLock(uuid))
        assertTrue(manager.isLocallyLocked(uuid))
    }

    @Test
    @DisplayName("a lock another server took is reported lost and forgotten locally")
    fun refreshReportsLostLock() {
        val manager = DistributedLockManager(client, "here", 10)
        assertTrue(manager.acquireLock(uuid))
        every { client.get(any()) } returns Json.encodeToString(LockInfo("elsewhere", 0L, uuid.toString()))

        assertEquals(listOf(uuid), manager.refreshAllLocks())
        assertFalse(manager.isLocallyLocked(uuid))
        verify(exactly = 0) { client.expire(any(), any()) }
    }

    @Test
    @DisplayName("the handoff record is stored with a TTL under the player's key and read back")
    fun handoffRecordRoundTrip(): Unit = runBlocking {
        val stored = java.util.concurrent.ConcurrentHashMap<String, String>()
        every { client.set(any(), any(), any()) } answers {
            stored[firstArg()] = secondArg()
            true
        }
        every { client.get(any()) } answers { stored[firstArg()] }
        val sync = service()
        sync.initialize()

        sync.publishHandoff(uuid, mapOf("survival_SURVIVAL" to 12L))
        val record = sync.readHandoff(uuid)

        verify { client.set("xinventories:handoff:$uuid", any(), HANDOFF_TTL_SECONDS) }
        assertEquals("here", record?.serverId)
        assertEquals(mapOf("survival_SURVIVAL" to 12L), record?.versions)
        sync.shutdown()
    }

    @Test
    @DisplayName("a handoff record Redis refused to store is an error, an unreadable one is ignored")
    fun handoffRecordFailures(): Unit = runBlocking {
        every { client.set(any(), any(), any()) } returns false
        every { client.get(any()) } returns "not json"
        val sync = service()
        sync.initialize()

        assertTrue(runCatching { sync.publishHandoff(uuid, emptyMap()) }.isFailure)
        assertEquals(null, sync.readHandoff(uuid))
        sync.shutdown()
    }
}
