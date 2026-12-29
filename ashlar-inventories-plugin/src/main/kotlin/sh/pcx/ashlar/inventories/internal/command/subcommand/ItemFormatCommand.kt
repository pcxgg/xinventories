package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender

/**
 * `/ashinv itemformat [status | verify | migrate [bukkit|paper-bytes]]`: the item format of the
 * stored records. `verify` reads every record and counts the formats; `migrate` backs the records
 * up and rewrites those in another format (the configured one by default).
 */
class ItemFormatCommand : Subcommand {

    override val name = "itemformat"
    override val permission = "ashlar.inventories.command.itemformat"
    override fun usage(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "usage-itemformat").replace("{formats}", ItemFormat.entries.joinToString("|") { it.id })
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-itemformat")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val service = plugin.serviceManager.itemFormatService
        val messages = plugin.serviceManager.messageService
        when (args.getOrNull(0)?.lowercase() ?: "status") {
            "status" -> status(plugin, sender)
            "verify" -> {
                messages.sendRaw(sender, "itemformat-verify-reading")
                val report = withContext(Dispatchers.IO) { service.verify() }
                messages.sendRaw(sender, "itemformat-verify-records", "count" to report.total.toString())
                report.byFormat.forEach { (format, count) ->
                    messages.sendRaw(sender, "itemformat-verify-format", "format" to format.id, "count" to count.toString())
                }
                if (report.partlyUnreadable > 0) {
                    messages.sendRaw(sender, "itemformat-verify-partly", "count" to report.partlyUnreadable.toString())
                }
                if (report.unreadable > 0) {
                    messages.sendRaw(sender, "itemformat-verify-unreadable", "count" to report.unreadable.toString())
                }
            }
            "migrate" -> {
                val target = args.getOrNull(1)?.let { ItemFormat.fromId(it) }
                    ?: if (args.size > 1) {
                        messages.sendRaw(sender, "itemformat-unknown-format", "format" to args[1], "usage" to usage(messages, sender))
                        return true
                    } else {
                        plugin.configManager.mainConfig.storage.itemFormat
                    }
                if (ItemCodec.effectiveFormat(target) != target) {
                    messages.sendRaw(sender, "itemformat-cannot-write",
                        "platform" to ServerPlatform.kind.displayName, "format" to target.id)
                    return true
                }
                messages.sendRaw(sender, "itemformat-migrating", "format" to target.id)
                val report = try {
                    withContext(Dispatchers.IO) { service.migrate(target) }
                } catch (e: Exception) {
                    messages.sendRaw(sender, "itemformat-not-converted", "error" to messages.describe(sender, e))
                    return true
                }
                service.log(report)
                messages.sendRaw(sender, "itemformat-backup", "backup" to report.backup.toString())
                messages.sendRaw(sender, "itemformat-migrated",
                    "converted" to report.converted.toString(), "format" to target.id,
                    "already" to report.alreadyInFormat.toString(), "meanwhile" to report.changedMeanwhile.toString(),
                    "total" to report.total.toString())
                if (report.leftAsTheyAre > 0) {
                    messages.sendRaw(sender, "itemformat-left", "count" to report.leftAsTheyAre.toString())
                }
                if (target != ItemCodec.writeFormat) {
                    messages.sendRaw(sender, "itemformat-new-saves",
                        "current" to ItemCodec.writeFormat.id, "format" to target.id)
                }
            }
            else -> messages.sendRaw(sender, "itemformat-usage", "usage" to usage(messages, sender))
        }
        return true
    }

    private suspend fun status(plugin: PluginContext, sender: CommandSender) {
        val config = plugin.configManager.mainConfig.storage
        val service = plugin.serviceManager.itemFormatService
        val messages = plugin.serviceManager.messageService
        messages.sendRaw(sender, "itemformat-status-setting", "format" to config.itemFormat.id)
        messages.sendRaw(sender, "itemformat-status-written", "format" to ItemCodec.writeFormat.id)
        // A file read: off the sender's thread (the server thread for the console).
        val last = withContext(Dispatchers.IO) { service.lastMigration() }
        if (last == null) {
            messages.sendRaw(sender, "itemformat-status-none")
        } else {
            val converted = if (last.contains("converted")) {
                messages.getRawFor(sender, "itemformat-status-converted").replace("{count}", last.getInt("converted").toString())
            } else ""
            val leftAlone = last.getInt("left-as-they-are")
            val left = if (leftAlone > 0) {
                messages.getRawFor(sender, "itemformat-status-left").replace("{count}", leftAlone.toString())
            } else ""
            messages.sendRaw(sender, "itemformat-status-last",
                "format" to last.getString("format").toString(), "time" to last.getString("completed").toString(),
                "converted" to converted, "left" to left)
        }
        messages.sendRaw(sender, "itemformat-status-hint")
    }

    override fun tabComplete(
        plugin: PluginContext,
        sender: CommandSender,
        args: Array<String>,
    ): List<String> = when (args.size) {
        1 -> listOf("status", "verify", "migrate").filter { it.startsWith(args[0].lowercase()) }
        2 -> if (args[0].equals("migrate", ignoreCase = true)) {
            ItemFormat.entries.map { it.id }.filter { it.startsWith(args[1].lowercase()) }
        } else {
            emptyList()
        }
        else -> emptyList()
    }
}
