package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import sh.pcx.ashlar.inventories.internal.platform.sendMessage
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * Command for viewing and searching audit logs.
 *
 * Usage:
 * - /ashinv audit <player> [--limit 50]
 * - /ashinv audit search <action> [--from date] [--to date]
 * - /ashinv audit export <file> [--from date] [--to date]
 * - /ashinv audit stats - Show audit statistics
 */
class AuditCommand : Subcommand {

    override val name = "audit"
    override val permission = "ashlar.inventories.admin.audit"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-audit")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-audit")

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val auditService = plugin.serviceManager.auditService
        val messages = plugin.serviceManager.messageService

        if (auditService == null || !auditService.isEnabled) {
            messages.sendRaw(sender, "audit-disabled")
            return true
        }

        if (args.isEmpty()) {
            messages.sendRaw(sender, "audit-usage")
            return true
        }

        when (args[0].lowercase()) {
            "search" -> handleSearch(plugin, sender, args.drop(1).toTypedArray())
            "export" -> handleExport(plugin, sender, args.drop(1).toTypedArray())
            "stats" -> handleStats(plugin, sender)
            else -> handlePlayerLookup(plugin, sender, args)
        }

        return true
    }

    private suspend fun handlePlayerLookup(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val auditService = plugin.serviceManager.auditService ?: return
        val messages = plugin.serviceManager.messageService

        val playerName = args[0]
        val limit = parseLimit(args)

        // Try to find player UUID
        val offlinePlayer = PlayerLookup.find(plugin, playerName)
        if (offlinePlayer == null) {
            messages.sendRaw(sender, "audit-player-not-found", "player" to playerName)
            return
        }

        val uuid = offlinePlayer.uniqueId
        val entries = auditService.getEntriesForPlayer(uuid, limit)

        if (entries.isEmpty()) {
            messages.sendRaw(sender, "audit-player-none", "player" to playerName)
            return
        }

        messages.sendRaw(sender, "audit-player-header", "player" to playerName, "count" to entries.size.toString())
        sender.sendMessage(Component.text("----------------------------------------", NamedTextColor.DARK_GRAY))

        for (entry in entries) {
            sender.sendMessage(formatEntry(messages, sender, entry))
        }

        sender.sendMessage(Component.text("----------------------------------------", NamedTextColor.DARK_GRAY))
    }

    private suspend fun handleSearch(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val auditService = plugin.serviceManager.auditService ?: return
        val messages = plugin.serviceManager.messageService
        val actions = AuditAction.entries.joinToString(", ") { it.name }

        if (args.isEmpty()) {
            messages.sendRaw(sender, "audit-search-usage", "actions" to actions)
            return
        }

        val actionName = args[0]
        val action = AuditAction.fromName(actionName)
        if (action == null) {
            messages.sendRaw(sender, "audit-unknown-action", "action" to actionName, "actions" to actions)
            return
        }

        val from = parseDate(args, "--from")
        val to = parseDate(args, "--to")
        val limit = parseLimit(args)

        val entries = auditService.searchByAction(action, from, to, limit)

        if (entries.isEmpty()) {
            messages.sendRaw(sender, "audit-search-none", "action" to actionName)
            return
        }

        messages.sendRaw(sender, "audit-search-header", "action" to actionName, "count" to entries.size.toString())
        sender.sendMessage(Component.text("----------------------------------------", NamedTextColor.DARK_GRAY))

        for (entry in entries) {
            sender.sendMessage(formatEntry(messages, sender, entry))
        }

        sender.sendMessage(Component.text("----------------------------------------", NamedTextColor.DARK_GRAY))
    }

    private suspend fun handleExport(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val auditService = plugin.serviceManager.auditService ?: return
        val messages = plugin.serviceManager.messageService

        if (args.isEmpty()) {
            messages.sendRaw(sender, "audit-export-usage")
            return
        }

        if (!sender.hasPermission("ashlar.inventories.admin.audit.export")) {
            messages.sendRaw(sender, "audit-export-no-permission")
            return
        }

        var fileName = args[0]
        if (!fileName.endsWith(".csv")) {
            fileName += ".csv"
        }

        val from = parseDate(args, "--from") ?: Instant.now().minus(30, ChronoUnit.DAYS)
        val to = parseDate(args, "--to") ?: Instant.now()

        val entries = auditService.getEntriesInRange(from, to)

        if (entries.isEmpty()) {
            messages.sendRaw(sender, "audit-export-none")
            return
        }

        val outputFile = File(plugin.plugin.dataFolder, "exports/$fileName")
        val success = auditService.exportToCsv(entries, outputFile)

        if (success) {
            messages.sendRaw(sender, "audit-exported", "count" to entries.size.toString(), "file" to outputFile.absolutePath)
        } else {
            messages.sendRaw(sender, "audit-export-failed")
        }
    }

    private suspend fun handleStats(plugin: PluginContext, sender: CommandSender) {
        val auditService = plugin.serviceManager.auditService ?: return
        val messages = plugin.serviceManager.messageService

        val entryCount = auditService.getEntryCount()
        val storageSize = auditService.getStorageSize()
        val config = auditService.config
        fun onOff(on: Boolean) = messages.getRawFor(sender, if (on) "audit-enabled" else "audit-disabled-word")

        messages.sendRaw(sender, "audit-stats",
            "count" to entryCount.toString(),
            "size" to formatBytes(storageSize),
            "days" to config.retentionDays.toString(),
            "views" to onOff(config.logViews),
            "saves" to onOff(config.logSaves))
    }

    private fun formatEntry(messages: MessageService, sender: CommandSender, entry: AuditEntry): Component {
        val timestamp = LocalDateTime.ofInstant(entry.timestamp, ZoneId.systemDefault())
            .format(timeFormatter)

        val parts = arrayOf(
            "time" to timestamp, "actor" to entry.actorName,
            "action" to entry.action.displayName, "target" to entry.targetName
        )
        val line = if (entry.action.isDestructive) {
            messages.getFor(sender, "audit-entry-destructive", *parts)
        } else {
            messages.getFor(sender, "audit-entry", *parts)
        }
        val component = Component.text().append(line)

        if (entry.group != null) {
            component.append(messages.getFor(sender, "audit-entry-group", "group" to entry.group))
        }

        if (entry.details != null) {
            component.hoverEvent(HoverEvent.showText(
                Component.text(entry.details, NamedTextColor.WHITE)
            ))
        }

        return component.build()
    }

    private fun parseLimit(args: Array<String>): Int {
        val limitIndex = args.indexOfFirst { it == "--limit" }
        return if (limitIndex >= 0 && limitIndex + 1 < args.size) {
            args[limitIndex + 1].toIntOrNull() ?: 50
        } else {
            50
        }
    }

    private fun parseDate(args: Array<String>, flag: String): Instant? {
        val flagIndex = args.indexOfFirst { it == flag }
        if (flagIndex < 0 || flagIndex + 1 >= args.size) return null

        val dateStr = args[flagIndex + 1]
        return try {
            val localDate = java.time.LocalDate.parse(dateStr, dateFormatter)
            localDate.atStartOfDay(ZoneId.systemDefault()).toInstant()
        } catch (e: Exception) {
            null
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
            else -> "${bytes / (1024 * 1024 * 1024)} GB"
        }
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> {
                val suggestions = mutableListOf("search", "export", "stats")
                suggestions.addAll(Bukkit.getOnlinePlayers().map { it.name })
                suggestions.filter { it.startsWith(args[0], ignoreCase = true) }
            }
            2 -> when (args[0].lowercase()) {
                "search" -> AuditAction.entries.map { it.name }
                    .filter { it.startsWith(args[1], ignoreCase = true) }
                else -> listOf("--limit").filter { it.startsWith(args[1], ignoreCase = true) }
            }
            3 -> when (args[0].lowercase()) {
                "search" -> listOf("--from", "--to", "--limit")
                    .filter { it.startsWith(args[2], ignoreCase = true) }
                else -> if (args[1] == "--limit") emptyList() else listOf("--limit")
            }
            else -> listOf("--from", "--to", "--limit")
                .filter { !args.contains(it) }
                .filter { it.startsWith(args.last(), ignoreCase = true) }
        }
    }
}
