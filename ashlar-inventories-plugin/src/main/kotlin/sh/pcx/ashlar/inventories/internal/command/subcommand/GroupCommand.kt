package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.service.WorldMembership
import sh.pcx.ashlar.inventories.internal.util.Localized

/**
 * Manages inventory groups.
 */
class GroupCommand : Subcommand {

    override val name = "group"
    override val aliases = listOf("groups", "g")
    override val permission = "ashlar.inventories.command.group"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-group")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-group")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val groupService = plugin.serviceManager.groupService

        if (args.isEmpty()) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }

        when (args[0].lowercase()) {
            "create" -> {
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-group-create"))
                    return true
                }

                val name = args[1]
                val result = groupService.createGroup(name)

                result.fold(
                    onSuccess = { messages.send(sender, "group-created", "group" to name) },
                    onFailure = { messages.send(sender, "group-already-exists", "group" to name) }
                )
            }

            "delete", "remove" -> {
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-group-delete"))
                    return true
                }

                val name = args[1]
                val result = groupService.deleteGroup(name)

                result.fold(
                    onSuccess = { messages.send(sender, "group-deleted", "group" to name) },
                    onFailure = { e ->
                        if (toldElsewhere(messages, sender, e)) {
                            // said
                        } else if ((e as? sh.pcx.ashlar.inventories.internal.util.Localized)?.key == "failure-group-default") {
                            messages.send(sender, "group-cannot-delete-default")
                        } else {
                            messages.send(sender, "group-not-found", "group" to name)
                        }
                    }
                )
            }

            "list" -> {
                val groups = groupService.getAllGroupsApi()

                messages.sendRaw(sender, "group-list-header")
                sendMembership(messages, sender, groupService.membership.state)

                if (groups.isEmpty()) {
                    messages.sendRaw(sender, "group-list-empty")
                } else {
                    groups.forEach { group ->
                        messages.sendRaw(sender, "group-list-entry",
                            "group" to group.name,
                            "count" to group.worlds.size.toString()
                        )
                    }
                }
            }

            "info" -> {
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-group-info"))
                    return true
                }

                val name = args[1]
                val group = groupService.getGroupApi(name)

                if (group == null) {
                    messages.send(sender, "group-not-found", "group" to name)
                    return true
                }

                messages.sendRaw(sender, "group-info-header", "group" to name)
                messages.sendRaw(sender, "group-info-worlds",
                    "worlds" to group.worlds.ifEmpty { listOf("none") }.joinToString(", ")
                )
                messages.sendRaw(sender, "group-info-patterns",
                    "patterns" to group.patterns.ifEmpty { listOf("none") }.joinToString(", ")
                )
                messages.sendRaw(sender, "group-info-priority", "priority" to group.priority.toString())
                messages.sendRaw(sender, "group-info-parent", "parent" to (group.parent ?: "none"))
            }

            // Ashlar Worlds set the world groups and is gone: an admin says what counts now.
            "confirm" -> {
                val state = groupService.membership.state
                val choice = args.getOrNull(1)?.lowercase()
                if (state != WorldMembership.State.HOLDING) {
                    sendMembership(messages, sender, state)
                    messages.send(sender, "worlds-confirm-nothing")
                } else if (choice != "file" && choice != "last") {
                    sendMembership(messages, sender, state)
                    messages.sendRaw(sender, "worlds-confirm-how")
                } else {
                    val last = choice == "last"
                    val done = withContext(plugin.globalDispatcher) { plugin.serviceManager.worldGroupsLink?.confirm(last) == true }
                    messages.send(sender, if (!done) "worlds-confirm-nothing" else if (last) "worlds-confirmed-last" else "worlds-confirmed-file")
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
            1 -> listOf("create", "delete", "list", "info", "confirm")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "confirm" -> listOf("file", "last").filter { it.startsWith(args[1].lowercase()) }
                "delete", "info" -> plugin.serviceManager.groupService.getAllGroups()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}

/** Tells [sender] when [error] is that Ashlar Worlds decides which worlds belong together; false for any other. */
internal fun toldElsewhere(messages: MessageService, sender: CommandSender, error: Throwable): Boolean {
    if ((error as? Localized)?.key != "failure-worlds-elsewhere") return false
    messages.send(sender, "worlds-elsewhere")
    return true
}

/** One line on who decides which worlds belong together, when that is not groups.yml. */
internal fun sendMembership(messages: MessageService, sender: CommandSender, state: WorldMembership.State) {
    if (state == WorldMembership.State.OWN) return
    messages.sendRaw(sender, if (state == WorldMembership.State.FOLLOWING) "worlds-state-following" else "worlds-state-holding")
}
