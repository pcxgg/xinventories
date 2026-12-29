package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.HandoffRecord
import sh.pcx.ashlar.inventories.internal.model.ServerInfo
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import sh.pcx.ashlar.inventories.internal.sync.RedisClient
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Redis-based implementation of SyncService.
 * Uses Redis pub/sub for messaging and Redis keys for distributed locking.
 *
 * Every Redis call blocks on the network, so none runs on the caller's thread (often the main
 * thread): suspending calls switch to [io], fire-and-forget publishes are launched on it.
 */
class RedisSyncService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope,
    private val config: SyncConfig,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clientFactory: (SyncConfig, CoroutineScope) -> RedisClient = { cfg, sc ->
        RedisClient(
            host = cfg.redis.host,
            port = cfg.redis.port,
            password = cfg.redis.password.ifBlank { null },
            timeout = cfg.redis.timeout,
            scope = sc
        )
    }
) : SyncService {

    private var redisClient: RedisClient? = null
    private lateinit var lockManager: DistributedLockManager
    private lateinit var heartbeatService: HeartbeatService

    private var lockRefreshJob: Job? = null

    private val messageHandlers = mutableListOf<(SyncMessage) -> Unit>()
    private val cacheInvalidateHandlers = mutableListOf<(UUID, String?) -> Unit>()
    private val recoveryHandlers = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /**
     * Registers [handler], called when Redis answers again after an outage: the sync messages sent
     * meanwhile (cache invalidations among them) never arrived.
     */
    fun onRecovered(handler: () -> Unit) {
        recoveryHandlers += handler
    }
    private val connectedServers = ConcurrentHashMap<String, ServerInfo>()

    // Statistics
    private val messagesPublished = AtomicLong(0)
    private val messagesReceived = AtomicLong(0)
    private val locksAcquired = AtomicLong(0)
    private val locksReleased = AtomicLong(0)
    private val lockConflicts = AtomicLong(0)

    override val isEnabled: Boolean
        get() = redisClient?.isConnected() == true

    override val serverId: String
        get() = config.serverId

    override val isReachable: Boolean
        get() = redisClient?.isReachable != false

    override suspend fun initialize(): Boolean {
        if (!config.enabled) {
            Logging.info("Sync is disabled in configuration")
            return false
        }

        Logging.info("Initializing Redis sync service...")

        // Create Redis client
        redisClient = clientFactory(config, scope)

        // Connect to Redis
        if (!withContext(io) { redisClient!!.connect() }) {
            Logging.error("Failed to connect to Redis - sync disabled")
            redisClient = null
            return false
        }

        // Initialize lock manager
        lockManager = DistributedLockManager(
            redisClient = redisClient!!,
            serverId = config.serverId,
            lockTimeoutSeconds = config.transferLock.timeoutSeconds
        )

        // Initialize heartbeat service
        heartbeatService = HeartbeatService(
            redisClient = redisClient!!,
            serverId = config.serverId,
            channel = config.redis.channel,
            intervalSeconds = config.heartbeat.intervalSeconds,
            timeoutSeconds = config.heartbeat.timeoutSeconds,
            scope = scope,
            playerCountProvider = { plugin.plugin.server.onlinePlayers.size }
        )

        // A stop announced by an earlier run under this server id no longer holds.
        withContext(io) { redisClient!!.delete(stoppedKey(config.serverId)) }

        // Back after an outage: the invalidations sent meanwhile were missed.
        redisClient!!.onRecovered { recoveryHandlers.forEach { it() } }

        // Subscribe to sync channel
        redisClient!!.subscribe(config.redis.channel)
        redisClient!!.onMessage(config.redis.channel) { message ->
            handleMessage(message)
        }

        // Start heartbeat
        heartbeatService.start()

        startLockRefresh()

        Logging.info("Redis sync service initialized (server: ${config.serverId})")
        return true
    }

    override suspend fun shutdown() {
        Logging.info("Shutting down Redis sync service...")

        lockRefreshJob?.cancel()
        lockRefreshJob = null

        withContext(io) {
            // Stop heartbeat
            if (::heartbeatService.isInitialized) {
                heartbeatService.stop()
            }

            // Release the locks still held. The plugin's disable has handed its players over
            // already (InventoryService.finishForShutdown); these are what it could not.
            if (::lockManager.isInitialized) {
                lockManager.releaseAllLocks()
            }

            // Announced last, once nothing is in flight any more: the other servers delete what
            // this server still holds when they hear it, and a server waiting for one of its
            // locks takes it over (see acquireLockBlocking), including one that missed the message.
            redisClient?.set(stoppedKey(config.serverId), System.currentTimeMillis().toString(), stoppedMarkerTtlSeconds())
            redisClient?.publish(
                config.redis.channel,
                SyncMessage.serverShutdown(config.serverId)
            )

            // Disconnect from Redis
            redisClient?.disconnect()
            redisClient = null
        }

        Logging.info("Redis sync service shut down")
    }

    override fun getConnectedServers(): List<ServerInfo> {
        return connectedServers.values.toList()
    }

    override fun isPlayerLocked(uuid: UUID): Boolean {
        return lockManager.isLocked(uuid)
    }

    override fun getLockHolder(uuid: UUID): String? {
        return lockManager.getLockHolder(uuid)
    }

    override suspend fun acquireLock(uuid: UUID, timeoutMillis: Long): Boolean = withContext(io) {
        acquireLockBlocking(uuid, timeoutMillis)
    }

    private suspend fun acquireLockBlocking(uuid: UUID, timeoutMillis: Long): Boolean {
        val startTime = System.currentTimeMillis()
        val pollInterval = 100L // Poll every 100ms

        while (System.currentTimeMillis() - startTime < timeoutMillis) {
            if (lockManager.acquireLock(uuid)) {
                locksAcquired.incrementAndGet()
                Logging.debug { "Acquired lock for $uuid" }

                // Broadcast lock acquisition
                redisClient?.publish(
                    config.redis.channel,
                    SyncMessage.acquireLock(uuid, serverId)
                )
                messagesPublished.incrementAndGet()

                return true
            }

            val held = lockManager.rawLock(uuid)
            val holder = held?.let { lockManager.decode(it) }
            if (held != null && holder != null && holder.serverId != serverId && holderStopped(holder)) {
                if (lockManager.takeOverFromStopped(uuid, held)) {
                    Logging.info("Took over the network lock of $uuid from ${holder.serverId}, which stopped while holding it")
                    locksAcquired.incrementAndGet()
                    redisClient?.publish(config.redis.channel, SyncMessage.acquireLock(uuid, serverId))
                    messagesPublished.incrementAndGet()
                    return true
                }
            }
            Logging.debug { "Lock for $uuid held by ${holder?.serverId}, waiting..." }
            lockConflicts.incrementAndGet()

            delay(pollInterval)
        }

        Logging.warning("Failed to acquire lock for $uuid within ${timeoutMillis}ms")
        return false
    }

    /**
     * True when [holder]'s server announced its stop after it took that lock: it will never release
     * or refresh it. A stop announced before the lock was taken belongs to an earlier run.
     */
    private fun holderStopped(holder: LockInfo): Boolean {
        val stoppedAt = redisClient?.get(stoppedKey(holder.serverId))?.toLongOrNull() ?: return false
        return stoppedAt >= holder.timestamp
    }

    private fun stoppedKey(server: String) = "$STOPPED_KEY_PREFIX$server"

    /** Kept for longer than any lock of the stopped server can live. */
    private fun stoppedMarkerTtlSeconds() = maxOf(60, config.transferLock.timeoutSeconds * 3)

    override suspend fun releaseLock(uuid: UUID): Unit = withContext(io) {
        lockManager.releaseLock(uuid)
        locksReleased.incrementAndGet()

        // Broadcast lock release
        redisClient?.publish(
            config.redis.channel,
            SyncMessage.releaseLock(uuid, serverId)
        )
        messagesPublished.incrementAndGet()

        Logging.debug { "Released lock for $uuid" }
    }

    override suspend fun transferLock(uuid: UUID, toServer: String): Boolean = withContext(io) {
        if (!config.transferLock.enabled) {
            // Just release the lock and let the other server acquire it
            releaseLock(uuid)
            return@withContext true
        }

        Logging.debug { "Transferring lock for $uuid to $toServer" }

        // Broadcast transfer request
        redisClient?.publish(
            config.redis.channel,
            SyncMessage.transferLock(uuid, serverId, toServer)
        )
        messagesPublished.incrementAndGet()

        // Release our lock
        lockManager.releaseLock(uuid)
        locksReleased.incrementAndGet()

        true
    }

    override suspend fun publishHandoff(uuid: UUID, versions: Map<String, Long>): Unit = withContext(io) {
        val client = checkNotNull(redisClient) { "not connected to Redis" }
        val record = HandoffRecord(serverId, System.currentTimeMillis(), versions)
        check(client.set(handoffKey(uuid), record.encode(), HANDOFF_TTL_SECONDS)) {
            "Redis did not store the handoff record"
        }
        Logging.debug { "Handoff record for $uuid: $versions" }
    }

    override suspend fun readHandoff(uuid: UUID): HandoffRecord? = withContext(io) {
        val text = redisClient?.get(handoffKey(uuid)) ?: return@withContext null
        try {
            HandoffRecord.decode(text)
        } catch (e: Exception) {
            Logging.warning("Ignoring an unreadable handoff record for $uuid: ${e.message}")
            null
        }
    }

    private fun handoffKey(uuid: UUID) = "$HANDOFF_KEY_PREFIX$uuid"

    override fun broadcastUpdate(uuid: UUID, group: String, version: Long) {
        publishAsync(SyncMessage.dataUpdate(uuid, group, version, serverId))
    }

    override fun broadcastInvalidation(uuid: UUID, group: String?) {
        publishAsync(SyncMessage.cacheInvalidate(uuid, group))
    }

    /** Publishes on [io] without waiting: callers of the broadcasts may be on the main thread. */
    private fun publishAsync(message: SyncMessage) {
        val client = redisClient ?: return
        messagesPublished.incrementAndGet()
        scope.launch(io) {
            client.publish(config.redis.channel, message)
        }
    }

    /**
     * Keeps the locks of the players on this server alive. The lock's TTL is short so a crashed
     * server's locks expire on their own, which means a live server must refresh them well
     * within it, for as long as it holds the player.
     */
    private fun startLockRefresh() {
        val interval = lockRefreshIntervalMillis(config.transferLock.timeoutSeconds)
        lockRefreshJob = scope.launch(io) {
            while (isActive) {
                delay(interval)
                refreshLocksOnce()
            }
        }
    }

    /** One pass of the lock refresh; see [startLockRefresh]. */
    internal fun refreshLocksOnce() {
        if (!::lockManager.isInitialized) return
        lockManager.refreshAllLocks().forEach { uuid ->
            val holder = lockManager.getLockHolder(uuid) ?: "another server"
            Logging.severe(
                "The network lock for player $uuid was taken by $holder while this server held it; " +
                    "saves from both servers may now overwrite each other"
            )
        }
    }

    override fun forceSyncPlayer(uuid: UUID): CompletableFuture<Result<Unit>> {
        return CompletableFuture.supplyAsync {
            try {
                // Invalidate cache and reload from storage
                broadcastInvalidation(uuid)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    override fun onMessage(handler: (SyncMessage) -> Unit) {
        messageHandlers.add(handler)
    }

    override fun onCacheInvalidate(handler: (UUID, String?) -> Unit) {
        cacheInvalidateHandlers.add(handler)
    }

    override fun getStats(): SyncStats {
        return SyncStats(
            messagesPublished = messagesPublished.get(),
            messagesReceived = messagesReceived.get(),
            locksAcquired = locksAcquired.get(),
            locksReleased = locksReleased.get(),
            lockConflicts = lockConflicts.get(),
            connectedServers = connectedServers.size,
            lastHeartbeat = if (::heartbeatService.isInitialized) {
                heartbeatService.lastHeartbeatTime
            } else 0L
        )
    }

    /**
     * Handles incoming sync messages.
     */
    private fun handleMessage(message: SyncMessage) {
        messagesReceived.incrementAndGet()

        // Ignore our own messages for certain types
        when (message) {
            is SyncMessage.Heartbeat -> {
                if (message.serverId != serverId) {
                    handleHeartbeat(message)
                }
            }
            is SyncMessage.ServerShutdown -> {
                if (message.serverId != serverId) {
                    handleServerShutdown(message)
                }
            }
            is SyncMessage.CacheInvalidate -> {
                // Always handle cache invalidates, even our own
                handleCacheInvalidate(message)
            }
            is SyncMessage.DataUpdate -> {
                if (message.serverId != serverId) {
                    handleDataUpdate(message)
                }
            }
            is SyncMessage.AcquireLock -> {
                Logging.debug { "Lock acquired by ${message.serverId} for ${message.playerUuid}" }
            }
            is SyncMessage.ReleaseLock -> {
                Logging.debug { "Lock released by ${message.serverId} for ${message.playerUuid}" }
            }
            is SyncMessage.TransferLock -> {
                if (message.toServer == serverId) {
                    handleTransferLock(message)
                }
            }
            is SyncMessage.LockAck -> {
                Logging.debug { "Lock ack for ${message.playerUuid}: ${message.granted}" }
            }
        }

        // Dispatch to registered handlers
        messageHandlers.forEach { handler ->
            try {
                handler(message)
            } catch (e: Exception) {
                Logging.error("Error in sync message handler", e)
            }
        }
    }

    private fun handleHeartbeat(message: SyncMessage.Heartbeat) {
        val serverInfo = ServerInfo.fromHeartbeat(
            serverId = message.serverId,
            timestamp = message.timestamp,
            playerCount = message.playerCount,
            timeoutSeconds = config.heartbeat.timeoutSeconds
        )
        connectedServers[message.serverId] = serverInfo
        Logging.debug { "Heartbeat from ${message.serverId}: ${message.playerCount} players" }
    }

    private fun handleServerShutdown(message: SyncMessage.ServerShutdown) {
        connectedServers.remove(message.serverId)
        Logging.info("Server ${message.serverId} shut down, cleaning up locks...")

        // Clean up any orphaned locks from the shutdown server
        lockManager.cleanupLocksForServer(message.serverId)
    }

    private fun handleCacheInvalidate(message: SyncMessage.CacheInvalidate) {
        val uuid = message.getPlayerUUID()
        cacheInvalidateHandlers.forEach { handler ->
            try {
                handler(uuid, message.group)
            } catch (e: Exception) {
                Logging.error("Error in cache invalidate handler", e)
            }
        }
    }

    private fun handleDataUpdate(message: SyncMessage.DataUpdate) {
        // Invalidate local cache for this player/group
        val uuid = message.getPlayerUUID()
        cacheInvalidateHandlers.forEach { handler ->
            try {
                handler(uuid, message.group)
            } catch (e: Exception) {
                Logging.error("Error in cache invalidate handler", e)
            }
        }
    }

    private fun handleTransferLock(message: SyncMessage.TransferLock) {
        Logging.debug { "Received lock transfer for ${message.playerUuid} from ${message.fromServer}" }
        // The lock should be available now, we'll acquire it when the player joins
    }
}

/**
 * Sync configuration data class.
 */
data class SyncConfig(
    val enabled: Boolean = false,
    val mode: SyncMode = SyncMode.REDIS,
    val serverId: String = "server-1",
    val redis: RedisConfig = RedisConfig(),
    val conflicts: ConflictConfig = ConflictConfig(),
    val transferLock: TransferLockConfig = TransferLockConfig(),
    val heartbeat: HeartbeatConfig = HeartbeatConfig()
)

enum class SyncMode {
    REDIS,
    PLUGIN_MESSAGING,
    MYSQL_NOTIFY
}

data class RedisConfig(
    val host: String = "localhost",
    val port: Int = 6379,
    val password: String = "",
    val channel: String = "xinventories:sync",
    val timeout: Int = 5000
)

data class ConflictConfig(
    val strategy: sh.pcx.ashlar.inventories.internal.model.ConflictStrategy =
        sh.pcx.ashlar.inventories.internal.model.ConflictStrategy.LAST_WRITE_WINS,
    val mergeRules: sh.pcx.ashlar.inventories.internal.model.MergeRules =
        sh.pcx.ashlar.inventories.internal.model.MergeRules()
)

/**
 * Redis key a server writes when it stops (followed by its id), holding the time it stopped: a
 * lock it still holds was given up and may be taken over at once (see RedisSyncService).
 */
const val STOPPED_KEY_PREFIX = "xinventories:stopped:"

/**
 * How long a join waits for a player's network lock: the lock's timeout and a margin. A server that
 * vanished without releasing it (it crashed, or lost Redis while stopping) refreshes it no more, so
 * it is gone within its timeout, and the join takes it instead of turning the player away.
 */
fun lockWaitMillis(lockTimeoutSeconds: Int): Long = lockTimeoutSeconds * 1000L + LOCK_WAIT_MARGIN_MILLIS

/** See [lockWaitMillis]. */
const val LOCK_WAIT_MARGIN_MILLIS = 2_000L

/** Redis key of a player's handoff record (see [HandoffRecord]). */
const val HANDOFF_KEY_PREFIX = "xinventories:handoff:"

/**
 * How long a handoff record is kept: as long as the default cache TTL, the window in which another
 * server may still hold an older cached copy of the player's records.
 */
const val HANDOFF_TTL_SECONDS = 1800

/** How often held locks are refreshed: a third of their TTL, at least once a second. */
fun lockRefreshIntervalMillis(lockTimeoutSeconds: Int): Long =
    maxOf(1000L, lockTimeoutSeconds * 1000L / 3)

data class TransferLockConfig(
    val enabled: Boolean = true,
    val timeoutSeconds: Int = 10
)

data class HeartbeatConfig(
    val intervalSeconds: Int = 30,
    val timeoutSeconds: Int = 90
)
