package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.internal.platform.lore

/**
 * GUI for listing and managing groups.
 */
class GroupListGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-groups-title"),
    54
) {

    private val itemsPerPage = 45
    private val groups: List<Group>

    init {
        groups = plugin.serviceManager.groupService.getAllGroups().sortedBy { it.name }
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (groups.isEmpty()) 0 else (groups.size - 1) / itemsPerPage

        // Navigation - Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-groups-back"))
            .lore(messages.lines("gui-groups-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Create group button
        setItem(46, GUIItemBuilder()
            .material(Material.EMERALD)
            .name(messages.get("gui-groups-create-group"))
            .lore(messages.lines("gui-groups-create-group-lore"))
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-groups-previous-page"))
                .lore(messages.lines("gui-groups-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupListGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-groups-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-groups-page-lore", "count" to groups.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-groups-next-page"))
                .lore(messages.lines("gui-groups-next-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupListGUI(plugin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-groups-close"))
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
        val material = if (group.isDefault) Material.ENDER_CHEST else Material.CHEST
        val color = if (group.isDefault) NamedTextColor.LIGHT_PURPLE else NamedTextColor.AQUA

        return GUIItemBuilder()
            .material(material)
            .name(group.name, color)
            .lore(messages.lines("gui-groups-lore-worlds-patterns-priority", "worlds" to group.worlds.size.toString(), "patterns" to group.patterns.size.toString(), "priority" to group.priority.toString()))
            .apply { if (group.isDefault) lore(messages.lines("gui-groups-default")) }
            .lore(messages.lines("gui-groups-lore-click-to-edit"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupEditorGUI(plugin, group.name).open(player)
            }
            .build()
    }

    override fun fillEmptySlots(inventory: org.bukkit.inventory.Inventory) {
        // Fill any remaining empty slots both visually AND in the items map
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
