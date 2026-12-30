package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.isValidRegex
import org.bukkit.command.CommandSender

/**
 * Manages world patterns for groups.
 */
class PatternCommand : Subcommand {

    override val name = "pattern"
    override val aliases = listOf("patterns", "p")
    override val permission = "ashlar.inventories.command.pattern"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-pattern")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-pattern")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val groupService = plugin.serviceManager.groupService

        if (args.size < 2) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }

        val action = args[0].lowercase()
        val groupName = args[1]

        // Verify group exists
        if (groupService.getGroup(groupName) == null) {
            messages.send(sender, "group-not-found", "group" to groupName)
            return true
        }

        when (action) {
            "add" -> {
                if (args.size < 3) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-pattern-add"))
                    return true
                }

                val pattern = args[2]

                // Validate regex
                if (!pattern.isValidRegex()) {
                    messages.send(sender, "pattern-invalid", "pattern" to pattern)
                    return true
                }

                val result = groupService.addPattern(groupName, pattern)

                result.fold(
                    onSuccess = {
                        messages.send(sender, "pattern-added",
                            "pattern" to pattern,
                            "group" to groupName
                        )
                    },
                    onFailure = {
                        if (!toldElsewhere(messages, sender, it)) messages.send(sender, "pattern-already-exists",
                            "pattern" to pattern,
                            "group" to groupName
                        )
                    }
                )
            }

            "remove", "delete" -> {
                if (args.size < 3) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-pattern-remove"))
                    return true
                }

                val pattern = args[2]
                val result = groupService.removePattern(groupName, pattern)

                result.fold(
                    onSuccess = {
                        messages.send(sender, "pattern-removed",
                            "pattern" to pattern,
                            "group" to groupName
                        )
                    },
                    onFailure = {
                        if (!toldElsewhere(messages, sender, it)) messages.send(sender, "pattern-not-found",
                            "pattern" to pattern,
                            "group" to groupName
                        )
                    }
                )
            }

            "list" -> {
                val patterns = groupService.getPatterns(groupName)

                messages.sendRaw(sender, "pattern-list-header", "group" to groupName)

                if (patterns.isEmpty()) {
                    messages.sendRaw(sender, "pattern-list-empty")
                } else {
                    patterns.forEach { pattern ->
                        messages.sendRaw(sender, "pattern-list-entry", "pattern" to pattern)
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
            1 -> listOf("add", "remove", "list")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> plugin.serviceManager.groupService.getAllGroups()
                .map { it.name }
                .filter { it.lowercase().startsWith(args[1].lowercase()) }
            3 -> when (args[0].lowercase()) {
                "remove" -> plugin.serviceManager.groupService.getPatterns(args[1])
                    .filter { it.lowercase().startsWith(args[2].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}
