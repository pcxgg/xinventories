package sh.pcx.xinventories.internal.gui.menu

import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.gui.AbstractGUI
import sh.pcx.xinventories.internal.gui.GUIComponents
import sh.pcx.xinventories.internal.gui.GUIItem
import sh.pcx.xinventories.internal.gui.GUIItemBuilder
import sh.pcx.xinventories.internal.model.Group
import java.util.UUID
import sh.pcx.xinventories.internal.platform.lore
import sh.pcx.xinventories.internal.platform.sendMessage

/**
 * GUI for browsing and managing groups with player counts and quick actions.
 *
 * Features:
 * - List all groups with player counts
 * - Show group icon (configurable or auto-generated)
 * - Click to view group details
 * - Quick actions menu (clear all inventories, apply template to group)
 * - Show worlds in each group
 * - Link to existing GroupDetailGUI
 */
class GroupBrowserGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-browser-title"),
    54
) {

    private val itemsPerPage = 36
    private var groups: List<Group> = emptyList()
    private var playerCountsPerGroup: Map<String, Int> = emptyMap()

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        groups = plugin.serviceManager.groupService.getAllGroups().sortedBy { it.name }
        playerCountsPerGroup = offThread { calculatePlayerCounts() }
        setupItems()
    }

    /**
     * Calculates the number of players with data in each group.
     */
    private suspend fun calculatePlayerCounts(): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()

        val storageService = plugin.serviceManager.storageService
        val allUuids = storageService.getAllPlayerUUIDs()

        for (group in groups) {
            var count = 0
            for (uuid in allUuids) {
                val playerGroups = storageService.getPlayerGroups(uuid)
                if (group.name in playerGroups) {
                    count++
                }
            }
            counts[group.name] = count
        }

        return counts
    }

    private fun setupItems() {
        // Fill bottom two rows with filler
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (groups.isEmpty()) 0 else (groups.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-browser-back"))
            .lore(messages.lines("gui-browser-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Bulk operations button
        setItem(46, GUIItemBuilder()
            .material(Material.COMMAND_BLOCK)
            .name(messages.get("gui-browser-bulk-operations"))
            .lore(messages.lines("gui-browser-bulk-operations-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationsGUI(plugin).open(player)
            }
            .build()
        )

        // Search button
        setItem(47, GUIItemBuilder()
            .material(Material.COMPASS)
            .name(messages.get("gui-browser-search-inventories"))
            .lore(messages.lines("gui-browser-search-inventories-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                InventorySearchGUI(plugin).open(player)
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-browser-previous-page"))
                .lore(messages.lines("gui-browser-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupBrowserGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-browser-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-browser-groups-page-lore", "count" to groups.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-browser-next-page"))
                .lore(messages.lines("gui-browser-previous-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupBrowserGUI(plugin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-browser-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate groups
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, groups.size)

        for (i in startIndex until endIndex) {
            val group = groups[i]
            val slot = i - startIndex

            setItem(slot, createGroupItem(group))
        }
    }

    private fun createGroupItem(group: Group): GUIItem {
        val playerCount = playerCountsPerGroup[group.name] ?: 0
        val onlinePlayers = countOnlinePlayersInGroup(group.name)
        val material = getGroupMaterial(group)
        val color = if (group.isDefault) NamedTextColor.LIGHT_PURPLE else NamedTextColor.AQUA

        return GUIItemBuilder()
            .material(material)
            .name(group.name, color)
            .lore(messages.lines("gui-browser-group-lore", "players" to playerCount.toString(), "online" to onlinePlayers.toString(), "worlds" to group.worlds.size.toString(), "patterns" to group.patterns.size.toString(), "priority" to group.priority.toString()))
            .apply {
                if (group.worlds.isNotEmpty()) {
                    lore(messages.lines("gui-browser-worlds-header"))
                    group.worlds.take(5).forEach { world ->
                        lore(messages.lines("gui-browser-world-entry", "world" to world))
                    }
                    if (group.worlds.size > 5) {
                        lore(messages.lines("gui-browser-worlds-more", "count" to (group.worlds.size - 5).toString()))
                    }
                }
            }
            .lore(messages.lines(if (group.isDefault) "gui-browser-default-group" else "gui-browser-not-default"))
            .lore(messages.lines("gui-browser-group-actions"))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (event.isRightClick) {
                    GroupQuickActionsGUI(plugin, group).open(player)
                } else {
                    GroupDetailGUI(plugin, group.name).open(player)
                }
            }
            .build()
    }

    private fun getGroupMaterial(group: Group): Material {
        return when {
            group.isDefault -> Material.ENDER_CHEST
            group.name.contains("creative", ignoreCase = true) -> Material.COMMAND_BLOCK
            group.name.contains("survival", ignoreCase = true) -> Material.GRASS_BLOCK
            group.name.contains("adventure", ignoreCase = true) -> Material.MAP
            group.name.contains("skyblock", ignoreCase = true) -> Material.OAK_SAPLING
            group.name.contains("minigame", ignoreCase = true) -> Material.GOLDEN_APPLE
            group.name.contains("pvp", ignoreCase = true) -> Material.IRON_SWORD
            group.name.contains("build", ignoreCase = true) -> Material.BRICKS
            else -> Material.CHEST
        }
    }

    private fun countOnlinePlayersInGroup(groupName: String): Int {
        // The group each player's inventory is tracked in: resolving it again would read every
        // player's world and permissions from this thread, which on Folia is not theirs.
        val inventoryService = plugin.serviceManager.inventoryService
        return Bukkit.getOnlinePlayers().count { player -> inventoryService.getCurrentGroup(player) == groupName }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for quick actions on a group.
 */
class GroupQuickActionsGUI(
    plugin: PluginContext,
    private val group: Group
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-browser-group-title", "group" to group.name),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Group info
        setItem(1, 1, GUIItemBuilder()
            .material(if (group.isDefault) Material.ENDER_CHEST else Material.CHEST)
            .name(group.name, NamedTextColor.GOLD)
            .lore(messages.lines("gui-browser-actions-header-lore", "worlds" to group.worlds.size.toString(), "priority" to group.priority.toString()))
            .build()
        )

        // View details button
        setItem(1, 3, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-browser-view-details"))
            .lore(messages.lines("gui-browser-view-details-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupDetailGUI(plugin, group.name).open(player)
            }
            .build()
        )

        // Clear all inventories button
        setItem(1, 5, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-browser-clear-all-inventories"))
            .lore(messages.lines("gui-browser-clear-all-inventories-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupClearConfirmGUI(plugin, group).open(player)
            }
            .build()
        )

        // Apply template button
        setItem(1, 7, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-browser-apply-template"))
            .lore(messages.lines("gui-browser-apply-template-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupTemplateSelectGUI(plugin, group).open(player)
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-browser-back"))
            .lore(messages.lines("gui-browser-back-to-browser-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupBrowserGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-browser-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for confirming group inventory clear.
 */
class GroupClearConfirmGUI(
    plugin: PluginContext,
    private val group: Group
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-browser-clear-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler(Material.RED_STAINED_GLASS_PANE))

        // Warning info
        setItem(1, 4, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-browser-clear-confirm"))
            .lore(messages.lines("gui-browser-clear-confirm-lore", "group" to group.name))
            .build()
        )

        // Confirm button
        setItem(1, 2, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-browser-confirm-clear"))
            .lore(messages.lines("gui-browser-confirm-clear-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                messages.sendRaw(player, "gui-browser-clear-starting")
                player.closeInventory()

                // Execute bulk clear in the background; report on the player's thread
                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    val result = plugin.serviceManager.bulkOperationService.clearGroup(player, group.name)
                    messages.sendRaw(player, if (result.failCount > 0) "gui-browser-cleared-with-failures" else "gui-browser-cleared",
                        "success" to result.successCount.toString(), "total" to result.totalPlayers.toString(), "group" to group.name)
                }
            }
            .build()
        )

        // Cancel button
        setItem(1, 6, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-browser-cancel"))
            .lore(messages.lines("gui-browser-cancel-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupQuickActionsGUI(plugin, group).open(player)
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler(Material.RED_STAINED_GLASS_PANE)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for selecting a template to apply to a group.
 */
class GroupTemplateSelectGUI(
    plugin: PluginContext,
    private val group: Group,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-select-template-title", "group" to group.name),
    54
) {

    private val itemsPerPage = 45
    private val templates = plugin.serviceManager.templateService.getAllTemplates()
        .sortedBy { it.name.lowercase() }

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (templates.isEmpty()) 0 else (templates.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-browser-back"))
            .lore(messages.lines("gui-browser-back-to-actions-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupQuickActionsGUI(plugin, group).open(player)
            }
            .build()
        )

        // Info
        if (templates.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-browser-no-templates"))
                .lore(messages.lines("gui-browser-no-templates-lore"))
                .build()
            )
        }

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-browser-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupTemplateSelectGUI(plugin, group, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-browser-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-browser-templates-page-lore", "count" to templates.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-browser-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupTemplateSelectGUI(plugin, group, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-browser-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate templates
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, templates.size)

        for (i in startIndex until endIndex) {
            val template = templates[i]
            val slot = i - startIndex

            setItem(slot, GUIItemBuilder()
                .material(Material.CHEST)
                .name(template.getEffectiveDisplayName(), NamedTextColor.GOLD)
                .lore(messages.lines("gui-browser-template-id", "template" to template.name))
                .apply {
                    template.description?.let { lore(it) }
                }
                .lore(messages.lines("gui-browser-template-click"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupTemplateConfirmGUI(plugin, group, template).open(player)
                }
                .build()
            )
        }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for confirming template application to a group.
 */
class GroupTemplateConfirmGUI(
    plugin: PluginContext,
    private val group: Group,
    private val template: sh.pcx.xinventories.internal.model.InventoryTemplate
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-browser-apply-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Info
        setItem(1, 4, GUIItemBuilder()
            .material(Material.NETHER_STAR)
            .name(messages.get("gui-browser-apply-confirm"))
            .lore(messages.lines("gui-browser-apply-confirm-lore", "template" to template.name, "group" to group.name))
            .build()
        )

        // Confirm button
        setItem(1, 2, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-browser-confirm"))
            .lore(messages.lines("gui-browser-confirm-apply-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                messages.sendRaw(player, "gui-browser-apply-starting")
                player.closeInventory()

                // Execute bulk apply in the background; report on the player's thread
                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    val result = plugin.serviceManager.bulkOperationService.applyTemplateToGroup(
                        player, group.name, template.name
                    )
                    messages.sendRaw(player, if (result.failCount > 0) "gui-browser-applied-with-failures" else "gui-browser-applied",
                        "template" to template.name, "success" to result.successCount.toString(),
                        "total" to result.totalPlayers.toString(), "group" to group.name)
                }
            }
            .build()
        )

        // Cancel button
        setItem(1, 6, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-browser-cancel"))
            .lore(messages.lines("gui-browser-cancel-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupTemplateSelectGUI(plugin, group).open(player)
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
