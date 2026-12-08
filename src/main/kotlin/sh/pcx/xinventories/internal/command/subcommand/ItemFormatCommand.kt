package sh.pcx.xinventories.internal.command.subcommand

import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.platform.ServerPlatform
import sh.pcx.xinventories.internal.util.ItemCodec
import sh.pcx.xinventories.internal.util.ItemFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender

/**
 * `/xinv itemformat [status | verify | migrate [bukkit|paper-bytes]]`: the item format of the
 * stored records. `verify` reads every record and counts the formats; `migrate` backs the records
 * up and rewrites those in another format (the configured one by default).
 */
class ItemFormatCommand : Subcommand {

    override val name = "itemformat"
    override val permission = "xinventories.command.itemformat"
    override val usage = "/xinv itemformat [status|verify|migrate [${ItemFormat.entries.joinToString("|") { it.id }}]]"
    override val description = "Show, check or convert the item format of stored inventories"

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val service = plugin.serviceManager.itemFormatService
        when (args.getOrNull(0)?.lowercase() ?: "status") {
            "status" -> status(plugin, sender)
            "verify" -> {
                sender.sendMessage("Reading every stored record...")
                val report = withContext(Dispatchers.IO) { service.verify() }
                sender.sendMessage("Records: ${report.total}")
                report.byFormat.forEach { (format, count) -> sender.sendMessage("  ${format.id}: $count") }
                if (report.partlyUnreadable > 0) {
                    sender.sendMessage("  with items that cannot be read: ${report.partlyUnreadable}")
                }
                if (report.unreadable > 0) {
                    sender.sendMessage("  not readable on this server: ${report.unreadable} (see the console)")
                }
            }
            "migrate" -> {
                val target = args.getOrNull(1)?.let { ItemFormat.fromId(it) }
                    ?: if (args.size > 1) {
                        sender.sendMessage("Unknown format '${args[1]}'. Usage: $usage")
                        return true
                    } else {
                        plugin.configManager.mainConfig.storage.itemFormat
                    }
                if (ItemCodec.effectiveFormat(target) != target) {
                    sender.sendMessage("${ServerPlatform.kind.displayName} cannot write the ${target.id} format.")
                    return true
                }
                sender.sendMessage("Backing up the stored records, then converting them to ${target.id}...")
                val report = try {
                    withContext(Dispatchers.IO) { service.migrate(target) }
                } catch (e: Exception) {
                    sender.sendMessage("Not converted: ${e.message}")
                    return true
                }
                service.log(report)
                sender.sendMessage("Backup: ${report.backup}")
                sender.sendMessage(
                    "Converted ${report.converted}, already ${target.id} ${report.alreadyInFormat}, " +
                        "saved meanwhile ${report.changedMeanwhile}, of ${report.total}."
                )
                if (report.leftAsTheyAre > 0) {
                    sender.sendMessage("${report.leftAsTheyAre} record(s) left as they are; see the console.")
                }
                if (target != ItemCodec.writeFormat) {
                    sender.sendMessage(
                        "New saves still use ${ItemCodec.writeFormat.id}: set storage.item-format to ${target.id} " +
                            "and reload to keep them in ${target.id}."
                    )
                }
            }
            else -> sender.sendMessage("Usage: $usage")
        }
        return true
    }

    private suspend fun status(plugin: PluginContext, sender: CommandSender) {
        val config = plugin.configManager.mainConfig.storage
        val service = plugin.serviceManager.itemFormatService
        sender.sendMessage("Item format (storage.item-format): ${config.itemFormat.id}")
        sender.sendMessage("New records are written as: ${ItemCodec.writeFormat.id}")
        // A file read: off the sender's thread (the server thread for the console).
        val last = withContext(Dispatchers.IO) { service.lastMigration() }
        if (last == null) {
            sender.sendMessage("No conversion on record.")
        } else {
            val converted = if (last.contains("converted")) ", ${last.getInt("converted")} converted" else ""
            val leftAlone = last.getInt("left-as-they-are")
            val left = if (leftAlone > 0) ", $leftAlone left as they were" else ""
            sender.sendMessage(
                "Last conversion: to ${last.getString("format")} at ${last.getString("completed")}$converted$left"
            )
        }
        sender.sendMessage("/xinv itemformat verify reads every record; /xinv itemformat migrate converts them.")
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
