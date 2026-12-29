package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Force saves player inventory.
 */
class SaveCommand : Subcommand {

    override val name = "save"
    override val permission = "ashlar.inventories.command.save"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-save")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-save")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val inventoryService = plugin.serviceManager.inventoryService

        val target: Player? = when {
            args.isNotEmpty() -> {
                // Check permission for saving others
                if (!sender.hasPermission("ashlar.inventories.command.save.others")) {
                    messages.send(sender, "no-permission")
                    return true
                }
                Bukkit.getPlayer(args[0])
            }
            sender is Player -> sender
            else -> {
                messages.send(sender, "player-only")
                return true
            }
        }

        if (target == null) {
            messages.send(sender, "player-not-found", "player" to (args.getOrNull(0) ?: ""))
            return true
        }

        val success = inventoryService.saveInventory(target)

        if (success) {
            if (target == sender) {
                messages.send(sender, "inventory-saved-self")
            } else {
                messages.send(sender, "inventory-saved", "player" to target.name)
            }
        } else {
            messages.send(sender, "inventory-save-failed", "player" to target.name)
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        if (args.size == 1 && sender.hasPermission("ashlar.inventories.command.save.others")) {
            return Bukkit.getOnlinePlayers()
                .map { it.name }
                .filter { it.lowercase().startsWith(args[0].lowercase()) }
        }
        return emptyList()
    }
}
