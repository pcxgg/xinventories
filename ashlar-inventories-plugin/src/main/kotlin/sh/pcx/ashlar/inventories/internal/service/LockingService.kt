package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLockEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryUnlockEvent
import sh.pcx.ashlar.inventories.internal.config.LockingConfig
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.InventoryLock
import sh.pcx.ashlar.inventories.internal.model.LockScope
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.escapeMiniMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
import sh.pcx.ashlar.inventories.internal.platform.sendActionBar

/**
 * Service for managing inventory locks.
 * Provides lock/unlock operations, expiration handling, and persistence.
 */
class LockingService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    // Active locks stored in memory
    private val locks = ConcurrentHashMap<UUID, InventoryLock>()

    // Task for checking lock expiration
    private var expirationTask: TaskHandle? = null

    // MiniMessage for parsing formatted messages
    private val miniMessage = MiniMessage.miniMessage()

    // Configuration
    private val config: LockingConfig
        get() = plugin.configManager.mainConfig.locking

    /**
     * Initializes the locking service.
     */
    fun initialize() {
        if (!config.enabled) {
            Logging.info("Inventory locking is disabled")
            return
        }

        // Load persisted locks
        loadLocks()

        // Start expiration checker (runs every second)
        expirationTask = plugin.scheduler.runGlobalTimer(20L, 20L) { checkExpiredLocks() } // Every second

        Logging.info("LockingService initialized with ${locks.size} active locks")
    }

    /**
     * Shuts down the locking service.
     */
    fun shutdown() {
        expirationTask?.cancel()
        expirationTask = null

        // Save locks before shutdown
        saveLocks()

        Logging.debug { "LockingService shut down" }
    }

    /**
     * Locks a player's inventory.
     *
     * The cancellable [InventoryLockEvent] fires on the player's own thread (their region on
     * Folia). Called from that thread (their event, a command they ran), or while the player is
     * offline, this does not block. Called from a thread that is not a server thread (an async
     * task) it waits until the player's thread has run the event. Called from another server
     * thread (another region on Folia, the global region) it throws [IllegalStateException]
     * at once: waiting there could stall that region. Use [lockInventoryAsync] off the player's
     * thread.
     *
     * @param playerUuid UUID of the player to lock
     * @param lockedBy UUID of the admin who created the lock (null for system locks)
     * @param duration Duration of the lock (null for permanent)
     * @param reason Reason for the lock
     * @param scope The scope of the lock
     * @param byPlugin the plugin that asked for it through the API, for the audit log
     * @return The created lock, or null if locking failed (e.g., cancelled by event)
     */
    fun lockInventory(
        playerUuid: UUID,
        lockedBy: UUID?,
        duration: Duration? = null,
        reason: String? = null,
        scope: LockScope = LockScope.ALL,
        byPlugin: String? = null
    ): InventoryLock? {
        val player = Bukkit.getPlayer(playerUuid)
        if (player != null && !plugin.scheduler.isOwnedByCurrentThread(player)) {
            check(!Bukkit.isPrimaryThread()) {
                "lockInventory for ${player.name} was called on a server thread that does not own the player " +
                    "(${Thread.currentThread().name}); it would have to wait for the player's region. " +
                    "Use lockInventoryAsync (lockAsync in the API) instead."
            }
            return runBlocking { lockInventoryAsync(playerUuid, lockedBy, duration, reason, scope, byPlugin) }
        }
        if (!config.enabled) {
            Logging.debug { "Locking disabled, cannot lock inventory for $playerUuid" }
            return null
        }
        val lock = InventoryLock.createFullLock(playerUuid, lockedBy, duration, reason)
        if (player != null && lockCancelled(player, lock)) return null
        return store(lock, reason, byPlugin)
    }

    /**
     * Locks a player's inventory like [lockInventory], firing [InventoryLockEvent] on the player's
     * thread and suspending until it ran, without blocking the caller.
     */
    suspend fun lockInventoryAsync(
        playerUuid: UUID,
        lockedBy: UUID?,
        duration: Duration? = null,
        reason: String? = null,
        scope: LockScope = LockScope.ALL,
        byPlugin: String? = null
    ): InventoryLock? {
        if (!config.enabled) {
            Logging.debug { "Locking disabled, cannot lock inventory for $playerUuid" }
            return null
        }
        val lock = InventoryLock.createFullLock(playerUuid, lockedBy, duration, reason)
        val player = Bukkit.getPlayer(playerUuid)
        if (player != null) {
            val cancelled = withContext(plugin.dispatcherFor(player)) {
                // Gone meanwhile: nobody to tell, the lock still applies when they come back.
                player.isOnline && lockCancelled(player, lock)
            }
            if (cancelled) return null
        }
        return store(lock, reason, byPlugin)
    }

    /** Fires [InventoryLockEvent]; call on [player]'s thread. True when a listener cancelled it. */
    private fun lockCancelled(player: Player, lock: InventoryLock): Boolean {
        val event = InventoryLockEvent(player, lock)
        Bukkit.getPluginManager().callEvent(event)
        if (event.isCancelled) Logging.debug { "Lock cancelled by event for ${player.name}" }
        return event.isCancelled
    }

    private fun store(lock: InventoryLock, reason: String?, byPlugin: String?): InventoryLock {
        locks[lock.playerUuid] = lock
        saveLocks()
        audit {
            if (byPlugin != null) it.logPluginAction(byPlugin, lock.playerUuid, nameOf(lock.playerUuid), AuditAction.LOCK_APPLY, details = reason)
            else it.logLockBy(lock.lockedBy, lock.playerUuid, nameOf(lock.playerUuid), reason)
        }
        Logging.info(
            "Locked inventory for ${lock.playerUuid} (duration: ${lock.getRemainingTimeString()}, reason: ${reason ?: "none"})"
        )
        return lock
    }

    /**
     * Unlocks a player's inventory.
     *
     * @param playerUuid UUID of the player to unlock
     * @param reason Reason for the unlock (MANUAL, EXPIRED, PLUGIN)
     * @return true if the player was unlocked, false if they weren't locked
     */
    fun unlockInventory(
        playerUuid: UUID,
        reason: InventoryUnlockEvent.UnlockReason = InventoryUnlockEvent.UnlockReason.MANUAL,
        by: CommandSender? = null,
        byPlugin: String? = null
    ): Boolean {
        val lock = locks.remove(playerUuid) ?: return false
        audit {
            when {
                reason == InventoryUnlockEvent.UnlockReason.EXPIRED -> it.logLockExpired(playerUuid, nameOf(playerUuid))
                by != null -> it.logUnlock(by, playerUuid, nameOf(playerUuid))
                byPlugin != null -> it.logPluginAction(byPlugin, playerUuid, nameOf(playerUuid), AuditAction.LOCK_REMOVE)
                else -> it.logUnlock(Bukkit.getConsoleSender(), playerUuid, nameOf(playerUuid))
            }
        }

        // Fire event
        val player = Bukkit.getPlayer(playerUuid)
        if (player != null) {
            // On the player's thread (expiry runs on the global one; on Folia that is not theirs)
            val fire = Runnable { Bukkit.getPluginManager().callEvent(InventoryUnlockEvent(player, lock, reason)) }
            if (plugin.scheduler.isOwnedByCurrentThread(player)) fire.run() else plugin.scheduler.runForEntity(player, null, fire)
        }

        // Save to disk
        saveLocks()

        Logging.info("Unlocked inventory for $playerUuid (reason: $reason)")

        return true
    }

    /**
     * Checks if a player's inventory is locked.
     */
    fun isLocked(playerUuid: UUID): Boolean {
        val lock = locks[playerUuid] ?: return false
        if (lock.isExpired()) {
            // Clean up expired lock
            unlockInventory(playerUuid, InventoryUnlockEvent.UnlockReason.EXPIRED)
            return false
        }
        return true
    }

    /**
     * Checks if a player's inventory is locked for a specific group.
     */
    fun isLocked(playerUuid: UUID, groupName: String): Boolean {
        val lock = locks[playerUuid] ?: return false
        if (lock.isExpired()) {
            unlockInventory(playerUuid, InventoryUnlockEvent.UnlockReason.EXPIRED)
            return false
        }
        return lock.appliesToGroup(groupName)
    }

    /**
     * Gets the lock for a player, or null if not locked.
     */
    fun getLock(playerUuid: UUID): InventoryLock? {
        val lock = locks[playerUuid] ?: return null
        if (lock.isExpired()) {
            unlockInventory(playerUuid, InventoryUnlockEvent.UnlockReason.EXPIRED)
            return null
        }
        return lock
    }

    /**
     * Gets all currently locked players.
     */
    fun getLockedPlayers(): List<InventoryLock> {
        // Clean up expired locks first
        val expired = locks.values.filter { it.isExpired() }
        expired.forEach { unlockInventory(it.playerUuid, InventoryUnlockEvent.UnlockReason.EXPIRED) }

        return locks.values.toList()
    }

    /**
     * Checks if a player can bypass inventory locks.
     */
    fun canBypass(player: Player): Boolean {
        if (!config.allowAdminBypass) return false
        return player.hasPermission("ashlar.inventories.lock.bypass")
    }

    /**
     * Shows the lock message to a player.
     */
    fun showLockMessage(player: Player) {
        val lock = getLock(player.uniqueId) ?: return

        // Build message
        var message = config.defaultMessage
        lock.reason?.let {
            // The reason is typed by an admin: plain text, never MiniMessage
            message += " <gray>Reason: <white>${escapeMiniMessage(it)}"
        }
        if (lock.expiresAt != null) {
            message += " <gray>Expires in: <white>${lock.getRemainingTimeString()}"
        }

        // Send action bar message
        try {
            val component = miniMessage.deserialize(message)
            player.sendActionBar(component)
        } catch (e: Exception) {
            // Fallback to plain message
            player.sendActionBar(net.kyori.adventure.text.Component.text(message))
        }
    }

    /**
     * Checks and handles expired locks.
     */
    private fun checkExpiredLocks() {
        val expired = locks.values.filter { it.isExpired() }
        for (lock in expired) {
            unlockInventory(lock.playerUuid, InventoryUnlockEvent.UnlockReason.EXPIRED)
        }
    }

    /**
     * Gets the data file for persisting locks.
     */
    private fun getLocksFile(): File {
        return File(plugin.plugin.dataFolder, "data/locks.yml")
    }

    /**
     * Saves locks to disk for persistence.
     */
    private fun saveLocks() {
        scope.launch {
            try {
                val file = getLocksFile()
                file.parentFile?.mkdirs()

                val data = locks.values.map { lock ->
                    mapOf(
                        "playerUuid" to lock.playerUuid.toString(),
                        "lockedBy" to lock.lockedBy?.toString(),
                        "lockedAt" to lock.lockedAt.toEpochMilli(),
                        "expiresAt" to lock.expiresAt?.toEpochMilli(),
                        "reason" to lock.reason,
                        "scope" to lock.scope.name,
                        "lockedGroup" to lock.lockedGroup,
                        "lockedSlots" to lock.lockedSlots?.toList()
                    )
                }

                val options = DumperOptions().apply {
                    defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
                    isPrettyFlow = true
                }
                val yaml = Yaml(options)
                file.writeText(yaml.dump(mapOf("locks" to data)))

                Logging.debug { "Saved ${locks.size} locks to disk" }
            } catch (e: Exception) {
                Logging.error("Failed to save locks", e)
            }
        }
    }

    /**
     * Loads locks from disk.
     */
    @Suppress("UNCHECKED_CAST")
    private fun loadLocks() {
        try {
            val file = getLocksFile()
            if (!file.exists()) return

            val yaml = Yaml()
            val data = yaml.load<Map<String, Any>>(file.readText()) ?: return
            val locksList = data["locks"] as? List<Map<String, Any?>> ?: return

            for (lockData in locksList) {
                try {
                    val playerUuid = UUID.fromString(lockData["playerUuid"] as String)
                    val lockedBy = (lockData["lockedBy"] as? String)?.let { UUID.fromString(it) }
                    val lockedAt = Instant.ofEpochMilli(lockData["lockedAt"] as Long)
                    val expiresAt = (lockData["expiresAt"] as? Long)?.let { Instant.ofEpochMilli(it) }
                    val reason = lockData["reason"] as? String
                    val scope = LockScope.valueOf(lockData["scope"] as String)
                    val lockedGroup = lockData["lockedGroup"] as? String
                    val lockedSlots = (lockData["lockedSlots"] as? List<Int>)?.toSet()

                    val lock = InventoryLock(
                        playerUuid = playerUuid,
                        lockedBy = lockedBy,
                        lockedAt = lockedAt,
                        expiresAt = expiresAt,
                        reason = reason,
                        scope = scope,
                        lockedGroup = lockedGroup,
                        lockedSlots = lockedSlots
                    )

                    // Only load if not expired
                    if (!lock.isExpired()) {
                        locks[playerUuid] = lock
                    }
                } catch (e: Exception) {
                    Logging.warning("Failed to load lock entry: ${e.message}")
                }
            }

            Logging.debug { "Loaded ${locks.size} locks from disk" }
        } catch (e: Exception) {
            Logging.error("Failed to load locks", e)
        }
    }

    /**
     * Reloads the service configuration.
     */
    fun reload() {
        // Restart expiration task if needed
        expirationTask?.cancel()

        if (config.enabled) {
            expirationTask = plugin.scheduler.runGlobalTimer(20L, 20L) { checkExpiredLocks() }
        }
    }

    private fun nameOf(uuid: UUID): String = Bukkit.getOfflinePlayer(uuid).name ?: uuid.toString()

    /** Writes to the audit log; never lets it get in the way of the lock. */
    private fun audit(block: (AuditService) -> Unit) {
        try {
            plugin.serviceManager.auditService?.let(block)
        } catch (e: Exception) {
            Logging.debug { "Could not write the audit entry: ${e.message}" }
        }
    }
}
