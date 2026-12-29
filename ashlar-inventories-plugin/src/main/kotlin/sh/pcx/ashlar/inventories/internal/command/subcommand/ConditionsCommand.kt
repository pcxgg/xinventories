package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command to view conditions for a group.
 * Usage: /ashinv conditions <group>
 */
class ConditionsCommand : Subcommand {

    override val name = "conditions"
    override val aliases = listOf("cond")
    override val permission = "ashlar.inventories.command.group"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-conditions")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-conditions")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val groupService = plugin.serviceManager.groupService

        if (args.isEmpty()) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }

        val groupName = args[0]
        val group = groupService.getGroup(groupName)

        if (group == null) {
            messages.send(sender, "group-not-found", "group" to groupName)
            return true
        }

        val conditions = group.conditions

        messages.sendRaw(sender, "conditions-header", "group" to groupName)

        if (conditions == null || !conditions.hasConditions()) {
            messages.sendRaw(sender, "conditions-none")
            return true
        }

        // Show logic mode
        messages.sendRaw(sender, if (conditions.requireAll) "conditions-logic-all" else "conditions-logic-any")

        // Show permission condition
        conditions.permission?.let { perm ->
            messages.sendRaw(sender, "conditions-permission", "permission" to perm)
        }

        // Show schedule conditions
        conditions.schedule?.takeIf { it.isNotEmpty() }?.let { ranges ->
            messages.sendRaw(sender, "conditions-schedule")
            for ((index, range) in ranges.withIndex()) {
                val placeholders = arrayOf(
                    "index" to (index + 1).toString(),
                    "start" to range.getStartZoned().toString(),
                    "end" to range.getEndZoned().toString()
                )
                if (range.isActive()) {
                    messages.sendRaw(sender, "conditions-schedule-entry-active", *placeholders)
                } else {
                    messages.sendRaw(sender, "conditions-schedule-entry", *placeholders)
                }
            }
        }

        // Show cron condition
        conditions.cron?.let { cron ->
            messages.sendRaw(sender, "conditions-cron", "cron" to cron)
        }

        // Show placeholder conditions
        val allPlaceholders = conditions.getAllPlaceholderConditions()
        if (allPlaceholders.isNotEmpty()) {
            messages.sendRaw(sender, "conditions-placeholders")
            for (condition in allPlaceholders) {
                messages.sendRaw(sender, "conditions-placeholder", "condition" to condition.toDisplayString())
            }
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> plugin.serviceManager.groupService.getAllGroups()
                .map { it.name }
                .filter { it.lowercase().startsWith(args[0].lowercase()) }
            else -> emptyList()
        }
    }
}
