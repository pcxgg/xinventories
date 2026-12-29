package sh.pcx.ashlar.inventories.api

import sh.pcx.ashlar.inventories.internal.model.InventoryLock
import sh.pcx.ashlar.inventories.internal.model.LockScope
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * API for managing inventory locks.
 */
interface InventoryLockingAPI {

    /**
     * Locks a player's inventory.
     *
     * The cancellable `InventoryLockEvent` fires on the player's own thread (their region on
     * Folia). Called on that thread, or for an offline player, this returns at once. From an
     * async (non-server) thread it waits until the event ran. From another server thread (another
     * region or the global region on Folia) it throws `IllegalStateException`, since waiting
     * there could stall that region; use [lockAsync].
     *
     * @param playerUuid UUID of the player to lock
     * @param lockedBy UUID of who is creating the lock (null for system locks)
     * @param duration Duration of the lock (null for permanent)
     * @param reason Optional reason for the lock
     * @param scope The scope of the lock (default: ALL)
     * @return The created lock, or null if locking is disabled or cancelled by event
     */
    fun lock(
        playerUuid: UUID,
        lockedBy: UUID? = null,
        duration: Duration? = null,
        reason: String? = null,
        scope: LockScope = LockScope.ALL
    ): InventoryLock?

    /**
     * Locks a player's inventory like [lock] without blocking the calling thread.
     *
     * @since 1.3.0
     */
    fun lockAsync(
        playerUuid: UUID,
        lockedBy: UUID? = null,
        duration: Duration? = null,
        reason: String? = null,
        scope: LockScope = LockScope.ALL
    ): CompletableFuture<InventoryLock?> = CompletableFuture.supplyAsync { lock(playerUuid, lockedBy, duration, reason, scope) }

    /**
     * Locks a player's inventory with a duration string.
     *
     * @param playerUuid UUID of the player to lock
     * @param lockedBy UUID of who is creating the lock
     * @param durationStr Duration string (e.g., "30s", "5m", "1h", "1d")
     * @param reason Optional reason for the lock
     * @return The created lock, or null if locking is disabled, cancelled, or duration invalid
     */
    fun lock(
        playerUuid: UUID,
        lockedBy: UUID?,
        durationStr: String?,
        reason: String? = null
    ): InventoryLock?

    /**
     * Unlocks a player's inventory.
     *
     * @param playerUuid UUID of the player to unlock
     * @return true if the player was unlocked, false if they weren't locked
     */
    fun unlock(playerUuid: UUID): Boolean

    /**
     * Checks if a player's inventory is locked.
     *
     * @param playerUuid UUID of the player to check
     * @return true if the player is locked
     */
    fun isLocked(playerUuid: UUID): Boolean

    /**
     * Checks if a player's inventory is locked for a specific group.
     *
     * @param playerUuid UUID of the player to check
     * @param groupName The group to check
     * @return true if the player is locked for this group
     */
    fun isLocked(playerUuid: UUID, groupName: String): Boolean

    /**
     * Gets the lock for a player.
     *
     * @param playerUuid UUID of the player
     * @return The lock, or null if not locked
     */
    fun getLock(playerUuid: UUID): InventoryLock?

    /**
     * Gets all currently locked players.
     *
     * @return List of all active locks
     */
    fun getLockedPlayers(): List<InventoryLock>

    /**
     * Checks if inventory locking is enabled.
     *
     * @return true if locking is enabled in config
     */
    fun isEnabled(): Boolean

    /**
     * Parses a duration string to a Duration object.
     *
     * @param durationStr Duration string (e.g., "30s", "5m", "1h", "1d")
     * @return Duration or null if parsing fails
     */
    fun parseDuration(durationStr: String): Duration?
}
