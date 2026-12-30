package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.StorageService.Availability

/**
 * Shows whether storage can be reached and, while it cannot (protected mode), since when, how
 * often it was tried, when the next attempt is due, why the last one failed, and what waits for it.
 * Usage: /ashinv status
 */
class StatusCommand : Subcommand {

    override val name = "status"
    override val permission = "ashlar.inventories.command.status"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-status")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-status")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val services = plugin.serviceManager
        val messages = services.messageService
        val status = services.storageService.connectionStatus()
        val now = System.currentTimeMillis()
        val type = status.type.name

        messages.sendRaw(sender, "status-header")
        when (status.availability) {
            Availability.CONNECTED -> messages.sendRaw(sender, "status-storage-connected", "type" to type)
            Availability.CONNECTING, Availability.LOST -> {
                val since = seconds(status.unavailableSince?.let { now - it })
                val next = seconds(status.nextAttemptAt?.let { it - now })
                val placeholders = arrayOf(
                    "type" to type,
                    "since" to since,
                    "attempts" to status.attempts.toString(),
                    "next" to next
                )
                if (status.availability == Availability.CONNECTING) {
                    messages.sendRaw(sender, "status-storage-connecting", *placeholders)
                } else {
                    messages.sendRaw(sender, "status-storage-lost", *placeholders)
                }
                status.lastError?.let { messages.sendRaw(sender, "status-storage-error", "error" to it) }
                messages.sendRaw(sender, "status-protected")
            }
        }
        messages.sendRaw(sender, "status-pending", "count" to status.pendingSaves.toString())
        messages.sendRaw(
            sender, "status-awaiting", "count" to services.inventoryService.awaitingStorageCount().toString()
        )
        sendMembership(messages, sender, services.groupService.membership.state)
        return true
    }

    /** Whole seconds, never negative; "?" when unknown. */
    private fun seconds(millis: Long?): String = millis?.let { (it.coerceAtLeast(0) / 1000).toString() } ?: "?"
}
