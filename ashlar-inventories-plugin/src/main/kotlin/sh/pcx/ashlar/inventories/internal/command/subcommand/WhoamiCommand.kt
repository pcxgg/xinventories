package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command to show which group a player is in and why.
 * Usage: /ashinv whoami
 */
class WhoamiCommand : Subcommand {

    override val name = "whoami"
    override val aliases = listOf("who", "me")
    override val permission = "ashlar.inventories.command"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-whoami")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-whoami")
    override val playerOnly = true

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val player = sender as Player
        val groupService = plugin.serviceManager.groupService
        val inventoryService = plugin.serviceManager.inventoryService
        val conditionEvaluator = plugin.serviceManager.conditionEvaluator

        // Get current group
        val currentGroupName = inventoryService.getCurrentGroup(player)
            ?: groupService.getGroupForPlayer(player).name
        val currentGroup = groupService.getGroup(currentGroupName)

        val messages = plugin.serviceManager.messageService
        val matchReason = groupService.getGroupMatchReason(player)
        messages.sendRaw(sender, "whoami-status",
            "world" to player.world.name, "group" to currentGroupName,
            "gamemode" to sh.pcx.ashlar.inventories.internal.util.Labels.gameMode(messages, player.gameMode), "reason" to matchReason)

        // Show conditions if group has them
        currentGroup?.conditions?.let { conditions ->
            if (conditions.hasConditions()) {
                val result = conditionEvaluator.evaluateConditions(player, currentGroup)

                messages.sendRaw(sender, "whoami-conditions")

                if (result.matchedConditions.isNotEmpty()) {
                    messages.sendRaw(sender, "whoami-conditions-matched", "conditions" to result.matchedConditions.joinToString(", "))
                }

                if (result.failedConditions.isNotEmpty()) {
                    messages.sendRaw(sender, "whoami-conditions-failed", "conditions" to result.failedConditions.joinToString(", "))
                }
            }
        }

        // Show other groups that could match
        val otherMatchingGroups = groupService.getAllGroups()
            .filter { it.name != currentGroupName }
            .filter { group ->
                val worldName = player.world.name
                group.worlds.contains(worldName) ||
                group.matchesPattern(worldName) ||
                (group.conditions?.hasConditions() == true &&
                    conditionEvaluator.evaluateConditions(player, group).matches)
            }

        if (otherMatchingGroups.isNotEmpty()) {
            messages.sendRaw(sender, "whoami-other-groups")

            for (group in otherMatchingGroups.sortedByDescending { it.priority }.take(5)) {
                messages.sendRaw(sender, "whoami-other-group", "group" to group.name, "priority" to group.priority.toString())
            }
        }

        // Check if locked
        val lockingService = plugin.serviceManager.lockingService
        val lock = lockingService.getLock(player.uniqueId)
        if (lock != null) {
            messages.sendRaw(sender, "whoami-locked",
                "reason" to (lock.reason ?: messages.getRawFor(sender, "whoami-no-reason")),
                "time" to lock.getRemainingTimeString())
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return emptyList()
    }
}
