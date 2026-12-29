package sh.pcx.ashlar.inventories.unit.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import redis.embedded.RedisServer
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import sh.pcx.ashlar.inventories.internal.sync.RedisClient
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger

/**
 * Messages published on the sync channel reach the subscriber. The subscriber's handler called
 * itself instead of the callback it was given, so the first message ended in a
 * StackOverflowError that killed the subscription: no sync message ever arrived (found by the e2e
 * proxy environment, two backends and a real Redis, Paper and Folia 26.3).
 */
@DisplayName("Redis pub/sub of the sync channel")
class RedisClientPubSubTest {

    private val port = ServerSocket(0).use { it.localPort }
    private var redis = RedisServer(port)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: RedisClient

    @BeforeEach
    fun start() {
        Logging.init(Logger.getLogger("RedisClientPubSubTest"))
        redis.start()
        client = RedisClient("127.0.0.1", port, null, 2000, scope)
        client.resubscribeFirstMillis = 200
        assertTrue(client.connect())
    }

    @AfterEach
    fun stop() {
        client.disconnect()
        scope.cancel()
        redis.stop()
    }

    @Test
    fun `every message on the channel reaches the handler, one after another`() {
        val received = CopyOnWriteArrayList<SyncMessage>()
        client.onMessage(CHANNEL) { received += it }
        client.subscribe(CHANNEL)

        val sent = (1..3).map { SyncMessage.AcquireLock("00000000-0000-0000-0000-00000000000$it", "lobby", it.toLong()) }
        val deadline = System.currentTimeMillis() + 10_000
        // Publish until the subscription is up, then the rest.
        while (received.isEmpty() && System.currentTimeMillis() < deadline) {
            client.publish(CHANNEL, sent[0])
            Thread.sleep(100)
        }
        client.publish(CHANNEL, sent[1])
        client.publish(CHANNEL, sent[2])
        while (received.size < 3 && System.currentTimeMillis() < deadline) Thread.sleep(50)

        assertTrue(received.isNotEmpty(), "no message arrived")
        assertEquals(sent[0], received.first())
        assertEquals(listOf(sent[1], sent[2]), received.takeLast(2))
    }

    @Test
    fun `after Redis went away and came back the subscription is made again and the outage is over`() {
        // Seen on the e2e proxy network: the subscription ended with an error when Redis went
        // away and was never made again, so after Redis was back the server heard nothing from
        // the others (no invalidations, no heartbeats) until it restarted.
        val received = CopyOnWriteArrayList<SyncMessage>()
        var recoveries = 0
        client.onMessage(CHANNEL) { received += it }
        client.onRecovered { recoveries++ }
        client.subscribe(CHANNEL)
        publishUntilReceived(client, received, SyncMessage.AcquireLock("00000000-0000-0000-0000-000000000001", "lobby", 1))

        redis.stop()
        assertFalse(client.set("k", "v"), "a call during the outage fails")
        assertFalse(client.isReachable, "and the outage is noticed")
        Thread.sleep(500)
        redis = RedisServer(port)
        redis.start()

        val other = RedisClient("127.0.0.1", port, null, 2000, scope)
        assertTrue(other.connect())
        val after = SyncMessage.AcquireLock("00000000-0000-0000-0000-000000000002", "survival", 2)
        publishUntilReceived(other, received, after)
        other.disconnect()

        assertEquals(after, received.last())
        assertTrue(client.isReachable)
        assertEquals(1, recoveries, "the recovery is reported once")
        assertTrue(client.set("k", "v"), "calls work again")
    }

    private fun publishUntilReceived(from: RedisClient, received: List<SyncMessage>, message: SyncMessage) {
        val deadline = System.currentTimeMillis() + 15_000
        while (message !in received && System.currentTimeMillis() < deadline) {
            from.publish(CHANNEL, message)
            Thread.sleep(100)
        }
        assertTrue(message in received, "$message never arrived")
    }

    private companion object {
        const val CHANNEL = "xinventories:sync"
    }
}
