package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.InventoryService.ReturnResult

/**
 * Teleports a player back to their last location in another group (save-location).
 * Usage: /ashinv return [group]; without a group, the group they were in before the current one.
 */
class ReturnCommand : Subcommand {

    override val name = "return"
    override val aliases = listOf("back")
    override val permission = "ashlar.inventories.command.return"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-return")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-return")
    override val playerOnly = true

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val player = sender as Player
        val messages = plugin.serviceManager.messageService
        val (result, group, refusal) = plugin.serviceManager.inventoryService.returnToGroup(player, args.firstOrNull())
        val name = group ?: ""
        when (result) {
            ReturnResult.TELEPORTED -> messages.send(player, "return-success", "group" to name)
            ReturnResult.NO_LOCATION -> messages.send(player, "return-no-location", "group" to name)
            ReturnResult.UNSAFE -> messages.send(player, "return-unsafe", "group" to name)
            ReturnResult.SAME_GROUP -> messages.send(player, "return-same-group", "group" to name)
            ReturnResult.NO_PREVIOUS_GROUP -> messages.send(player, "return-no-previous")
            ReturnResult.UNKNOWN_GROUP -> messages.send(player, "group-not-found", "group" to name)
            ReturnResult.FAILED -> if (refusal != null) plugin.tell(player, refusal) else messages.send(player, "return-failed", "group" to name)
        }
        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        if (args.size != 1) return emptyList()
        return plugin.serviceManager.groupService.getAllGroups().map { it.name }
            .filter { it.startsWith(args[0], ignoreCase = true) }
    }
}
