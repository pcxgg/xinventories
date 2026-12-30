package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import sh.pcx.ashlar.inventories.internal.sync.RedisClient
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.concurrent.atomic.AtomicLong

/** Tells the other servers of the network every [intervalSeconds] that this one is up. What they say reaches [RedisSyncService]. */
class HeartbeatService(
    private val redisClient: RedisClient,
    private val serverId: String,
    private val channel: String,
    private val intervalSeconds: Int,
    private val scope: CoroutineScope,
    private val playerCountProvider: () -> Int
) {
    private var heartbeatJob: Job? = null

    private val _lastHeartbeatTime = AtomicLong(0)
    val lastHeartbeatTime: Long get() = _lastHeartbeatTime.get()

    fun start() {
        if (heartbeatJob?.isActive == true) {
            Logging.warning("Heartbeat service already running")
            return
        }
        Logging.info("Starting heartbeat service (interval: ${intervalSeconds}s)")
        heartbeatJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                sendHeartbeat()
                delay(intervalSeconds * 1000L)
            }
        }
    }

    fun stop() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        Logging.info("Heartbeat service stopped")
    }

    private fun sendHeartbeat() {
        val playerCount = playerCountProvider()
        val message = SyncMessage.heartbeat(serverId, playerCount)

        if (redisClient.publish(channel, message)) {
            _lastHeartbeatTime.set(System.currentTimeMillis())
            Logging.debug { "Sent heartbeat: $playerCount players online" }
        } else if (redisClient.isReachable) {
            Logging.warning("Failed to send heartbeat")
        } else {
            Logging.debug { "No heartbeat sent: Redis cannot be reached" }
        }
    }
}
