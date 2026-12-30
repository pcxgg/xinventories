package sh.pcx.ashlar.inventories.internal.command.subcommand

import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * Command for viewing plugin statistics and metrics.
 *
 * Usage:
 * - /ashinv stats - Overview of all statistics
 * - /ashinv stats cache - Cache statistics
 * - /ashinv stats storage - Storage statistics
 * - /ashinv stats performance - Performance metrics
 */
class StatsCommand : Subcommand {

    override val name = "stats"
    override val aliases = listOf("metrics", "statistics")
    override val permission = "ashlar.inventories.admin.stats"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-stats")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-stats")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val metricsService = plugin.serviceManager.metricsService
        val messages = plugin.serviceManager.messageService

        when (args.getOrNull(0)?.lowercase()) {
            "cache" -> showCacheStats(messages, sender, metricsService)
            "storage" -> showStorageStats(messages, sender, metricsService)
            "performance" -> showPerformanceStats(messages, sender, metricsService)
            else -> showOverview(plugin, messages, sender, metricsService)
        }

        return true
    }

    private suspend fun showOverview(plugin: PluginContext, messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val metrics = metricsService.getMetrics()

        messages.blank(sender)
        messages.sendRaw(sender, "stats-rule")
        messages.sendRaw(sender, "stats-header")
        messages.sendRaw(sender, "stats-rule")

        // General
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-general")
        messages.sendFigure(sender, "stats-line", "stats-uptime", metricsService.getUptimeFormatted())
        messages.sendFigure(sender, "stats-line", "stats-online-players", "${metrics.onlinePlayers}")
        messages.sendFigure(sender, "stats-line", "stats-players-with-data", "${metrics.totalPlayersWithData}")

        // Storage
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-storage")
        messages.sendFigure(sender, "stats-line", "stats-type", metrics.storageType)
        messages.sendFigure(sender, "stats-line", "stats-size", formatBytes(metrics.storageSizeBytes))
        messages.sendFigure(sender, "stats-line", "stats-entries", "${metrics.entryCount}")

        // Cache
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-cache")
        messages.sendFigure(sender, "stats-line", "stats-size", "${metrics.cacheStats.size}/${metrics.cacheStats.maxSize}")
        messages.sendFigure(sender, "stats-line", "stats-hit-rate", "${String.format("%.1f", metrics.cacheStats.hitRate * 100)}%")

        // Performance
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-performance")
        messages.sendFigure(sender, "stats-line", "stats-avg-save", "${String.format("%.2f", metrics.avgSaveTimeMs)}ms")
        messages.sendFigure(sender, "stats-line", "stats-avg-load", "${String.format("%.2f", metrics.avgLoadTimeMs)}ms")
        messages.sendFigure(sender, "stats-line", "stats-saves-min", "${metrics.savesPerMinute.toInt()}")
        messages.sendFigure(sender, "stats-line", "stats-loads-min", "${metrics.loadsPerMinute.toInt()}")

        // Sync (if enabled)
        if (metrics.syncEnabled) {
            messages.blank(sender)
            messages.sendRaw(sender, "stats-heading-sync")
            messages.sendFigure(sender, "stats-line-good", "stats-status", messages.getRawFor(sender, "stats-enabled"))
            messages.sendFigure(sender, "stats-line", "stats-server-id", metrics.syncServerId ?: messages.getRawFor(sender, "value-none"))
        }

        // Audit (if enabled)
        if (metrics.auditEnabled) {
            messages.blank(sender)
            messages.sendRaw(sender, "stats-heading-audit")
            messages.sendFigure(sender, "stats-line", "stats-entries", "${metrics.auditEntryCount}")
            messages.sendFigure(sender, "stats-line", "stats-size", formatBytes(metrics.auditStorageSizeBytes))
        }

        messages.blank(sender)
        messages.sendRaw(sender, "stats-rule")
        messages.sendRaw(sender, "stats-details-hint")
        messages.blank(sender)
    }

    private fun showCacheStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val cache = metricsService.getCacheMetrics()

        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-cache-statistics")
        messages.sendRaw(sender, "stats-rule-short")

        if (!cache.enabled) {
            messages.sendRaw(sender, "stats-heading-cache-is-disabled")
            return
        }

        messages.sendFigure(sender, "stats-line-good", "stats-status", messages.getRawFor(sender, "stats-enabled"))
        messages.sendFigure(sender, "stats-line-short", "stats-size", "${cache.size}/${cache.maxSize}")
        messages.sendFigure(sender, "stats-line-short", "stats-fill", "${String.format("%.1f", cache.size.toDouble() / cache.maxSize * 100)}%")
        messages.blank(sender)
        messages.sendFigure(sender, "stats-line-short", "stats-hit-count", "${cache.hitCount}")
        messages.sendFigure(sender, "stats-line-short", "stats-miss-count", "${cache.missCount}")
        messages.sendFigure(sender, "stats-line-short", "stats-hit-rate", "${String.format("%.2f", cache.hitRate * 100)}%")
        messages.sendFigure(sender, "stats-line-short", "stats-evictions", "${cache.evictionCount}")
        messages.blank(sender)
        messages.sendFigure(sender, "stats-line-short", "stats-dirty-entries", "${cache.dirtyEntries}")
        messages.sendFigure(sender, "stats-line-short", "stats-write-behind-delay", "${cache.writeBehindDelayMs}ms")
    }

    private suspend fun showStorageStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val storage = metricsService.getStorageMetrics()

        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-storage-statistics")
        messages.sendRaw(sender, "stats-rule-short")

        val healthText = messages.getRawFor(sender, if (storage.isHealthy) "stats-healthy" else "stats-unhealthy")

        messages.sendFigure(sender, "stats-line-short", "stats-type", storage.type)
        messages.sendFigure(sender, if (storage.isHealthy) "stats-line-good" else "stats-line-bad", "stats-status", healthText)
        messages.blank(sender)
        messages.sendFigure(sender, "stats-line-short", "stats-size", formatBytes(storage.sizeBytes))
        messages.sendFigure(sender, "stats-line-short", "stats-entries", "${storage.entryCount}")
        messages.sendFigure(sender, "stats-line-short", "stats-players", "${storage.playerCount}")
        messages.sendFigure(sender, "stats-line-short", "stats-groups", "${storage.groupCount}")

        if (storage.playerCount > 0) {
            val avgEntriesPerPlayer = storage.entryCount.toDouble() / storage.playerCount
            messages.sendFigure(sender, "stats-line-short", "stats-avg-entries-player", String.format("%.1f", avgEntriesPerPlayer))
        }
    }

    private fun showPerformanceStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val perf = metricsService.getPerformanceMetrics()

        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-performance-metrics")
        messages.sendRaw(sender, "stats-rule-short")

        // Save timings
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-save-operations")
        messages.sendFigure(sender, "stats-line", "stats-total", "${perf.totalSaves}")
        messages.sendFigure(sender, "stats-line", "stats-per-minute", "${perf.savesPerMinute.toInt()}")
        messages.sendFigure(sender, "stats-line", "stats-avg-time", "${String.format("%.2f", perf.avgSaveTimeMs)}ms")
        messages.sendFigure(sender, "stats-line", "stats-min-time", "${perf.minSaveTimeMs}ms")
        messages.sendFigure(sender, "stats-line", "stats-max-time", "${perf.maxSaveTimeMs}ms")

        // Load timings
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-load-operations")
        messages.sendFigure(sender, "stats-line", "stats-total", "${perf.totalLoads}")
        messages.sendFigure(sender, "stats-line", "stats-per-minute", "${perf.loadsPerMinute.toInt()}")
        messages.sendFigure(sender, "stats-line", "stats-avg-time", "${String.format("%.2f", perf.avgLoadTimeMs)}ms")
        messages.sendFigure(sender, "stats-line", "stats-min-time", "${perf.minLoadTimeMs}ms")
        messages.sendFigure(sender, "stats-line", "stats-max-time", "${perf.maxLoadTimeMs}ms")

        // Errors
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-errors")
        messages.sendFigure(sender, "stats-line", "stats-total-errors", "${perf.totalErrors}")
        messages.sendFigure(sender, "stats-line", "stats-error-rate", "${String.format("%.4f", perf.errorRate * 100)}%")

        // Throughput
        messages.blank(sender)
        messages.sendRaw(sender, "stats-heading-throughput")
        messages.sendFigure(sender, "stats-line", "stats-ops-minute", "${perf.operationsPerMinute.toInt()}")
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${String.format("%.1f", bytes / 1024.0)} KB"
            bytes < 1024 * 1024 * 1024 -> "${String.format("%.1f", bytes / (1024.0 * 1024))} MB"
            else -> "${String.format("%.2f", bytes / (1024.0 * 1024 * 1024))} GB"
        }
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> listOf("cache", "storage", "performance")
                .filter { it.startsWith(args[0], ignoreCase = true) }
            else -> emptyList()
        }
    }
}
