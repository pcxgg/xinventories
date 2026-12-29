package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.internal.model.HandoffRecord
import sh.pcx.ashlar.inventories.internal.model.ServerInfo
import sh.pcx.ashlar.inventories.internal.model.SyncMessage
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Interface for cross-server synchronization operations.
 * Redis is the only implementation.
 */
interface SyncService {

    /**
     * Whether sync is enabled and connected.
     */
    val isEnabled: Boolean

    /**
     * Whether the sync backend answered its last call. False during an outage: sync stays
     * enabled (a player is still only loaded under their network lock), but no lock can be taken.
     */
    val isReachable: Boolean get() = true

    /**
     * The unique identifier for this server.
     */
    val serverId: String

    /**
     * Initializes the sync service and establishes connections.
     */
    suspend fun initialize(): Boolean

    /**
     * Shuts down the sync service and releases resources.
     */
    suspend fun shutdown()

    /**
     * Gets information about all connected servers.
     */
    fun getConnectedServers(): List<ServerInfo>

    /**
     * Checks if a player's data is currently locked.
     */
    fun isPlayerLocked(uuid: UUID): Boolean

    /**
     * Gets the server ID that holds the lock for a player.
     */
    fun getLockHolder(uuid: UUID): String?

    /**
     * Attempts to acquire a lock on player data.
     * Returns true if the lock was acquired, false otherwise.
     */
    suspend fun acquireLock(uuid: UUID, timeoutMillis: Long = 5000): Boolean

    /**
     * Releases a lock on player data.
     */
    suspend fun releaseLock(uuid: UUID)

    /**
     * Transfers a lock to another server (for server transfers).
     */
    suspend fun transferLock(uuid: UUID, toServer: String): Boolean

    /**
     * Leaves, for the next server that takes [uuid]'s lock, the versions of their records this
     * server wrote ([versions], slot key to version). Called after their saves are written and
     * before the lock is released. Throws when it could not be stored.
     */
    suspend fun publishHandoff(uuid: UUID, versions: Map<String, Long>) {}

    /** What the server that last released [uuid]'s lock wrote for them, or null. */
    suspend fun readHandoff(uuid: UUID): HandoffRecord? = null

    /**
     * Broadcasts a data update notification to other servers.
     */
    fun broadcastUpdate(uuid: UUID, group: String, version: Long)

    /**
     * Broadcasts a cache invalidation request.
     */
    fun broadcastInvalidation(uuid: UUID, group: String? = null)

    /**
     * Forces a sync for a specific player.
     */
    fun forceSyncPlayer(uuid: UUID): CompletableFuture<Result<Unit>>

    /**
     * Registers a handler for incoming sync messages.
     */
    fun onMessage(handler: (SyncMessage) -> Unit)

    /**
     * Registers a handler for cache invalidation events.
     */
    fun onCacheInvalidate(handler: (UUID, String?) -> Unit)

    /**
     * Gets sync statistics.
     */
    fun getStats(): SyncStats
}

/**
 * Statistics about sync operations.
 */
data class SyncStats(
    val messagesPublished: Long,
    val messagesReceived: Long,
    val locksAcquired: Long,
    val locksReleased: Long,
    val lockConflicts: Long,
    val connectedServers: Int,
    val lastHeartbeat: Long
)
