package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Converts/migrates data between storage backends.
 */
class ConvertCommand : Subcommand {

    override val name = "convert"
    override val aliases = listOf("migrate")
    override val permission = "ashlar.inventories.command.convert"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-convert")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-convert")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val migrationService = plugin.serviceManager.migrationService

        if (args.size < 2) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            messages.sendRaw(sender, "convert-types", "types" to TYPES.joinToString())
            return true
        }

        // Check if migration is already in progress
        if (migrationService.isMigrationInProgress()) {
            messages.send(sender, "convert-in-progress")
            return true
        }

        val from = try {
            StorageType.valueOf(args[0].uppercase())
        } catch (e: Exception) {
            messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-convert-types").replace("{types}", TYPES.joinToString()))
            return true
        }

        val to = try {
            StorageType.valueOf(args[1].uppercase())
        } catch (e: Exception) {
            messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-convert-types").replace("{types}", TYPES.joinToString()))
            return true
        }

        if (from == to) {
            messages.sendRaw(sender, "convert-same-type")
            return true
        }

        // Validate configurations
        migrationService.validateStorageConfig(from).onFailure { e ->
            messages.sendRaw(sender, "convert-invalid-from", "type" to from.toString(), "error" to messages.describe(sender, e))
            return true
        }

        migrationService.validateStorageConfig(to).onFailure { e ->
            messages.sendRaw(sender, "convert-invalid-to", "type" to to.toString(), "error" to messages.describe(sender, e))
            return true
        }

        messages.send(sender, "convert-started", "source" to from.name)

        val result = migrationService.migrate(from, to)

        result.fold(
            onSuccess = { report ->
                messages.send(sender, "convert-complete", "count" to report.playersProcessed.toString())

                if (report.errors.isNotEmpty()) {
                    messages.sendRaw(sender, "convert-errors", "count" to report.errors.size.toString())
                }
            },
            onFailure = { e ->
                messages.send(sender, "convert-failed")
                messages.sendRaw(sender, "convert-error", "error" to messages.describe(sender, e))
            }
        )

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        val types = TYPES

        return when (args.size) {
            1 -> types.filter { it.startsWith(args[0].lowercase()) }
            2 -> types.filter { it.startsWith(args[1].lowercase()) && it != args[0].lowercase() }
            else -> emptyList()
        }
    }

    private companion object {
        val TYPES = StorageType.entries.map { it.name.lowercase() }
    }
}
