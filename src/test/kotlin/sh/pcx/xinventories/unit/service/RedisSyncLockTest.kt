package sh.pcx.xinventories.unit.service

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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.Server
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.model.SyncMessage
import sh.pcx.xinventories.internal.service.HeartbeatConfig
import sh.pcx.xinventories.internal.service.LockInfo
import sh.pcx.xinventories.internal.service.RedisSyncService
import sh.pcx.xinventories.internal.service.SyncConfig
import sh.pcx.xinventories.internal.service.TransferLockConfig
import sh.pcx.xinventories.internal.sync.RedisClient
import sh.pcx.xinventories.internal.util.Logging
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@DisplayName("Redis sync: threading")
class RedisSyncLockTest {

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
        every { client.connect() } answers { callThreads += Thread.currentThread().name.substringBefore(" @"); true }
        every { client.isConnected() } returns true
        every { client.setNx(any(), any(), any()) } answers { callThreads += Thread.currentThread().name.substringBefore(" @"); true }
        every { client.publish(any(), any()) } answers { callThreads += Thread.currentThread().name.substringBefore(" @"); true }
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
        ioExecutor.shutdownNow()
        unmockkObject(Logging)
    }

    private fun service(): RedisSyncService {
        val server = mockk<Server>(relaxed = true) { every { onlinePlayers } returns emptyList() }
        val plugin = mockk<XInventories>(relaxed = true) { every { this@mockk.server } returns server }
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
        val sync = service()
        sync.initialize()
        val updateThreads = Collections.synchronizedList(mutableListOf<String>())
        val published = CountDownLatch(1)
        every { client.publish(any(), any()) } answers {
            if (secondArg<SyncMessage>() is SyncMessage.DataUpdate) {
                updateThreads += Thread.currentThread().name.substringBefore(" @")
                published.countDown()
            }
            true
        }

        sync.broadcastUpdate(uuid, "survival", 3)

        assertTrue(published.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("test-redis-io"), updateThreads)
        sync.shutdown()
    }
}
