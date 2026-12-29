package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.service.CacheMetrics
import sh.pcx.ashlar.inventories.internal.service.PerformanceMetrics
import sh.pcx.ashlar.inventories.internal.service.PluginMetrics
import sh.pcx.ashlar.inventories.internal.service.StorageMetrics
import sh.pcx.ashlar.inventories.internal.platform.lore

/**
 * Statistics dashboard GUI showing plugin health and performance metrics.
 *
 * Features:
 * - Storage statistics (total players, data size, backend type)
 * - Cache performance (hit rate, size, memory usage)
 * - Operation counts (saves/loads per minute)
 * - Error rates
 * - Sync status (if enabled)
 * - Refresh button
 * - Colored indicators (green=good, yellow=warning, red=critical)
 */
class StatisticsDashboardGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-stats-title"),
    45
) {
    private var metrics: PluginMetrics? = null
    private var cacheMetrics: CacheMetrics? = null
    private var storageMetrics: StorageMetrics? = null
    private var performanceMetrics: PerformanceMetrics? = null

    // Read in the background and filled on the viewer's thread, then opened (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) { loadMetrics() }

    private suspend fun loadMetrics() {
        val metricsService = plugin.serviceManager.metricsService

        offThread {
            metrics = metricsService.getMetrics()
            cacheMetrics = metricsService.getCacheMetrics()
            storageMetrics = metricsService.getStorageMetrics()
            performanceMetrics = metricsService.getPerformanceMetrics()
        }

        setupItems()
    }

    private fun setupItems() {
        items.clear()

        // Fill border
        fillBorder(GUIComponents.filler())

        // Storage statistics (left side)
        setupStorageStats()

        // Cache performance (center)
        setupCacheStats()

        // Performance metrics (right side)
        setupPerformanceStats()

        // Sync status (bottom center)
        setupSyncStatus()

        // Navigation
        setupNavigation()
    }

    private fun setupStorageStats() {
        val storage = storageMetrics
        val m = metrics

        // Storage header
        setItem(1, 1, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-stats-storage-statistics"))
            .lore(messages.lines("gui-stats-storage-lore",
                "backend" to (storage?.type ?: messages.getRaw("gui-stats-unknown")),
                "players" to "${storage?.playerCount ?: 0}", "entries" to "${storage?.entryCount ?: 0}",
                "groups" to "${storage?.groupCount ?: 0}"))
            .build()
        )

        // Data size indicator
        val sizeMB = storage?.sizeMB ?: 0.0
        val sizeColor = when {
            sizeMB < 100 -> NamedTextColor.GREEN
            sizeMB < 500 -> NamedTextColor.YELLOW
            else -> NamedTextColor.RED
        }

        setItem(2, 1, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-stats-data-size"))
            .lore(messages.get("gui-stats-data-size-mb", "size" to String.format("%.2f", sizeMB)).colorIfAbsent(sizeColor))
            .lore(messages.lines("gui-stats-data-size-bytes", "bytes" to "${storage?.sizeBytes ?: 0}"))
            .build()
        )

        // Health indicator
        val healthy = storage?.isHealthy ?: false
        val healthMaterial = if (healthy) Material.LIME_DYE else Material.RED_DYE

        setItem(3, 1, GUIItemBuilder()
            .material(healthMaterial)
            .name(messages.get("gui-stats-storage-health"))
            .lore(messages.lines(if (healthy) "gui-stats-healthy" else "gui-stats-unhealthy"))
            .build()
        )
    }

    private fun setupCacheStats() {
        val cache = cacheMetrics

        // Cache header
        val cacheEnabled = cache?.enabled ?: false
        val cacheMaterial = if (cacheEnabled) Material.ENDER_EYE else Material.ENDER_PEARL

        setItem(1, 4, GUIItemBuilder()
            .material(cacheMaterial)
            .name(messages.get("gui-stats-cache-performance"))
            .lore(messages.lines(if (cacheEnabled) "gui-stats-cache-enabled" else "gui-stats-cache-disabled",
                "size" to "${cache?.size ?: 0}", "max" to "${cache?.maxSize ?: 0}", "dirty" to "${cache?.dirtyEntries ?: 0}"))
            .build()
        )

        // Hit rate indicator
        val hitRate = (cache?.hitRate ?: 0.0) * 100
        val hitRateColor = when {
            hitRate >= 80 -> NamedTextColor.GREEN
            hitRate >= 50 -> NamedTextColor.YELLOW
            else -> NamedTextColor.RED
        }

        setItem(2, 4, GUIItemBuilder()
            .material(Material.TARGET)
            .name(messages.get("gui-stats-hit-rate"))
            .lore(Component.text(String.format("%.1f%%", hitRate), hitRateColor))
            .lore(messages.lines("gui-stats-hit-rate-lore", "hits" to "${cache?.hitCount ?: 0}", "misses" to "${cache?.missCount ?: 0}"))
            .build()
        )

        // Eviction count
        setItem(3, 4, GUIItemBuilder()
            .material(Material.HOPPER)
            .name(messages.get("gui-stats-evictions"))
            .lore(messages.lines("gui-stats-evictions-lore",
                "count" to "${cache?.evictionCount ?: 0}", "delay" to "${cache?.writeBehindDelayMs ?: 0}"))
            .build()
        )
    }

    private fun setupPerformanceStats() {
        val perf = performanceMetrics
        val m = metrics

        // Operations header
        setItem(1, 7, GUIItemBuilder()
            .material(Material.REDSTONE)
            .name(messages.get("gui-stats-operation-metrics"))
            .lore(messages.lines("gui-stats-operations-lore",
                "saves" to String.format("%.1f", perf?.savesPerMinute ?: 0.0),
                "loads" to String.format("%.1f", perf?.loadsPerMinute ?: 0.0),
                "total_saves" to "${perf?.totalSaves ?: 0}", "total_loads" to "${perf?.totalLoads ?: 0}"))
            .build()
        )

        // Timing stats
        val avgSaveTime = perf?.avgSaveTimeMs ?: 0.0
        val timingColor = when {
            avgSaveTime < 50 -> NamedTextColor.GREEN
            avgSaveTime < 200 -> NamedTextColor.YELLOW
            else -> NamedTextColor.RED
        }

        setItem(2, 7, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-stats-timing"))
            .lore(messages.get("gui-stats-timing-save", "time" to String.format("%.1f", avgSaveTime)).colorIfAbsent(timingColor))
            .lore(messages.lines("gui-stats-timing-lore",
                "load" to String.format("%.1f", perf?.avgLoadTimeMs ?: 0.0),
                "min_save" to "${perf?.minSaveTimeMs ?: 0}", "max_save" to "${perf?.maxSaveTimeMs ?: 0}",
                "min_load" to "${perf?.minLoadTimeMs ?: 0}", "max_load" to "${perf?.maxLoadTimeMs ?: 0}"))
            .build()
        )

        // Error rate
        val errorRate = (perf?.errorRate ?: 0.0) * 100
        val errorColor = when {
            errorRate < 1 -> NamedTextColor.GREEN
            errorRate < 5 -> NamedTextColor.YELLOW
            else -> NamedTextColor.RED
        }
        val errorMaterial = when {
            errorRate < 1 -> Material.LIME_DYE
            errorRate < 5 -> Material.YELLOW_DYE
            else -> Material.RED_DYE
        }

        setItem(3, 7, GUIItemBuilder()
            .material(errorMaterial)
            .name(messages.get("gui-stats-error-rate"))
            .lore(Component.text(String.format("%.2f%%", errorRate), errorColor))
            .lore(messages.lines("gui-stats-error-rate-lore", "count" to "${perf?.totalErrors ?: 0}"))
            .build()
        )
    }

    private fun setupSyncStatus() {
        val m = metrics
        val syncEnabled = m?.syncEnabled ?: false

        if (syncEnabled) {
            setItem(4, 4, GUIItemBuilder()
                .material(Material.ENDER_PEARL)
                .name(messages.get("gui-stats-sync-status"))
                .lore(messages.lines("gui-stats-sync-enabled", "server" to (m?.syncServerId ?: messages.getRaw("gui-stats-unknown"))))
                .build()
            )
        } else {
            setItem(4, 4, GUIItemBuilder()
                // Not a barrier: that is the close button's icon.
                .material(Material.GRAY_DYE)
                .name(messages.get("gui-stats-sync-status"))
                .lore(messages.lines("gui-stats-sync-disabled"))
                .build()
            )
        }

        // Uptime
        val metricsService = plugin.serviceManager.metricsService
        setItem(4, 2, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-stats-uptime"))
            .lore(Component.text(metricsService.getUptimeFormatted(), NamedTextColor.WHITE))
            .build()
        )

        // Online players
        setItem(4, 6, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-stats-online-players"))
            .lore(messages.lines("gui-stats-players-lore",
                "online" to "${m?.onlinePlayers ?: 0}", "total" to "${m?.totalPlayersWithData ?: 0}"))
            .build()
        )
    }

    private fun setupNavigation() {
        // Refresh button
        setItem(4, 0, GUIItemBuilder()
            .material(Material.SUNFLOWER)
            .name(messages.get("gui-stats-refresh"))
            .lore(messages.lines("gui-stats-refresh-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                StatisticsDashboardGUI(plugin).open(player)
            }
            .build()
        )

        // Audit log shortcut
        setItem(4, 1, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-stats-view-audit-log"))
            .lore(messages.lines("gui-stats-view-audit-log-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                AuditLogGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(4, 8, GUIComponents.closeButton(messages))
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
