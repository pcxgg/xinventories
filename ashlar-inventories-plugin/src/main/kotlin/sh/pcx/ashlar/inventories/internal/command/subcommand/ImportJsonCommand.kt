package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.PluginContext
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command for importing player inventory data from JSON.
 *
 * Usage:
 * - /ashinv importjson <player> <file> [group] [--overwrite]
 * - /ashinv importjson validate <file>
 * - /ashinv importjson bulk <file> [group] [--overwrite]
 */
class ImportJsonCommand : Subcommand {

    override val name = "importjson"
    override val aliases = listOf("impjson", "jsonimport")
    override val permission = "ashlar.inventories.admin.import"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-importjson")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-importjson")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val exportService = plugin.serviceManager.exportService

        if (args.isEmpty()) {
            showHelp(messages, sender)
            return true
        }

        val subcommand = args[0].lowercase()

        when (subcommand) {
            "validate" -> {
                // Validate a file without importing
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-importjson-validate"))
                    return true
                }

                val filePath = args[1]

                messages.sendRaw(sender, "import-validating", "file" to filePath)

                val result = exportService.validateImport(filePath, recipient = sender)

                if (result.valid) {
                    messages.sendRaw(sender, "import-validation-success")
                    sender.sendMessage("")
                    messages.sendRaw(sender, "importjson-version", "version" to result.version.toString())
                    messages.sendRaw(sender, "importjson-players", "count" to result.playerCount.toString())
                    messages.sendRaw(sender, "importjson-group", "group" to (result.groupName ?: messages.getRawFor(sender, "value-none")))

                    if (result.warnings.isNotEmpty()) {
                        sender.sendMessage("")
                        messages.sendRaw(sender, "importjson-warnings")
                        result.warnings.forEach { warning ->
                            messages.sendRaw(sender, "importjson-list-entry", "text" to warning)
                        }
                    }

                    sender.sendMessage("")
                    messages.sendRaw(sender, "importjson-valid")
                } else {
                    messages.sendRaw(sender, "import-validation-failed")
                    sender.sendMessage("")
                    messages.sendRaw(sender, "importjson-errors")
                    result.errors.forEach { error ->
                        messages.sendRaw(sender, "importjson-list-entry", "text" to error)
                    }
                }

                return true
            }

            "bulk" -> {
                // Import a bulk export file
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-importjson-bulk"))
                    return true
                }

                val filePath = args[1]
                var targetGroup: String? = null
                var overwrite = false

                // Parse remaining arguments
                for (i in 2 until args.size) {
                    val arg = args[i]
                    when {
                        arg == "--overwrite" || arg == "-o" -> overwrite = true
                        !arg.startsWith("-") && targetGroup == null -> targetGroup = arg
                    }
                }

                // Validate target group if provided
                if (targetGroup != null && plugin.serviceManager.groupService.getGroup(targetGroup) == null) {
                    messages.send(sender, "group-not-found", "group" to targetGroup)
                    return true
                }

                messages.sendRaw(sender, "import-in-progress", "file" to filePath)

                val result = exportService.importFromFile(
                    filePath = filePath,
                    targetGroup = targetGroup,
                    overwrite = overwrite,
                    recipient = sender
                )

                if (result.success) {
                    messages.sendRaw(sender, "import-success",
                        "imported" to result.playersImported.toString(),
                        "skipped" to result.playersSkipped.toString(),
                        "failed" to result.playersFailed.toString()
                    )
                } else {
                    messages.sendRaw(sender, "import-failed", "error" to result.message)
                }

                if (result.errors.isNotEmpty()) {
                    sender.sendMessage("")
                    messages.sendRaw(sender, "importjson-errors-count", "count" to result.errors.size.toString())
                    result.errors.take(5).forEach { error ->
                        messages.sendRaw(sender, "importjson-list-entry", "text" to error)
                    }
                    if (result.errors.size > 5) {
                        messages.sendRaw(sender, "importjson-errors-more", "count" to (result.errors.size - 5).toString())
                    }
                }

                return true
            }

            else -> {
                // Import single player: /ashinv importjson <player> <file> [group] [--overwrite]
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-importjson-player"))
                    return true
                }

                val playerName = args[0]
                val filePath = args[1]
                var targetGroup: String? = null
                var overwrite = false

                // Parse remaining arguments
                for (i in 2 until args.size) {
                    val arg = args[i]
                    when {
                        arg == "--overwrite" || arg == "-o" -> overwrite = true
                        !arg.startsWith("-") && targetGroup == null -> targetGroup = arg
                    }
                }

                // Find player (offline lookup)
                val targetPlayer = PlayerLookup.find(plugin, playerName)
                if (targetPlayer == null) {
                    messages.send(sender, "player-not-found", "player" to playerName)
                    return true
                }

                // Validate target group if provided
                if (targetGroup != null && plugin.serviceManager.groupService.getGroup(targetGroup) == null) {
                    messages.send(sender, "group-not-found", "group" to targetGroup)
                    return true
                }

                messages.sendRaw(sender, "import-player-in-progress",
                    "player" to playerName,
                    "file" to filePath
                )

                val result = exportService.importFromFile(
                    filePath = filePath,
                    targetPlayerUUID = targetPlayer.uniqueId,
                    targetGroup = targetGroup,
                    overwrite = overwrite,
                    recipient = sender
                )

                if (result.success) {
                    if (result.playersImported > 0) {
                        messages.sendRaw(sender, "import-player-success",
                            "player" to playerName,
                            "group" to (targetGroup ?: "original")
                        )
                    } else if (result.playersSkipped > 0) {
                        messages.sendRaw(sender, "import-player-skipped",
                            "player" to playerName
                        )
                    }
                } else {
                    messages.sendRaw(sender, "import-failed", "error" to result.message)

                    if (result.errors.isNotEmpty()) {
                        result.errors.forEach { error ->
                            messages.sendRaw(sender, "importjson-list-entry", "text" to error)
                        }
                    }
                }

                return true
            }
        }
    }

    private fun showHelp(messages: MessageService, sender: CommandSender) {
        messages.sendRaw(sender, "importjson-help")
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        val exportService = plugin.serviceManager.exportService

        return when (args.size) {
            1 -> {
                val options = mutableListOf("validate", "bulk")
                options.addAll(Bukkit.getOnlinePlayers().map { it.name })
                options.filter { it.lowercase().startsWith(args[0].lowercase()) }
            }
            2 -> {
                // File names from exports directory
                exportService.listExportFiles()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
            }
            3 -> {
                if (args[0].lowercase() == "validate") {
                    emptyList()
                } else {
                    // Group names + --overwrite
                    val options = mutableListOf("--overwrite")
                    options.addAll(plugin.serviceManager.groupService.getAllGroups().map { it.name })
                    options.filter { it.lowercase().startsWith(args[2].lowercase()) }
                }
            }
            4 -> {
                listOf("--overwrite").filter { it.lowercase().startsWith(args[3].lowercase()) }
            }
            else -> emptyList()
        }
    }
}
