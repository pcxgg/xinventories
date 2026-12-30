package sh.pcx.ashlar.inventories.internal.hook

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.BackgroundRefreshCache
import sh.pcx.mortar.integrations.placeholders.Expansions
import org.bukkit.OfflinePlayer
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * PlaceholderAPI expansion for Ashlar Inventories.
 *
 * Placeholders:
 * - %ashinv_group% - Current group name
 * - %ashinv_group_display% - Current group display name (with formatting)
 * - %ashinv_bypass% - Whether player has bypass enabled
 * - %ashinv_groups_count% - Total number of groups
 * - %ashinv_storage_type% - Current storage backend type
 * - %ashinv_cache_size% - Current cache size
 * - %ashinv_cache_max% - Maximum cache size
 * - %ashinv_cache_hit_rate% - Cache hit rate percentage
 * - %ashinv_version% - Plugin version
 * - %ashinv_item_count% - Total items in inventory
 * - %ashinv_empty_slots% - Empty inventory slots
 * - %ashinv_armor_count% - Equipped armor pieces
 * - %ashinv_version_count% - Number of saved versions
 * - %ashinv_death_count% - Number of death records
 * - %ashinv_balance% - Per-group economy balance
 * - %ashinv_last_save% - Last save timestamp
 * - %ashinv_locked% - "true" or "false"
 * - %ashinv_lock_reason% - Lock reason if locked
 *
 * version_count and death_count come from storage. Placeholders are resolved on the server
 * thread, so those are read in the background and the last value is shown (refreshed at most
 * every [COUNT_MAX_AGE_MILLIS]; "0" until the first read is done). While storage cannot be
 * reached they show the `placeholder-unavailable` message, not a count.
 *
 * Registered through Mortar under `ashinv` and, until 3.0, under `xinventories`. Mortar breaks `%`,
 * colour codes and tags in a value with an invisible character, so another plugin cannot be made to
 * read a player's text (a lock reason) as formatting or as another placeholder.
 */
class PlaceholderAPIHook(
    private val plugin: PluginContext,
    refreshScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {

    companion object {
        private val TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault())

        const val IDENTIFIER = "ashinv"

        /** The identifier of xInventories 1.x, registered as well until 3.0. */
        const val OLD_IDENTIFIER = "xinventories"

        const val COUNT_MAX_AGE_MILLIS = 30_000L

        /** Every placeholder, without its identifier. */
        val KEYS = listOf(
            "group", "group_display", "groups_count", "bypass", "locked", "lock_reason", "item_count", "empty_slots",
            "armor_count", "version_count", "death_count", "balance", "last_save", "storage_type", "cache_size", "cache_max",
            "cache_hit_rate", "version"
        )
    }

    private val scope = refreshScope

    private val versionCounts = BackgroundRefreshCache<java.util.UUID, Int>(scope, COUNT_MAX_AGE_MILLIS) { uuid ->
        plugin.serviceManager.versioningService.getVersionCount(uuid)
    }

    private val deathCounts = BackgroundRefreshCache<java.util.UUID, Int>(scope, COUNT_MAX_AGE_MILLIS) { uuid ->
        plugin.serviceManager.deathRecoveryService.getDeathRecordCount(uuid)
    }

    private var registered = emptyList<Expansions.Registered>()

    /** Registers both identifiers; false when PlaceholderAPI took neither. */
    fun register(): Boolean {
        registered = listOf(IDENTIFIER, OLD_IDENTIFIER).map { id ->
            Expansions.register(plugin.plugin, id) { values ->
                KEYS.forEach { key -> values.value(key) { player: OfflinePlayer? -> onRequest(player, key) } }
            }
        }.filter { it.registered() }
        return registered.isNotEmpty()
    }

    /** Takes the placeholders back and stops the background reads. */
    fun shutdown() {
        registered.forEach { it.unregister() }
        registered = emptyList()
        scope.cancel()
    }

    /** The value of the placeholder [params] (one of [KEYS]) for [player]; null for an unknown one. */
    fun onRequest(player: OfflinePlayer?, params: String): String? {
        val online = player?.player

        return when (params.lowercase()) {
            // =========================================================================
            // Group Information
            // =========================================================================

            "group" -> {
                if (online == null) return "N/A"
                plugin.serviceManager.inventoryService.getCurrentGroup(online)
                    ?: plugin.serviceManager.groupService.getGroupForWorld(online.world).name
            }

            "group_display" -> {
                if (online == null) return "N/A"
                val groupName = plugin.serviceManager.inventoryService.getCurrentGroup(online)
                    ?: plugin.serviceManager.groupService.getGroupForWorld(online.world).name

                // Get the group and return its display name (capitalized)
                val group = plugin.serviceManager.groupService.getGroup(groupName)
                group?.name?.replaceFirstChar { it.uppercase() } ?: groupName
            }

            "groups_count" -> {
                plugin.serviceManager.groupService.getAllGroups().size.toString()
            }

            // =========================================================================
            // Player Status
            // =========================================================================

            "bypass" -> {
                if (online == null) return "false"
                plugin.serviceManager.inventoryService.hasBypass(online).toString()
            }

            "locked" -> {
                if (player == null) return "false"
                plugin.serviceManager.lockingService.isLocked(player.uniqueId).toString()
            }

            "lock_reason" -> {
                if (player == null) return ""
                plugin.serviceManager.lockingService.getLock(player.uniqueId)?.reason ?: ""
            }

            // =========================================================================
            // Inventory Statistics
            // =========================================================================

            "item_count" -> {
                if (online == null) return "0"
                countInventoryItems(online)
            }

            "empty_slots" -> {
                if (online == null) return "0"
                countEmptySlots(online)
            }

            "armor_count" -> {
                if (online == null) return "0"
                countArmorPieces(online)
            }

            // =========================================================================
            // Version & Death Records
            // =========================================================================

            "version_count" -> {
                if (player == null) return "0"
                if (!plugin.serviceManager.storageService.isAvailable) return unavailable(player)
                getVersionCount(player)
            }

            "death_count" -> {
                if (player == null) return "0"
                if (!plugin.serviceManager.storageService.isAvailable) return unavailable(player)
                getDeathCount(player)
            }

            // =========================================================================
            // Economy
            // =========================================================================

            "balance" -> {
                if (online == null) return "0.00"
                getGroupBalance(online)
            }

            // =========================================================================
            // Timestamps
            // =========================================================================

            "last_save" -> {
                if (online == null) return "N/A"
                getLastSaveTimestamp(online)
            }

            // =========================================================================
            // Storage & Cache
            // =========================================================================

            "storage_type" -> {
                plugin.configManager.mainConfig.storage.type.name.lowercase()
            }

            "cache_size" -> {
                plugin.serviceManager.storageService.getCacheStats().size.toString()
            }

            "cache_max" -> {
                plugin.serviceManager.storageService.getCacheStats().maxSize.toString()
            }

            "cache_hit_rate" -> {
                val rate = plugin.serviceManager.storageService.getCacheStats().hitRate
                String.format("%.1f%%", rate * 100)
            }

            // =========================================================================
            // Plugin Info
            // =========================================================================

            "version" -> {
                @Suppress("DEPRECATION")
                plugin.plugin.description.version
            }

            else -> null
        }
    }

    /**
     * Counts the total number of non-empty items in a player's inventory.
     */
    private fun countInventoryItems(player: org.bukkit.entity.Player): String {
        var count = 0

        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val item = player.inventory.getItem(i)
            if (item != null && !item.type.isAir) {
                count++
            }
        }

        // Offhand
        val offhand = player.inventory.itemInOffHand
        if (!offhand.type.isAir) {
            count++
        }

        return count.toString()
    }

    /**
     * Counts the number of empty slots in a player's inventory.
     */
    private fun countEmptySlots(player: org.bukkit.entity.Player): String {
        var emptyCount = 0

        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val item = player.inventory.getItem(i)
            if (item == null || item.type.isAir) {
                emptyCount++
            }
        }

        return emptyCount.toString()
    }

    /**
     * Counts the number of equipped armor pieces.
     */
    private fun countArmorPieces(player: org.bukkit.entity.Player): String {
        var count = 0

        player.inventory.armorContents.forEach { item ->
            if (item != null && !item.type.isAir) {
                count++
            }
        }

        return count.toString()
    }

    /** What a storage placeholder shows while storage cannot be reached, in [player]'s language. */
    private fun unavailable(player: OfflinePlayer): String {
        val messages = plugin.serviceManager.messageService
        return messages.stripTags(messages.getRawFor(player.player, "placeholder-unavailable"))
    }

    /**
     * Gets the number of saved versions for a player.
     */
    private fun getVersionCount(player: OfflinePlayer): String =
        (versionCounts.get(player.uniqueId) ?: 0).toString()

    /**
     * Gets the number of death records for a player.
     */
    private fun getDeathCount(player: OfflinePlayer): String =
        (deathCounts.get(player.uniqueId) ?: 0).toString()

    /**
     * Gets the player's balance for their current group.
     */
    private fun getGroupBalance(player: org.bukkit.entity.Player): String {
        return try {
            // From memory only: placeholders are resolved on the server thread. Balances are read
            // when players join; one that is not in memory yet is read in the background.
            val economy = plugin.serviceManager.economyService
            val balance = if (economy.isEnabled() && economy.isSeparateByGroup()) {
                val group = economy.currentGroupOf(player)
                economy.cachedBalance(player.uniqueId, group) ?: run {
                    economy.warm(player.uniqueId)
                    0.0
                }
            } else {
                economy.getBalance(player)
            }
            String.format("%.2f", balance)
        } catch (e: Exception) {
            "0.00"
        }
    }

    /**
     * Gets the timestamp of the player's last inventory save.
     */
    private fun getLastSaveTimestamp(player: org.bukkit.entity.Player): String {
        return try {
            val snapshot = plugin.serviceManager.inventoryService.getActiveSnapshot(player)
            if (snapshot != null) {
                TIMESTAMP_FORMATTER.format(snapshot.timestamp)
            } else {
                "N/A"
            }
        } catch (e: Exception) {
            "N/A"
        }
    }
}
