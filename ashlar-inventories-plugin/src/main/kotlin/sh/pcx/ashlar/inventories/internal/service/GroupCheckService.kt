package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.launch
import org.bukkit.Location
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent.SwitchReason
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Works out a player's group again while they stay in one world (`group-checks` in config.yml):
 *
 * - **Regions.** As a player crosses the border of a WorldGuard region a group is bound to, their
 *   group is checked once the new set of regions has held for `region-debounce-ticks`. Walking
 *   back and forth over a border within that time switches nothing; standing on the other side
 *   switches once.
 * - **Conditions.** Every `condition-recheck-seconds`, each online player's group is checked, so
 *   a permission, schedule, cron or placeholder condition that changed takes effect without a
 *   world change.
 *
 * Either way the switch itself is [InventoryService.reevaluateGroup]: the guarded switch a world
 * change takes, on the player's thread.
 */
class GroupCheckService(private val plugin: PluginContext) {

    // The regions each player was last seen in (only while some group is bound to regions).
    private val lastRegions = ConcurrentHashMap<UUID, Set<String>>()

    // The pending debounced region check of each player, and which one is current.
    private val pendingChecks = ConcurrentHashMap<UUID, TaskHandle>()
    private val checkGeneration = ConcurrentHashMap<UUID, Long>()
    private val generations = AtomicLong()

    @Volatile
    private var conditionTimer: TaskHandle? = null

    private val config get() = plugin.configManager.mainConfig.groupChecks
    private val groupService get() = plugin.serviceManager.groupService

    /** Starts the condition timer if `condition-recheck-seconds` is set. */
    fun start() = restartConditionTimer()

    /** Applies changed `group-checks` settings. */
    fun reload() = restartConditionTimer()

    fun shutdown() {
        conditionTimer?.cancel()
        conditionTimer = null
        pendingChecks.values.forEach { it.cancel() }
        pendingChecks.clear()
        checkGeneration.clear()
        lastRegions.clear()
    }

    /**
     * [player] moved to another block, or teleported within their world, to [to]. On the player's
     * thread (their move or teleport event). Cheap when no group is bound to regions.
     */
    fun onMoved(player: Player, to: Location) {
        if (!groupService.hasActiveRegionGroups()) {
            lastRegions.remove(player.uniqueId)
            return
        }
        val regions = groupService.regionsAt(to)
        val previous = lastRegions.put(player.uniqueId, regions)
        // Unknown before (just joined or changed worlds) and in no region: their group was just
        // worked out from where they are, so there is nothing new to check.
        if (previous == regions || previous == null && regions.isEmpty()) return
        scheduleRegionCheck(player)
    }

    /**
     * [player] arrived in another world, or joined: the switch that follows works out their group
     * from where they are, so their regions are noted without a check of their own.
     */
    fun onArrived(player: Player) {
        if (!groupService.hasActiveRegionGroups()) return
        lastRegions[player.uniqueId] = groupService.regionsAt(player.location)
    }

    /** [uuid] quit. */
    fun forget(uuid: UUID) {
        lastRegions.remove(uuid)
        checkGeneration.remove(uuid)
        pendingChecks.remove(uuid)?.cancel()
    }

    private fun scheduleRegionCheck(player: Player) {
        val uuid = player.uniqueId
        val generation = generations.incrementAndGet()
        checkGeneration[uuid] = generation
        val handle = plugin.scheduler.runForEntityLater(player, config.regionDebounceTicks.toLong(), null) {
            // A later border crossing replaced this check.
            if (!checkGeneration.remove(uuid, generation)) return@runForEntityLater
            pendingChecks.remove(uuid)
            check(player, SwitchReason.REGION)
        }
        if (handle == null) {
            checkGeneration.remove(uuid, generation)
            return
        }
        pendingChecks.put(uuid, handle)?.cancel()
    }

    /** Checks [player]'s group now and switches them if it changed. Any thread. */
    fun check(player: Player, reason: SwitchReason) {
        if (!player.isOnline) return
        // Condition results are cached for a few seconds; a recheck wants them as they are now.
        if (reason == SwitchReason.CONDITION) plugin.serviceManager.conditionEvaluator.invalidateCache(player.uniqueId)
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            try {
                plugin.serviceManager.inventoryService.reevaluateGroup(player, reason)
            } catch (e: Exception) {
                Logging.error("Failed to check the group of ${player.name}", e)
            }
        }
    }

    /** One round of condition checks: every online player not already being switched. Global thread. */
    internal fun recheckConditions() {
        if (groupService.getAllGroups().none { it.conditions?.hasConditions() == true }) return
        val inventoryService = plugin.serviceManager.inventoryService
        plugin.plugin.server.onlinePlayers.forEach { player ->
            if (!inventoryService.isSwitching(player.uniqueId)) check(player, SwitchReason.CONDITION)
        }
    }

    private fun restartConditionTimer() {
        conditionTimer?.cancel()
        conditionTimer = null
        val seconds = config.conditionRecheckSeconds
        if (seconds <= 0) return
        val ticks = seconds * TICKS_PER_SECOND
        conditionTimer = plugin.scheduler.runGlobalTimer(ticks, ticks) {
            try {
                recheckConditions()
            } catch (e: Exception) {
                Logging.error("Failed to recheck conditional groups", e)
            }
        }
        Logging.debug { "Rechecking conditional groups every $seconds s" }
    }

    private companion object {
        const val TICKS_PER_SECOND = 20L
    }
}
