package sh.pcx.xinventories.internal.service

import kotlinx.coroutines.CoroutineScope
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.api.event.DupeDetectionEvent
import sh.pcx.xinventories.internal.config.AntiDupeConfig
import sh.pcx.xinventories.internal.config.DupeSensitivity
import sh.pcx.xinventories.internal.util.Logging
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import sh.pcx.xinventories.internal.platform.sendMessage

/**
 * Information about a potential dupe detection.
 */
data class DupeDetection(
    val player: UUID,
    val playerName: String,
    val type: DupeDetectionType,
    val timestamp: Instant,
    val details: String,
    val severity: DupeSeverity
)

/**
 * Types of dupe detection.
 */
enum class DupeDetectionType {
    RAPID_SWITCH,       // Player switching groups too fast
    ITEM_ANOMALY,       // Sudden large increase in items
    TIMING_ANOMALY      // Suspicious timing patterns
}

/**
 * Severity levels for detections.
 */
enum class DupeSeverity {
    LOW,        // Likely false positive
    MEDIUM,     // Suspicious, worth investigating
    HIGH        // Almost certainly a dupe attempt
}

/**
 * Service for detecting potential item duplication exploits.
 * Monitors player inventory patterns and group switching behavior.
 */
class AntiDupeService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    private val lastSwitchTimes = ConcurrentHashMap<UUID, Long>()
    /** Items each player left each group with, keyed "uuid:group". */
    private val itemCounts = ConcurrentHashMap<String, Int>()
    private val recentDetections = ConcurrentHashMap<UUID, MutableList<DupeDetection>>()
    private val frozenPlayers = ConcurrentHashMap.newKeySet<UUID>()

    /**
     * Current anti-dupe configuration.
     */
    var config: AntiDupeConfig = AntiDupeConfig()
        private set

    /**
     * Whether anti-dupe detection is enabled.
     */
    val isEnabled: Boolean
        get() = config.enabled

    /**
     * Initializes the anti-dupe service.
     */
    fun initialize() {
        loadConfig()
        Logging.info("AntiDupeService initialized (sensitivity: ${config.sensitivity})")
    }

    /**
     * Shuts down the anti-dupe service.
     */
    fun shutdown() {
        lastSwitchTimes.clear()
        itemCounts.clear()
        recentDetections.clear()
        frozenPlayers.clear()
        Logging.debug { "AntiDupeService shut down" }
    }

    /**
     * Reloads the anti-dupe configuration.
     */
    fun reload() {
        loadConfig()
        Logging.debug { "AntiDupeService config reloaded" }
    }

    private fun loadConfig() {
        config = plugin.configManager.mainConfig.antiDupe
    }

    // =========================================================================
    // Detection Methods
    // =========================================================================

    /**
     * Checks for rapid group switching.
     * Called before a group switch is processed.
     */
    fun checkRapidSwitch(player: Player, fromGroup: String, toGroup: String): DupeDetection? {
        if (!isEnabled) return null

        val now = System.currentTimeMillis()
        val lastSwitch = lastSwitchTimes[player.uniqueId]

        if (lastSwitch != null) {
            val interval = now - lastSwitch

            if (interval < config.minSwitchIntervalMs) {
                val detection = DupeDetection(
                    player = player.uniqueId,
                    playerName = player.name,
                    type = DupeDetectionType.RAPID_SWITCH,
                    timestamp = Instant.now(),
                    details = "Switched from '$fromGroup' to '$toGroup' in ${interval}ms (min: ${config.minSwitchIntervalMs}ms)",
                    severity = when {
                        interval < config.minSwitchIntervalMs / 4 -> DupeSeverity.HIGH
                        interval < config.minSwitchIntervalMs / 2 -> DupeSeverity.MEDIUM
                        else -> DupeSeverity.LOW
                    }
                )

                handleDetection(player, detection)
                return detection
            }
        }

        lastSwitchTimes[player.uniqueId] = now
        return null
    }

    /**
     * Checks for item count anomalies.
     * Called after inventory is loaded.
     */
    fun checkItemAnomaly(player: Player, previousCount: Int, currentCount: Int): DupeDetection? {
        if (!isEnabled) return null

        val difference = currentCount - previousCount
        val threshold = (previousCount * config.sensitivity.anomalyThreshold).toInt()

        if (difference > 0 && difference > threshold && previousCount > 10) {
            val detection = DupeDetection(
                player = player.uniqueId,
                playerName = player.name,
                type = DupeDetectionType.ITEM_ANOMALY,
                timestamp = Instant.now(),
                details = "Item count increased from $previousCount to $currentCount (+$difference, threshold: $threshold)",
                severity = when {
                    difference > threshold * 3 -> DupeSeverity.HIGH
                    difference > threshold * 2 -> DupeSeverity.MEDIUM
                    else -> DupeSeverity.LOW
                }
            )

            handleDetection(player, detection)
            return detection
        }

        return null
    }

    /**
     * Records how many items [uuid] left [group] with (what was saved for it).
     */
    fun recordGroupItemCount(uuid: UUID, group: String, count: Int) {
        if (!isEnabled) return
        itemCounts[groupKey(uuid, group)] = count
    }

    /**
     * Compares the [count] of items loaded for [player] on entering [group] with what they left it
     * with. Stored data that grew far beyond that while the player was elsewhere is suspicious.
     */
    fun checkGroupItemCount(player: Player, group: String, count: Int): DupeDetection? {
        if (!isEnabled) return null
        val previous = itemCounts[groupKey(player.uniqueId, group)] ?: return null
        return checkItemAnomaly(player, previous, count)
    }

    /**
     * Forgets what [uuid] left [group] with: staff (an editor, a bulk operation, an import or
     * merge) changed the stored record, so more items there on re-entry are expected.
     */
    fun forgetGroupItemCount(uuid: UUID, group: String) {
        itemCounts.remove(groupKey(uuid, group))
    }

    private fun groupKey(uuid: UUID, group: String) = "$uuid:$group"

    /**
     * Manually triggers a dupe check on a player.
     */
    fun manualCheck(player: Player): List<DupeDetection> {
        if (!isEnabled) return emptyList()

        val detections = mutableListOf<DupeDetection>()

        // Check for rapid switches
        val lastSwitch = lastSwitchTimes[player.uniqueId]
        if (lastSwitch != null && System.currentTimeMillis() - lastSwitch < 5000) {
            detections.add(DupeDetection(
                player = player.uniqueId,
                playerName = player.name,
                type = DupeDetectionType.TIMING_ANOMALY,
                timestamp = Instant.now(),
                details = "Recent group switch detected within last 5 seconds",
                severity = DupeSeverity.LOW
            ))
        }

        return detections
    }

    // =========================================================================
    // Player State Methods
    // =========================================================================

    /**
     * Freezes a player's inventory.
     */
    fun freezePlayer(player: Player) {
        frozenPlayers.add(player.uniqueId)
        Logging.info("Frozen inventory for ${player.name} due to dupe detection")
    }

    /**
     * Unfreezes a player's inventory.
     */
    fun unfreezePlayer(player: Player) {
        frozenPlayers.remove(player.uniqueId)
        Logging.info("Unfrozen inventory for ${player.name}")
    }

    /**
     * Checks if a player is frozen.
     */
    fun isFrozen(player: Player): Boolean = frozenPlayers.contains(player.uniqueId)

    /**
     * Gets all frozen players.
     */
    fun getFrozenPlayers(): Set<UUID> = frozenPlayers.toSet()

    /**
     * Gets recent detections for a player.
     */
    fun getRecentDetections(uuid: UUID): List<DupeDetection> {
        return recentDetections[uuid]?.toList() ?: emptyList()
    }

    /**
     * Gets all recent detections.
     */
    fun getAllRecentDetections(): Map<UUID, List<DupeDetection>> {
        return recentDetections.mapValues { it.value.toList() }
    }

    /**
     * Clears detections for a player.
     */
    fun clearDetections(uuid: UUID) {
        recentDetections.remove(uuid)
    }

    /**
     * Clears player tracking data on quit.
     */
    fun onPlayerQuit(player: Player) {
        lastSwitchTimes.remove(player.uniqueId)
        itemCounts.keys.removeIf { it.startsWith("${player.uniqueId}:") }
        // A freeze lasts until the player leaves.
        frozenPlayers.remove(player.uniqueId)
        // Don't clear detections - keep for admin review
    }

    // =========================================================================
    // Internal Methods
    // =========================================================================

    private fun handleDetection(player: Player, detection: DupeDetection) {
        // Store detection
        recentDetections.computeIfAbsent(player.uniqueId) { mutableListOf() }.apply {
            add(detection)
            // Keep only last 10 detections per player
            while (size > 10) removeAt(0)
        }

        // Fire event
        val event = DupeDetectionEvent(player, detection)
        Bukkit.getPluginManager().callEvent(event)

        if (event.isCancelled) return

        plugin.serviceManager.webhookService.dupe(detection)

        // Log detection
        if (config.logDetections) {
            val level = when (detection.severity) {
                DupeSeverity.HIGH -> "WARNING"
                DupeSeverity.MEDIUM -> "INFO"
                DupeSeverity.LOW -> "DEBUG"
            }
            Logging.warning("[DUPE-$level] ${player.name}: ${detection.type} - ${detection.details}")
        }

        // Notify admins
        if (config.notifyAdmins && detection.severity != DupeSeverity.LOW) {
            notifyAdmins(detection)
        }

        // Freeze if configured
        if (config.freezeOnDetection && detection.severity == DupeSeverity.HIGH) {
            freezePlayer(player)
        }
    }

    private fun notifyAdmins(detection: DupeDetection) {
        val message = buildString {
            append("[xInventories] Dupe Detection: ")
            append(detection.playerName)
            append(" - ")
            append(detection.type)
            append(" (")
            append(detection.severity)
            append(")")
        }

        Bukkit.getOnlinePlayers()
            .filter { it.hasPermission("xinventories.admin") }
            .forEach { it.sendMessage(message) }
    }
}
