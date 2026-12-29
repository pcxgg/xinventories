package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.util.modernMaterials
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.command.CommandSender
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.GameMode
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.menu.BulkOperationsGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.DeathRecoveryGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.GroupBrowserGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.InventoryComparisonGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.InventoryEditorGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.InventorySearchGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.MainMenuGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.PlayerLookupGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SearchResultsGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SearchScopeSelectGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SearchType
import sh.pcx.ashlar.inventories.internal.gui.menu.TemplateManagerGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.VersionBrowserGUI
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Opens the admin GUI.
 *
 * Usage:
 * - /ashinv gui - Opens main admin menu
 * - /ashinv gui compare <player1> <player2> - Opens inventory comparison GUI
 * - /ashinv gui templates - Opens template manager GUI
 * - /ashinv gui groups - Opens group browser GUI
 * - /ashinv gui bulk - Opens bulk operations GUI
 * - /ashinv gui search - Opens inventory search GUI
 * - /ashinv gui search name <text> - Search by item name
 * - /ashinv gui lookup [search] - Opens player lookup GUI
 * - /ashinv gui editor <player> [group] - Opens inventory editor GUI
 * - /ashinv gui versions <player> [group] - Opens version browser GUI
 * - /ashinv gui deaths <player> - Opens death recovery GUI
 */
class GUICommand : Subcommand {

    override val name = "gui"
    override val aliases = listOf("menu", "admin")
    override val permission = "ashlar.inventories.command.gui"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-gui")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-gui")

    private val subcommands = listOf("compare", "templates", "groups", "bulk", "search", "lookup", "editor", "versions", "deaths")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        if (sender !is Player) {
            messages.sendRaw(sender, "guicmd-players-only")
            return true
        }

        if (args.isEmpty()) {
            MainMenuGUI(plugin).open(sender)
            return true
        }

        when (args[0].lowercase()) {
            "compare" -> handleCompare(plugin, sender, args.drop(1).toTypedArray())
            "templates" -> handleTemplates(plugin, sender)
            "groups" -> handleGroups(plugin, sender)
            "bulk" -> handleBulk(plugin, sender)
            "search" -> handleSearch(plugin, sender, args.drop(1).toTypedArray())
            "lookup" -> handleLookup(plugin, sender, args.drop(1).toTypedArray())
            "editor" -> handleEditor(plugin, sender, args.drop(1).toTypedArray())
            "versions" -> handleVersions(plugin, sender, args.drop(1).toTypedArray())
            "deaths" -> handleDeaths(plugin, sender, args.drop(1).toTypedArray())
            else -> {
                messages.sendRaw(sender, "guicmd-unknown-subcommand", "sub" to args[0])
                messages.sendRaw(sender, "guicmd-usage", "usage" to usage(messages, sender))
                messages.sendRaw(sender, "guicmd-available", "list" to subcommands.joinToString(", "))
            }
        }

        return true
    }

    private fun handleTemplates(plugin: PluginContext, sender: Player) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.templates")) {
            messages.sendRaw(sender, "guicmd-no-permission-templates")
            return
        }
        TemplateManagerGUI(plugin).open(sender)
    }

    private fun handleGroups(plugin: PluginContext, sender: Player) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.groups")) {
            messages.sendRaw(sender, "guicmd-no-permission-groups")
            return
        }
        GroupBrowserGUI(plugin).open(sender)
    }

    private fun handleBulk(plugin: PluginContext, sender: Player) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.bulk")) {
            messages.sendRaw(sender, "guicmd-no-permission-bulk")
            return
        }
        BulkOperationsGUI(plugin).open(sender)
    }

    private fun handleSearch(plugin: PluginContext, sender: Player, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.search")) {
            messages.sendRaw(sender, "guicmd-no-permission-search")
            return
        }

        if (args.isEmpty()) {
            InventorySearchGUI(plugin).open(sender)
            return
        }

        when (args[0].lowercase()) {
            "name" -> {
                if (args.size < 2) {
                    messages.sendRaw(sender, "guicmd-search-name-usage")
                    return
                }
                val query = args.drop(1).joinToString(" ")
                SearchScopeSelectGUI(plugin, SearchType.NAME, nameQuery = query).open(sender)
            }
            "material" -> {
                if (args.size < 2) {
                    messages.sendRaw(sender, "guicmd-search-material-usage")
                    return
                }
                val materialName = args[1].uppercase()
                val material = Material.matchMaterial(materialName)
                if (material == null) {
                    messages.sendRaw(sender, "guicmd-unknown-material", "material" to materialName)
                    return
                }
                SearchScopeSelectGUI(plugin, SearchType.MATERIAL, material = material).open(sender)
            }
            "enchantment" -> {
                if (args.size < 2) {
                    messages.sendRaw(sender, "guicmd-search-enchantment-usage")
                    return
                }
                val enchantName = args[1].lowercase()
                val enchantment = Enchantment.values().find {
                    it.key.key.equals(enchantName, ignoreCase = true)
                }
                if (enchantment == null) {
                    messages.sendRaw(sender, "guicmd-unknown-enchantment", "enchantment" to enchantName)
                    return
                }
                SearchScopeSelectGUI(plugin, SearchType.ENCHANTMENT, enchantment = enchantment).open(sender)
            }
            else -> {
                messages.sendRaw(sender, "guicmd-unknown-search-type", "type" to args[0])
                messages.sendRaw(sender, "guicmd-search-types")
            }
        }
    }

    private fun handleLookup(plugin: PluginContext, sender: Player, args: Array<String>) {
        val searchQuery = if (args.isNotEmpty()) args.joinToString(" ") else ""
        val gui = PlayerLookupGUI(plugin, searchQuery)
        gui.setupForAdmin(sender.uniqueId)
        gui.open(sender)
    }

    private suspend fun handleEditor(plugin: PluginContext, sender: Player, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.edit")) {
            messages.sendRaw(sender, "guicmd-no-permission-editor")
            return
        }

        if (args.isEmpty()) {
            messages.sendRaw(sender, "guicmd-editor-usage")
            return
        }

        val playerName = args[0]
        val player = PlayerLookup.find(plugin, playerName)

        if (player == null) {
            messages.sendRaw(sender, "guicmd-player-not-found", "player" to playerName)
            return
        }

        val groupName = if (args.size >= 2) {
            args[1]
        } else {
            plugin.serviceManager.groupService.getGroupForPlayer(sender).name
        }

        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "guicmd-group-not-found", "group" to groupName)
            return
        }

        InventoryEditorGUI(
            plugin,
            player.uniqueId,
            player.name ?: playerName,
            groupName,
            GameMode.SURVIVAL
        ).open(sender)
    }

    private suspend fun handleVersions(plugin: PluginContext, sender: Player, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.versions")) {
            messages.sendRaw(sender, "guicmd-no-permission-versions")
            return
        }

        if (args.isEmpty()) {
            messages.sendRaw(sender, "guicmd-versions-usage")
            return
        }

        val playerName = args[0]
        val player = PlayerLookup.find(plugin, playerName)

        if (player == null) {
            messages.sendRaw(sender, "guicmd-player-not-found", "player" to playerName)
            return
        }

        val groupFilter = if (args.size >= 2) args[1] else null

        VersionBrowserGUI(
            plugin,
            player.uniqueId,
            player.name ?: playerName,
            groupFilter
        ).open(sender)
    }

    private suspend fun handleDeaths(plugin: PluginContext, sender: Player, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.deaths")) {
            messages.sendRaw(sender, "guicmd-no-permission-deaths")
            return
        }

        if (args.isEmpty()) {
            messages.sendRaw(sender, "guicmd-deaths-usage")
            return
        }

        val playerName = args[0]
        val player = PlayerLookup.find(plugin, playerName)

        if (player == null) {
            messages.sendRaw(sender, "guicmd-player-not-found", "player" to playerName)
            return
        }

        DeathRecoveryGUI(
            plugin,
            player.uniqueId,
            player.name ?: playerName
        ).open(sender)
    }

    private suspend fun handleCompare(plugin: PluginContext, sender: Player, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        if (!sender.hasPermission("ashlar.inventories.admin.compare")) {
            messages.sendRaw(sender, "guicmd-no-permission-compare")
            return
        }

        if (args.size < 2) {
            messages.sendRaw(sender, "guicmd-compare-usage")
            return
        }

        val player1Name = args[0]
        val player2Name = args[1]

        // Resolve players
        val player1 = PlayerLookup.find(plugin, player1Name)
        val player2 = PlayerLookup.find(plugin, player2Name)

        if (player1 == null) {
            messages.sendRaw(sender, "guicmd-player-not-found", "player" to player1Name)
            return
        }

        if (player2 == null) {
            messages.sendRaw(sender, "guicmd-player-not-found", "player" to player2Name)
            return
        }

        // Get group - use sender's current group or specified group
        val groupName = if (args.size >= 3) {
            args[2]
        } else {
            plugin.serviceManager.groupService.getGroupForPlayer(sender).name
        }

        // Verify group exists
        if (plugin.serviceManager.groupService.getGroup(groupName) == null) {
            messages.sendRaw(sender, "guicmd-group-not-found", "group" to groupName)
            return
        }

        // Open comparison GUI
        InventoryComparisonGUI(
            plugin,
            player1.uniqueId,
            player1.name ?: player1Name,
            player2.uniqueId,
            player2.name ?: player2Name,
            groupName
        ).open(sender)
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> subcommands.filter { it.startsWith(args[0], ignoreCase = true) }
            2 -> when (args[0].lowercase()) {
                "compare", "editor", "versions", "deaths" -> Bukkit.getOnlinePlayers().map { it.name }
                    .filter { it.startsWith(args[1], ignoreCase = true) }
                "search" -> listOf("name", "material", "enchantment")
                    .filter { it.startsWith(args[1], ignoreCase = true) }
                else -> emptyList()
            }
            3 -> when (args[0].lowercase()) {
                "compare" -> Bukkit.getOnlinePlayers().map { it.name }
                    .filter { it.startsWith(args[2], ignoreCase = true) }
                "editor", "versions" -> plugin.serviceManager.groupService.getAllGroups()
                    .map { it.name }
                    .filter { it.startsWith(args[2], ignoreCase = true) }
                "search" -> when (args[1].lowercase()) {
                    "material" -> modernMaterials
                        .filter { it.isItem && !it.isAir }
                        .map { it.name.lowercase() }
                        .filter { it.startsWith(args[2], ignoreCase = true) }
                        .take(20)
                    "enchantment" -> Enchantment.values()
                        .map { it.key.key }
                        .filter { it.startsWith(args[2], ignoreCase = true) }
                    else -> emptyList()
                }
                else -> emptyList()
            }
            4 -> if (args[0].equals("compare", ignoreCase = true)) {
                plugin.serviceManager.groupService.getAllGroups()
                    .map { it.name }
                    .filter { it.startsWith(args[3], ignoreCase = true) }
            } else emptyList()
            else -> emptyList()
        }
    }
}
