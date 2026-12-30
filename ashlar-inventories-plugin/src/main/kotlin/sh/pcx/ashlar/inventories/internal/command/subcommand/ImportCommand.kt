package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.import.ImportService
import sh.pcx.ashlar.inventories.internal.model.ImportMapping
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * Command for importing data from other inventory plugins.
 *
 * Usage:
 * - /ashinv import detect - Detect importable plugins
 * - /ashinv import preview <plugin> - Preview import (dry run)
 * - /ashinv import <plugin> [--confirm] - Execute import
 * - /ashinv import mapping <plugin> - Show/edit group mapping (also /ashinv import <plugin> mapping)
 * - /ashinv import report - Show the last import report
 */
class ImportCommand(private val importService: ImportService) : Subcommand {

    override val name = "import"
    override val aliases = emptyList<String>()
    override val permission = "ashlar.inventories.command.import"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-import")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-import")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService

        if (args.isEmpty()) {
            showHelp(messages, sender)
            return true
        }

        val subcommand = args[0].lowercase()

        return when (subcommand) {
            "detect" -> handleDetect(messages, sender)
            "preview" -> handlePreview(messages, sender, args.drop(1).toTypedArray())
            "mapping" -> {
                if (args.size < 2) {
                    messages.sendRaw(sender, "import-mapping-usage")
                    return true
                }
                handleMapping(messages, sender, args[1])
            }
            "report" -> handleReport(messages, sender)
            else -> {
                // Treat as plugin name; "<plugin> mapping" is the same as "mapping <plugin>"
                if (args.size >= 2 && args[1].equals("mapping", ignoreCase = true)) {
                    handleMapping(messages, sender, args[0])
                } else {
                    handleImport(messages, sender, args)
                }
            }
        }
    }

    private fun showHelp(messages: MessageService, sender: CommandSender) {
        messages.sendRaw(sender, "import-help",
            "sources" to importService.getSources().joinToString(", ") { "${it.id} (${it.name})" })
    }

    /** Every registered import source id, for the "Available:" lines. */
    private fun sendAvailableSources(messages: MessageService, sender: CommandSender) =
        messages.sendRaw(sender, "import-available", "sources" to importService.getSources().joinToString(", ") { it.id })

    /** An unknown source named [id], and the ones there are. */
    private fun sendUnknownSource(messages: MessageService, sender: CommandSender, id: String) {
        messages.sendRaw(sender, "import-unknown-source", "source" to id)
        sendAvailableSources(messages, sender)
    }

    private fun handleDetect(messages: MessageService, sender: CommandSender): Boolean {
        val availableSources = importService.detectSources()

        if (availableSources.isEmpty()) {
            messages.sendRaw(sender, "import-detect-none",
                "sources" to importService.getSources().joinToString(", ") { it.name })
            return true
        }

        messages.sendRaw(sender, "import-detect-header")

        availableSources.forEach { source ->
            val validation = source.validate()
            val apiStatus = if (source.hasApiAccess) {
                messages.getRawFor(sender, "import-detect-api")
            } else {
                messages.getRawFor(sender, "import-detect-files")
            }

            messages.sendRaw(sender, "import-detect-source",
                "name" to source.name, "id" to source.id, "status" to apiStatus,
                "players" to validation.playerCount.toString(), "groups" to validation.groupCount.toString())

            if (validation.warnings.isNotEmpty()) {
                messages.sendRaw(sender, "import-detect-warnings")
                validation.warnings.take(3).forEach { warning ->
                    messages.sendRaw(sender, "import-detect-warning", "warning" to warning)
                }
            }
            messages.blank(sender)
        }

        messages.sendRaw(sender, "import-detect-footer")
        return true
    }

    private suspend fun handlePreview(messages: MessageService, sender: CommandSender, args: Array<String>): Boolean {
        if (args.isEmpty()) {
            messages.sendRaw(sender, "import-preview-usage")
            sendAvailableSources(messages, sender)
            return true
        }

        val sourceId = args[0].lowercase()
        val source = importService.getSource(sourceId)

        if (source == null) {
            sendUnknownSource(messages, sender, args[0])
            return true
        }

        if (!source.isAvailable) {
            messages.sendRaw(sender, "import-source-no-data", "source" to source.name)
            return true
        }

        messages.sendRaw(sender, "import-preview-generating", "source" to source.name)

        // Load existing mapping or create default
        val mappingFile = importService.getMappingFile()
        var mapping = importService.loadMapping(mappingFile)

        if (mapping == null || mapping.source != sourceId) {
            // Create identity mapping
            val groups = source.getGroups()
            mapping = ImportMapping.identity(sourceId, groups)
        }

        val preview = importService.previewImport(sourceId, mapping)

        if (preview == null) {
            messages.sendRaw(sender, "import-preview-failed")
            return true
        }

        messages.blank(sender)
        messages.sendRaw(sender, "import-preview-summary",
            "source" to preview.source,
            "import" to (preview.totalPlayers - preview.playersToSkip).toString(),
            "skip" to preview.playersToSkip.toString(),
            "total" to preview.totalPlayers.toString())
        preview.mapping.groupMappings.forEach { (from, to) ->
            messages.sendRaw(sender, "import-preview-mapping", "source" to from, "target" to to)
        }
        if (preview.warnings.isNotEmpty()) {
            messages.blank(sender)
            messages.sendRaw(sender, "import-warnings-header")
            preview.warnings.forEach { messages.sendRaw(sender, "import-list-entry", "text" to it) }
        }
        messages.sendRaw(sender, "import-preview-next", "source" to sourceId)

        return true
    }

    private suspend fun handleImport(messages: MessageService, sender: CommandSender, args: Array<String>): Boolean {
        val sourceId = args[0].lowercase()
        val confirmed = args.any { it == "--confirm" || it == "-c" }

        val source = importService.getSource(sourceId)

        if (source == null) {
            sendUnknownSource(messages, sender, args[0])
            return true
        }

        if (!source.isAvailable) {
            messages.sendRaw(sender, "import-source-no-data", "source" to source.name)
            return true
        }

        // Load mapping
        val mappingFile = importService.getMappingFile()
        var mapping = importService.loadMapping(mappingFile)

        if (mapping == null || mapping.source != sourceId) {
            val groups = source.getGroups()
            mapping = ImportMapping.identity(sourceId, groups)
        }

        if (!confirmed) {
            // Show preview and ask for confirmation
            val preview = importService.previewImport(sourceId, mapping)

            if (preview == null) {
                messages.sendRaw(sender, "import-preview-failed")
                return true
            }

            messages.sendRaw(sender, "import-confirm-preview",
                "source" to source.name,
                "players" to (preview.totalPlayers - preview.playersToSkip).toString(),
                "skipped" to preview.playersToSkip.toString(),
                "groups" to preview.groups.size.toString())

            if (preview.warnings.isNotEmpty()) {
                messages.sendRaw(sender, "import-warnings-header")
                preview.warnings.forEach { warning ->
                    messages.sendRaw(sender, "import-list-entry", "text" to warning)
                }
                messages.blank(sender)
            }

            messages.sendRaw(sender, "import-confirm-hint", "source" to sourceId)
            return true
        }

        // Execute import
        messages.sendRaw(sender, "import-starting", "source" to source.name)

        val result = importService.executeImport(sourceId, mapping)

        messages.sendRaw(sender, "import-complete",
            "imported" to result.playersImported.toString(),
            "skipped" to result.playersSkipped.toString(),
            "failed" to result.playersFailed.toString(),
            "duration" to result.durationMs.toString())

        if (result.errors.isNotEmpty()) {
            messages.blank(sender)
            messages.sendRaw(sender, "import-errors-header", "count" to result.errors.size.toString())
            result.errors.take(5).forEach { error ->
                messages.sendRaw(sender, "import-list-entry", "text" to error.message)
            }
            if (result.errors.size > 5) {
                messages.sendRaw(sender, "import-errors-more", "count" to (result.errors.size - 5).toString())
            }
        }

        if (result.warnings.isNotEmpty()) {
            messages.blank(sender)
            messages.sendRaw(sender, "import-warnings-count", "count" to result.warnings.size.toString())
            result.warnings.take(3).forEach { warning ->
                messages.sendRaw(sender, "import-list-entry", "text" to warning)
            }
        }

        messages.blank(sender)
        messages.sendRaw(sender, "import-report-hint")

        return true
    }

    private fun handleMapping(messages: MessageService, sender: CommandSender, sourceId: String): Boolean {
        val source = importService.getSource(sourceId.lowercase())

        if (source == null) {
            sendUnknownSource(messages, sender, sourceId)
            return true
        }

        if (!source.isAvailable) {
            messages.sendRaw(sender, "import-source-unavailable", "source" to source.name)
            return true
        }

        val groups = source.getGroups()

        // Load existing mapping
        val mappingFile = importService.getMappingFile()
        val existingMapping = importService.loadMapping(mappingFile)

        messages.blank(sender)
        messages.sendRaw(sender, "import-mapping-header", "source" to source.name)
        messages.blank(sender)
        messages.sendRaw(sender, "import-mapping-columns")

        groups.forEach { group ->
            val targetGroup = existingMapping?.groupMappings?.get(group.name) ?: group.name
            val worlds = if (group.worlds.isNotEmpty()) {
                " [${group.worlds.joinToString(", ")}]"
            } else ""
            messages.sendRaw(sender, "import-mapping-entry", "group" to group.name, "worlds" to worlds, "target" to targetGroup)
        }

        messages.sendRaw(sender, "import-mapping-file", "source" to source.id)
        groups.take(3).forEach { group ->
            messages.sendRaw(sender, "import-mapping-file-entry", "group" to group.name)
        }
        messages.sendRaw(sender, "import-mapping-file-options")

        // Save default mapping if none exists
        if (existingMapping == null || existingMapping.source != source.id) {
            val defaultMapping = ImportMapping.identity(source.id, groups)
            importService.saveMapping(defaultMapping, mappingFile)
            messages.blank(sender)
            messages.sendRaw(sender, "import-mapping-created")
        }

        return true
    }

    private fun handleReport(messages: MessageService, sender: CommandSender): Boolean {
        val result = importService.getLastImportResult()

        if (result == null) {
            messages.sendRaw(sender, "import-report-none")
            return true
        }

        messages.sendRaw(sender, "import-report-summary",
            "source" to (result.details["source"] ?: "?").toString(),
            "result" to messages.getRawFor(sender, if (result.success) "import-report-success" else "import-report-incomplete"),
            "imported" to result.playersImported.toString(),
            "skipped" to result.playersSkipped.toString(),
            "failed" to result.playersFailed.toString(),
            "groups" to result.groupsProcessed.toString(),
            "duration" to result.durationMs.toString())
        if (result.errors.isNotEmpty()) {
            messages.blank(sender)
            messages.sendRaw(sender, "import-errors-header", "count" to result.errors.size.toString())
            result.errors.forEach { messages.sendRaw(sender, "import-list-entry", "text" to it.message) }
        }
        if (result.warnings.isNotEmpty()) {
            messages.blank(sender)
            messages.sendRaw(sender, "import-warnings-count", "count" to result.warnings.size.toString())
            result.warnings.forEach { messages.sendRaw(sender, "import-list-entry", "text" to it) }
        }
        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> {
                val options = mutableListOf("detect", "preview", "mapping", "report")
                options.addAll(importService.getSources().map { it.id })
                options.filter { it.lowercase().startsWith(args[0].lowercase()) }
            }
            2 -> {
                when (args[0].lowercase()) {
                    "preview", "mapping" -> {
                        importService.detectSources().map { it.id }
                            .filter { it.lowercase().startsWith(args[1].lowercase()) }
                    }
                    in importService.getSources().map { it.id } -> {
                        listOf("--confirm", "mapping")
                            .filter { it.lowercase().startsWith(args[1].lowercase()) }
                    }
                    else -> emptyList()
                }
            }
            else -> emptyList()
        }
    }
}
