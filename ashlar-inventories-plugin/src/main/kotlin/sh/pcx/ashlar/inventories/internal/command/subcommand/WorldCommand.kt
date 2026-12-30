package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender

/**
 * Manages world-to-group assignments.
 */
class WorldCommand : Subcommand {

    override val name = "world"
    override val aliases = listOf("worlds", "w")
    override val permission = "ashlar.inventories.command.world"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-world")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-world")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val groupService = plugin.serviceManager.groupService

        if (args.isEmpty()) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }

        when (args[0].lowercase()) {
            "assign", "set" -> {
                if (args.size < 3) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-world-assign"))
                    return true
                }

                val worldName = args[1]
                val groupName = args[2]

                // Verify world exists
                if (Bukkit.getWorld(worldName) == null) {
                    messages.send(sender, "world-not-found", "world" to worldName)
                    return true
                }

                val result = groupService.assignWorldToGroup(worldName, groupName)

                result.fold(
                    onSuccess = {
                        messages.send(sender, "world-assigned",
                            "world" to worldName,
                            "group" to groupName
                        )
                    },
                    onFailure = { if (!toldElsewhere(messages, sender, it)) messages.send(sender, "group-not-found", "group" to groupName) }
                )
            }

            "unassign", "remove" -> {
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-world-unassign"))
                    return true
                }

                val worldName = args[1]
                groupService.unassignWorld(worldName).fold(
                    onSuccess = { messages.send(sender, "world-unassigned", "world" to worldName, "group" to "") },
                    onFailure = { toldElsewhere(messages, sender, it) }
                )
            }

            "list" -> {
                val assignments = groupService.getWorldAssignments()
                val allWorlds = Bukkit.getWorlds().map { it.name }

                messages.sendRaw(sender, "world-list-header")
                sendMembership(messages, sender, groupService.membership.state)

                allWorlds.forEach { worldName ->
                    val explicitGroup = assignments[worldName]
                    val resolvedGroup = groupService.getGroupForWorld(worldName)

                    when {
                        explicitGroup != null -> {
                            messages.sendRaw(sender, "world-list-entry",
                                "world" to worldName,
                                "group" to explicitGroup
                            )
                        }
                        resolvedGroup.matchesPattern(worldName) -> {
                            messages.sendRaw(sender, "world-list-pattern",
                                "world" to worldName,
                                "group" to resolvedGroup.name
                            )
                        }
                        else -> {
                            messages.sendRaw(sender, "world-list-default",
                                "world" to worldName,
                                "group" to resolvedGroup.name
                            )
                        }
                    }
                }
            }

            else -> {
                messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            }
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> listOf("assign", "unassign", "list")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "assign", "unassign" -> Bukkit.getWorlds()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "assign" -> plugin.serviceManager.groupService.getAllGroups()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[2].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}
