package sh.pcx.ashlar.inventories.internal.command.subcommand

import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.BulkOperationResult
import sh.pcx.ashlar.inventories.internal.service.BulkOperationStatus
import sh.pcx.ashlar.inventories.internal.service.BulkOperationProgress
import sh.pcx.ashlar.inventories.internal.service.MessageService
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Command for performing bulk operations on player inventories.
 *
 * Usage:
 * - /ashinv bulk clear <group> [--confirm]
 * - /ashinv bulk apply-template <group> <template> [--confirm]
 * - /ashinv bulk reset-stats <group> [--confirm]
 * - /ashinv bulk export <group> <file>
 */
class BulkCommand : Subcommand {

    override val name = "bulk"
    override val permission = "ashlar.inventories.admin.bulk"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-bulk")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-bulk")

    // Track pending confirmations
    private val pendingConfirmations = ConcurrentHashMap<UUID, PendingBulkOperation>()

    private data class PendingBulkOperation(
        val operation: String,
        val group: String,
        val args: List<String>,
        val timestamp: Long = System.currentTimeMillis()
    ) {
        fun isExpired(): Boolean = System.currentTimeMillis() - timestamp > 30_000 // 30 seconds
    }

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        if (args.isEmpty()) {
            messages.sendRaw(sender, "bulk-usage")
            return true
        }

        when (args[0].lowercase()) {
            "clear" -> handleClear(plugin, sender, args.drop(1).toTypedArray())
            "apply-template" -> handleApplyTemplate(plugin, sender, args.drop(1).toTypedArray())
            "reset-stats" -> handleResetStats(plugin, sender, args.drop(1).toTypedArray())
            "export" -> handleExport(plugin, sender, args.drop(1).toTypedArray())
            "status" -> handleStatus(plugin, sender)
            "cancel" -> handleCancel(plugin, sender, args.drop(1).toTypedArray())
            else -> {
                messages.sendRaw(sender, "bulk-unknown-operation", "operation" to args[0])
                messages.sendRaw(sender, "bulk-usage")
            }
        }

        return true
    }

    /** Reports every 50th player processed. */
    private fun progress(messages: MessageService, sender: CommandSender): (BulkOperationProgress) -> Unit = { progress ->
        if (progress.processed % 50 == 0) {
            messages.sendRaw(sender, "bulk-progress",
                "processed" to progress.processed.toString(), "total" to progress.totalPlayers.toString(),
                "percent" to progress.percentComplete.toString())
        }
    }

    /** The counts of a finished clear, template or stats operation. */
    private fun sendResult(messages: MessageService, sender: CommandSender, result: BulkOperationResult) {
        messages.sendRaw(sender, "bulk-result",
            "players" to result.totalPlayers.toString(), "success" to result.successCount.toString(),
            "failed" to result.failCount.toString(), "duration" to result.durationMs.toString())
    }

    private suspend fun handleClear(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (args.isEmpty()) {
            messages.sendRaw(sender, "bulk-clear-usage")
            return
        }

        val groupName = args[0]
        val hasConfirm = args.contains("--confirm")
        val senderId = getSenderId(sender)

        // Verify group exists
        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "bulk-group-not-found", "group" to groupName)
            return
        }

        if (!hasConfirm) {
            // Store pending confirmation
            pendingConfirmations[senderId] = PendingBulkOperation("clear", groupName, emptyList())
            messages.sendRaw(sender, "bulk-clear-confirm", "group" to groupName)
            return
        }

        // Execute operation
        messages.sendRaw(sender, "bulk-clear-starting", "group" to groupName)

        val result = plugin.serviceManager.bulkOperationService.clearGroup(sender, groupName, progress(messages, sender))

        // Report result
        when (result.status) {
            BulkOperationStatus.COMPLETED -> {
                messages.sendRaw(sender, "bulk-clear-completed")
                sendResult(messages, sender, result)
            }
            BulkOperationStatus.FAILED -> messages.sendRaw(sender, "bulk-clear-failed", "error" to messages.describe(sender, result.problem))
            BulkOperationStatus.CANCELLED -> messages.sendRaw(sender, "bulk-clear-cancelled")
            else -> {}
        }

        pendingConfirmations.remove(senderId)
    }

    private suspend fun handleApplyTemplate(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (args.size < 2) {
            messages.sendRaw(sender, "bulk-template-usage")
            return
        }

        val groupName = args[0]
        val templateName = args[1]
        val hasConfirm = args.contains("--confirm")
        val senderId = getSenderId(sender)

        // Verify group exists
        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "bulk-group-not-found", "group" to groupName)
            return
        }

        // Verify template exists
        if (plugin.serviceManager.templateService.getTemplate(templateName) == null) {
            messages.sendRaw(sender, "bulk-template-not-found", "template" to templateName)
            return
        }

        if (!hasConfirm) {
            pendingConfirmations[senderId] = PendingBulkOperation("apply-template", groupName, listOf(templateName))
            messages.sendRaw(sender, "bulk-template-confirm", "group" to groupName, "template" to templateName)
            return
        }

        messages.sendRaw(sender, "bulk-template-starting", "group" to groupName)

        val result = plugin.serviceManager.bulkOperationService.applyTemplateToGroup(
            sender, groupName, templateName, progress(messages, sender)
        )

        when (result.status) {
            BulkOperationStatus.COMPLETED -> {
                messages.sendRaw(sender, "bulk-template-completed")
                sendResult(messages, sender, result)
            }
            BulkOperationStatus.FAILED -> messages.sendRaw(sender, "bulk-template-failed", "error" to messages.describe(sender, result.problem))
            BulkOperationStatus.CANCELLED -> messages.sendRaw(sender, "bulk-template-cancelled")
            else -> {}
        }

        pendingConfirmations.remove(senderId)
    }

    private suspend fun handleResetStats(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (args.isEmpty()) {
            messages.sendRaw(sender, "bulk-stats-usage")
            return
        }

        val groupName = args[0]
        val hasConfirm = args.contains("--confirm")
        val senderId = getSenderId(sender)

        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "bulk-group-not-found", "group" to groupName)
            return
        }

        if (!hasConfirm) {
            pendingConfirmations[senderId] = PendingBulkOperation("reset-stats", groupName, emptyList())
            messages.sendRaw(sender, "bulk-stats-confirm", "group" to groupName)
            return
        }

        messages.sendRaw(sender, "bulk-stats-starting", "group" to groupName)

        val result = plugin.serviceManager.bulkOperationService.resetStatsForGroup(sender, groupName, progress(messages, sender))

        when (result.status) {
            BulkOperationStatus.COMPLETED -> {
                messages.sendRaw(sender, "bulk-stats-completed")
                sendResult(messages, sender, result)
            }
            BulkOperationStatus.FAILED -> messages.sendRaw(sender, "bulk-stats-failed", "error" to messages.describe(sender, result.problem))
            BulkOperationStatus.CANCELLED -> messages.sendRaw(sender, "bulk-stats-cancelled")
            else -> {}
        }

        pendingConfirmations.remove(senderId)
    }

    private suspend fun handleExport(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (args.size < 2) {
            messages.sendRaw(sender, "bulk-export-usage")
            return
        }

        val groupName = args[0]
        var fileName = args[1]

        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "bulk-group-not-found", "group" to groupName)
            return
        }

        // Ensure file has .json extension
        if (!fileName.endsWith(".json")) {
            fileName += ".json"
        }

        val outputFile = File(plugin.plugin.dataFolder, "exports/$fileName")

        messages.sendRaw(sender, "bulk-export-starting", "group" to groupName)

        val result = plugin.serviceManager.bulkOperationService.exportGroup(sender, groupName, outputFile, progress(messages, sender))

        when (result.status) {
            BulkOperationStatus.COMPLETED -> messages.sendRaw(sender, "bulk-export-completed",
                "players" to result.successCount.toString(), "file" to outputFile.absolutePath,
                "duration" to result.durationMs.toString())
            BulkOperationStatus.FAILED -> messages.sendRaw(sender, "bulk-export-failed", "error" to messages.describe(sender, result.problem))
            BulkOperationStatus.CANCELLED -> messages.sendRaw(sender, "bulk-export-cancelled")
            else -> {}
        }
    }

    private fun handleStatus(plugin: PluginContext, sender: CommandSender) {
        val messages = plugin.serviceManager.messageService
        val activeOps = plugin.serviceManager.bulkOperationService.getActiveOperations()

        if (activeOps.isEmpty()) {
            messages.sendRaw(sender, "bulk-status-none")
            return
        }

        messages.sendRaw(sender, "bulk-status-header")
        for (op in activeOps) {
            messages.sendRaw(sender, "bulk-status-entry",
                "id" to op.operationId, "operation" to op.operationType.toString(), "group" to op.group,
                "processed" to op.processed.toString(), "total" to op.totalPlayers.toString(),
                "percent" to op.percentComplete.toString())
        }
    }

    private suspend fun handleCancel(plugin: PluginContext, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (args.isEmpty()) {
            messages.sendRaw(sender, "bulk-cancel-usage")
            return
        }

        val operationId = args[0]
        val cancelled = plugin.serviceManager.bulkOperationService.cancelOperation(operationId)

        if (cancelled) {
            messages.sendRaw(sender, "bulk-cancelled", "id" to operationId)
        } else {
            messages.sendRaw(sender, "bulk-cancel-not-found", "id" to operationId)
        }
    }

    private fun getSenderId(sender: CommandSender): UUID {
        return if (sender is org.bukkit.entity.Player) {
            sender.uniqueId
        } else {
            UUID(0, 0) // Console UUID
        }
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> listOf("clear", "apply-template", "reset-stats", "export", "status", "cancel")
                .filter { it.startsWith(args[0], ignoreCase = true) }
            2 -> when (args[0].lowercase()) {
                "clear", "apply-template", "reset-stats", "export" ->
                    plugin.serviceManager.groupService.getAllGroups()
                        .map { it.name }
                        .filter { it.startsWith(args[1], ignoreCase = true) }
                "cancel" ->
                    plugin.serviceManager.bulkOperationService.getActiveOperations()
                        .map { it.operationId }
                        .filter { it.startsWith(args[1], ignoreCase = true) }
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "apply-template" ->
                    plugin.serviceManager.templateService.getAllTemplates()
                        .map { it.name }
                        .filter { it.startsWith(args[2], ignoreCase = true) }
                "clear", "reset-stats" -> listOf("--confirm")
                    .filter { it.startsWith(args[2], ignoreCase = true) }
                else -> emptyList()
            }
            4 -> when (args[0].lowercase()) {
                "apply-template" -> listOf("--confirm")
                    .filter { it.startsWith(args[3], ignoreCase = true) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}
