package sh.pcx.ashlar.inventories.internal.command.subcommand

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.platform.sendMessage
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

        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))
        sender.sendMessage(Component.text()
            .append(messages.getFor(sender, "stats-header"))
            .build())
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        // General
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-general")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-uptime"), metricsService.getUptimeFormatted()))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-online-players"), "${metrics.onlinePlayers}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-players-with-data"), "${metrics.totalPlayersWithData}"))

        // Storage
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-storage")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-type"), metrics.storageType))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-size"), formatBytes(metrics.storageSizeBytes)))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-entries"), "${metrics.entryCount}"))

        // Cache
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-cache")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-size"), "${metrics.cacheStats.size}/${metrics.cacheStats.maxSize}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-hit-rate"), "${String.format("%.1f", metrics.cacheStats.hitRate * 100)}%"))

        // Performance
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-performance")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-avg-save"), "${String.format("%.2f", metrics.avgSaveTimeMs)}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-avg-load"), "${String.format("%.2f", metrics.avgLoadTimeMs)}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-saves-min"), "${metrics.savesPerMinute.toInt()}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-loads-min"), "${metrics.loadsPerMinute.toInt()}"))

        // Sync (if enabled)
        if (metrics.syncEnabled) {
            sender.sendMessage(Component.empty())
            sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-sync")))
            sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-status"), messages.getRawFor(sender, "stats-enabled"), NamedTextColor.GREEN))
            sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-server-id"), metrics.syncServerId ?: messages.getRawFor(sender, "value-none")))
        }

        // Audit (if enabled)
        if (metrics.auditEnabled) {
            sender.sendMessage(Component.empty())
            sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-audit")))
            sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-entries"), "${metrics.auditEntryCount}"))
            sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-size"), formatBytes(metrics.auditStorageSizeBytes)))
        }

        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-details-hint")))
        sender.sendMessage(Component.empty())
    }

    private fun showCacheStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val cache = metricsService.getCacheMetrics()

        sender.sendMessage(Component.empty())
        sender.sendMessage(messages.getFor(sender, "stats-heading-cache-statistics"))
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        if (!cache.enabled) {
            sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-cache-is-disabled")))
            return
        }

        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-status"), messages.getRawFor(sender, "stats-enabled"), NamedTextColor.GREEN))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-size"), "${cache.size}/${cache.maxSize}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-fill"), "${String.format("%.1f", cache.size.toDouble() / cache.maxSize * 100)}%"))
        sender.sendMessage(Component.empty())
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-hit-count"), "${cache.hitCount}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-miss-count"), "${cache.missCount}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-hit-rate"), "${String.format("%.2f", cache.hitRate * 100)}%"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-evictions"), "${cache.evictionCount}"))
        sender.sendMessage(Component.empty())
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-dirty-entries"), "${cache.dirtyEntries}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-write-behind-delay"), "${cache.writeBehindDelayMs}ms"))
    }

    private suspend fun showStorageStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val storage = metricsService.getStorageMetrics()

        sender.sendMessage(Component.empty())
        sender.sendMessage(messages.getFor(sender, "stats-heading-storage-statistics"))
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        val healthColor = if (storage.isHealthy) NamedTextColor.GREEN else NamedTextColor.RED
        val healthText = messages.getRawFor(sender, if (storage.isHealthy) "stats-healthy" else "stats-unhealthy")

        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-type"), storage.type))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-status"), healthText, healthColor))
        sender.sendMessage(Component.empty())
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-size"), formatBytes(storage.sizeBytes)))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-entries"), "${storage.entryCount}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-players"), "${storage.playerCount}"))
        sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-groups"), "${storage.groupCount}"))

        if (storage.playerCount > 0) {
            val avgEntriesPerPlayer = storage.entryCount.toDouble() / storage.playerCount
            sender.sendMessage(formatStat("  ", messages.getFor(sender, "stats-avg-entries-player"), String.format("%.1f", avgEntriesPerPlayer)))
        }
    }

    private fun showPerformanceStats(messages: MessageService, sender: CommandSender, metricsService: sh.pcx.ashlar.inventories.internal.service.MetricsService) {
        val perf = metricsService.getPerformanceMetrics()

        sender.sendMessage(Component.empty())
        sender.sendMessage(messages.getFor(sender, "stats-heading-performance-metrics"))
        sender.sendMessage(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        // Save timings
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-save-operations")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-total"), "${perf.totalSaves}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-per-minute"), "${perf.savesPerMinute.toInt()}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-avg-time"), "${String.format("%.2f", perf.avgSaveTimeMs)}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-min-time"), "${perf.minSaveTimeMs}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-max-time"), "${perf.maxSaveTimeMs}ms"))

        // Load timings
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-load-operations")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-total"), "${perf.totalLoads}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-per-minute"), "${perf.loadsPerMinute.toInt()}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-avg-time"), "${String.format("%.2f", perf.avgLoadTimeMs)}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-min-time"), "${perf.minLoadTimeMs}ms"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-max-time"), "${perf.maxLoadTimeMs}ms"))

        // Errors
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-errors")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-total-errors"), "${perf.totalErrors}"))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-error-rate"), "${String.format("%.4f", perf.errorRate * 100)}%"))

        // Throughput
        sender.sendMessage(Component.empty())
        sender.sendMessage(Component.text("  ").append(messages.getFor(sender, "stats-heading-throughput")))
        sender.sendMessage(formatStat("    ", messages.getFor(sender, "stats-ops-minute"), "${perf.operationsPerMinute.toInt()}"))
    }

    private fun formatStat(indent: String, label: Component, value: String, valueColor: NamedTextColor = NamedTextColor.WHITE): Component {
        return Component.text()
            .append(Component.text(indent))
            .append(label.colorIfAbsent(NamedTextColor.GRAY))
            .append(Component.text(": ", NamedTextColor.DARK_GRAY))
            .append(Component.text(value, valueColor))
            .build()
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
