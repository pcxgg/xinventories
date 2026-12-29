package sh.pcx.ashlar.inventories.internal.command

import sh.pcx.ashlar.inventories.PluginContext
import kotlinx.coroutines.launch
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Main command executor for /xinventories (/xinv).
 */
class XInventoriesCommand(
    private val plugin: PluginContext,
    private val commandManager: CommandManager
) : CommandExecutor, TabCompleter {

    companion object {
        private const val COMMANDS_PER_PAGE = 8
    }

    override fun onCommand(
        sender: CommandSender,
        command: Command,
        label: String,
        args: Array<String>
    ): Boolean {
        val messages = plugin.serviceManager.messageService

        if (args.isEmpty()) {
            showHelp(sender, 1)
            return true
        }

        val subcommandName = args[0]

        // Handle "help" specially for pagination
        if (subcommandName.equals("help", ignoreCase = true)) {
            val page = args.getOrNull(1)?.toIntOrNull() ?: 1
            showHelp(sender, page)
            return true
        }

        // Check if first arg is a page number (for /xinv 2 style navigation)
        val pageNumber = subcommandName.toIntOrNull()
        if (pageNumber != null) {
            showHelp(sender, pageNumber)
            return true
        }

        val found = commandManager.getSubcommand(subcommandName)
        val subcommand = found?.takeIf { it.isEnabled(plugin) }

        if (subcommand == null) {
            // A PCX service command whose switch is off names the switch to an admin who may run it.
            val off = found?.offSwitch(plugin)
            when {
                off == null -> messages.send(sender, "unknown-command", "command" to subcommandName)
                sender.hasPermission(found.permission) -> messages.send(sender, "service-off", "setting" to off)
                else -> messages.send(sender, "no-permission")
            }
            return true
        }

        // Check permission
        if (!sender.hasPermission(subcommand.permission)) {
            messages.send(sender, "no-permission")
            return true
        }

        // Player-only subcommands cast the sender to Player, so reject console/command blocks here
        if (subcommand.playerOnly && sender !is Player) {
            messages.send(sender, "player-only")
            return true
        }

        // Execute subcommand asynchronously
        val subArgs = args.drop(1).toTypedArray()

        plugin.scope.launch(plugin.dispatcherForSender(sender)) {
            try {
                subcommand.execute(plugin, sender, subArgs)
            } catch (e: StorageUnavailableException) {
                // Protected mode: say so, rather than "no data" or a generic error.
                messages.send(sender, "storage-unavailable-command", "reason" to plugin.serviceManager.storageService.unavailableReason())
            } catch (e: Exception) {
                plugin.plugin.logger.severe("Error executing command ${subcommand.name}: ${e.message}")
                e.printStackTrace()
                messages.send(sender, "command-error")
            }
        }

        return true
    }

    override fun onTabComplete(
        sender: CommandSender,
        command: Command,
        alias: String,
        args: Array<String>
    ): List<String> {
        if (args.isEmpty()) {
            return emptyList()
        }

        if (args.size == 1) {
            // Complete subcommand names + help
            val completions = mutableListOf("help")
            completions.addAll(
                commandManager.getAllSubcommands()
                    .filter { it.isEnabled(plugin) && sender.hasPermission(it.permission) }
                    .map { it.name }
            )
            return completions
                .filter { it.lowercase().startsWith(args[0].lowercase()) }
                .sorted()
        }

        // Handle help page completion
        if (args[0].equals("help", ignoreCase = true) && args.size == 2) {
            val subcommands = commandManager.getAllSubcommands()
                .filter { it.isEnabled(plugin) && sender.hasPermission(it.permission) }
            val maxPage = (subcommands.size + COMMANDS_PER_PAGE - 1) / COMMANDS_PER_PAGE
            return (1..maxPage).map { it.toString() }
                .filter { it.startsWith(args[1]) }
        }

        // Delegate to subcommand
        val subcommand = commandManager.getSubcommand(args[0])
        if (subcommand == null || !subcommand.isEnabled(plugin) || !sender.hasPermission(subcommand.permission)) {
            return emptyList()
        }

        return subcommand.tabComplete(plugin, sender, args.drop(1).toTypedArray())
    }

    private fun showHelp(sender: CommandSender, page: Int) {
        val primaryColor = TextColor.color(0x5e4fa2)  // Purple
        val accentColor = TextColor.color(0x5dade2)   // Cyan/blue

        fun send(component: Component) = sender.sendMessage(component)
        val messages = plugin.serviceManager.messageService

        // Get available subcommands grouped by category
        val subcommands = commandManager.getAllSubcommands()
            .filter { it.isEnabled(plugin) && sender.hasPermission(it.permission) }

        // Define categories with their commands
        val categories = listOf(
            messages.getFor(sender, "help-category-core") to listOf("gui", "reload", "save", "load"),
            messages.getFor(sender, "help-category-management") to listOf("group", "world", "pattern", "template", "restrict"),
            messages.getFor(sender, "help-category-data") to listOf("history", "restore", "snapshot", "deaths", "vault"),
            messages.getFor(sender, "help-category-groups") to listOf("conditions", "whoami", "lock", "unlock", "tempgroup", "expiration"),
            messages.getFor(sender, "help-category-utilities") to listOf("cache", "backup", "convert", "debug", "sync", "reset"),
            messages.getFor(sender, "help-category-import-export") to listOf("import", "export", "importjson", "merge", "balance"),
            messages.getFor(sender, "help-category-admin") to listOf("bulk", "audit", "stats"),
            messages.getFor(sender, "help-category-service") to listOf("changelog", "language", "report")
        )

        // Build flat list of (category, command) pairs for pagination
        val allEntries = mutableListOf<Pair<Component?, sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand>>()
        val categorizedCommands = mutableSetOf<String>()

        for ((category, commandNames) in categories) {
            val categoryCommands = subcommands.filter { it.name in commandNames }.sortedBy { it.name }
            if (categoryCommands.isNotEmpty()) {
                // Add category header marker (null command)
                allEntries.add(category to categoryCommands.first()) // First entry includes category
                categoryCommands.forEachIndexed { index, cmd ->
                    if (index == 0) {
                        // Already added with category
                    } else {
                        allEntries.add(null to cmd)
                    }
                    categorizedCommands.add(cmd.name)
                }
            }
        }

        // Add uncategorized commands
        val uncategorized = subcommands.filter { it.name !in categorizedCommands }.sortedBy { it.name }
        if (uncategorized.isNotEmpty()) {
            allEntries.add(messages.getFor(sender, "help-category-other") to uncategorized.first())
            uncategorized.forEachIndexed { index, cmd ->
                if (index > 0) {
                    allEntries.add(null to cmd)
                }
                categorizedCommands.add(cmd.name)
            }
        }

        // Calculate pagination
        val totalCommands = subcommands.size
        val maxPage = (totalCommands + COMMANDS_PER_PAGE - 1) / COMMANDS_PER_PAGE
        val currentPage = page.coerceIn(1, maxPage.coerceAtLeast(1))

        // Build paginated command list maintaining category groupings
        val paginatedCommands = mutableListOf<Pair<Component?, sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand>>()
        var commandCount = 0
        var startIndex = (currentPage - 1) * COMMANDS_PER_PAGE
        var currentCategory: Component? = null

        for (entry in allEntries) {
            val (category, cmd) = entry
            if (category != null) {
                currentCategory = category
            }

            if (commandCount >= startIndex && paginatedCommands.size < COMMANDS_PER_PAGE) {
                // If this is the first command on the page and we're mid-category, add the category header
                if (paginatedCommands.isEmpty() && category == null && currentCategory != null) {
                    paginatedCommands.add(currentCategory to cmd)
                } else {
                    paginatedCommands.add(entry)
                }
            }
            commandCount++
        }

        // Header
        send(Component.empty())
        send(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))
        send(messages.getFor(sender, "help-header"))
        send(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        // Display commands for current page
        var lastCategory: Component? = null
        for ((category, cmd) in paginatedCommands) {
            if (category != null && category != lastCategory) {
                send(Component.empty())
                send(Component.text("  ", accentColor).decorate(TextDecoration.BOLD).append(category))
                lastCategory = category
            }
            send(buildCommandEntry(sender, cmd, primaryColor, accentColor))
        }

        // Navigation footer
        send(Component.empty())
        send(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.DARK_GRAY))

        // Build navigation row
        val navBuilder = Component.text().append(Component.text("  "))

        // Previous button
        if (currentPage > 1) {
            navBuilder.append(
                Component.text("[")
                    .color(NamedTextColor.DARK_GRAY)
            ).append(
                messages.getFor(sender, "help-previous")
                    .colorIfAbsent(accentColor)
                    .decorate(TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/xinv help ${currentPage - 1}"))
                    .hoverEvent(HoverEvent.showText(
                        messages.getFor(sender, "help-go-to-page", "page" to "${currentPage - 1}").colorIfAbsent(NamedTextColor.GRAY)
                    ))
            ).append(
                Component.text("]")
                    .color(NamedTextColor.DARK_GRAY)
            ).append(Component.text("  "))
        } else {
            navBuilder.append(
                Component.text("[", NamedTextColor.DARK_GRAY)
                    .append(messages.getFor(sender, "help-previous"))
                    .append(Component.text("]  "))
            )
        }

        // Page indicator
        navBuilder.append(
            messages.getFor(sender, "help-page", "page" to "$currentPage", "pages" to "$maxPage").colorIfAbsent(NamedTextColor.GRAY)
        ).append(Component.text("  "))

        // Next button
        if (currentPage < maxPage) {
            navBuilder.append(
                Component.text("[")
                    .color(NamedTextColor.DARK_GRAY)
            ).append(
                messages.getFor(sender, "help-next")
                    .colorIfAbsent(accentColor)
                    .decorate(TextDecoration.BOLD)
                    .clickEvent(ClickEvent.runCommand("/xinv help ${currentPage + 1}"))
                    .hoverEvent(HoverEvent.showText(
                        messages.getFor(sender, "help-go-to-page", "page" to "${currentPage + 1}").colorIfAbsent(NamedTextColor.GRAY)
                    ))
            ).append(
                Component.text("]")
                    .color(NamedTextColor.DARK_GRAY)
            )
        } else {
            navBuilder.append(
                Component.text("[", NamedTextColor.DARK_GRAY)
                    .append(messages.getFor(sender, "help-next"))
                    .append(Component.text("]"))
            )
        }

        send(navBuilder.build())

        // Tip
        send(messages.getFor(sender, "help-tip").colorIfAbsent(NamedTextColor.GRAY))
        send(Component.empty())
    }

    private fun buildCommandEntry(
        sender: CommandSender,
        subcommand: sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand,
        primaryColor: TextColor,
        accentColor: TextColor
    ): Component {
        val messages = plugin.serviceManager.messageService
        // Extract the base command for clicking (e.g., "/xinv gui" from "/xinv gui")
        val baseCommand = "/xinv ${subcommand.name}"

        // Build hover text
        val hoverText = Component.text()
            .append(Component.text(subcommand.usage(messages, sender), accentColor).decorate(TextDecoration.BOLD))
            .append(Component.newline())
            .append(Component.newline())
            .append(Component.text(subcommand.description(messages, sender), NamedTextColor.GRAY))
            .append(Component.newline())
            .append(Component.newline())
            .append(messages.getFor(sender, "help-permission", "permission" to subcommand.permission))
            .append(Component.newline())
            .append(Component.newline())
            .append(messages.getFor(sender, "help-click-to-run"))
            .build()

        return Component.text()
            .append(Component.text("    "))
            .append(
                Component.text("▸ ", primaryColor)
            )
            .append(
                Component.text(subcommand.name, accentColor)
                    .clickEvent(ClickEvent.suggestCommand(baseCommand + " "))
                    .hoverEvent(HoverEvent.showText(hoverText))
            )
            .append(
                Component.text(" - ", NamedTextColor.DARK_GRAY)
            )
            .append(
                Component.text(subcommand.description(messages, sender), NamedTextColor.GRAY)
                    .clickEvent(ClickEvent.suggestCommand(baseCommand + " "))
                    .hoverEvent(HoverEvent.showText(hoverText))
            )
            .build()
    }
}
