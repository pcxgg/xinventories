package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for managing worlds assigned to a group.
 */
class GroupWorldsGUI(
    plugin: PluginContext,
    private val groupName: String,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-worlds-title", "group" to groupName),
    54
) {

    private val itemsPerPage = 36
    private val allWorlds: List<WorldEntry>

    init {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName)
        val assignedWorlds = group?.worlds ?: emptySet()

        // Get all loaded worlds and mark which are assigned
        allWorlds = Bukkit.getWorlds()
            .map { world ->
                val currentGroup = groupService.getGroupForWorld(world.name)
                WorldEntry(
                    name = world.name,
                    assignedToThisGroup = assignedWorlds.contains(world.name),
                    currentGroupName = currentGroup.name,
                    isPatternMatch = currentGroup.matchesPattern(world.name) && !currentGroup.worlds.contains(world.name)
                )
            }
            .sortedWith(compareByDescending<WorldEntry> { it.assignedToThisGroup }.thenBy { it.name })

        setupItems()
    }

    private fun setupItems() {
        val groupService = plugin.serviceManager.groupService

        // Fill bottom two rows for navigation
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (allWorlds.isEmpty()) 0 else (allWorlds.size - 1) / itemsPerPage

        // Populate worlds
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, allWorlds.size)

        for (i in startIndex until endIndex) {
            val world = allWorlds[i]
            val slot = i - startIndex
            setItem(slot, createWorldItem(world))
        }

        // Info
        setItem(40, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-worlds-world-assignment"))
            .lore(messages.lines("gui-worlds-world-assignment-lore"))
            .build()
        )

        // Navigation - Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-worlds-back"))
            .lore(messages.lines("gui-worlds-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupEditorGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // Previous page
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worlds-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupWorldsGUI(plugin, groupName, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-worlds-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-worlds-page-lore", "count" to allWorlds.size.toString()))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worlds-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    GroupWorldsGUI(plugin, groupName, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-worlds-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createWorldItem(world: WorldEntry): GUIItem {
        val material = when {
            world.assignedToThisGroup -> Material.LIME_CONCRETE
            world.currentGroupName != groupName && !world.isPatternMatch -> Material.YELLOW_CONCRETE
            else -> Material.GRAY_CONCRETE
        }

        val color = when {
            world.assignedToThisGroup -> NamedTextColor.GREEN
            world.currentGroupName != groupName -> NamedTextColor.YELLOW
            else -> NamedTextColor.GRAY
        }

        val statusLore = when {
            world.assignedToThisGroup -> messages.lines("gui-worlds-assigned-here")
            world.isPatternMatch -> messages.lines("gui-worlds-pattern-match", "group" to world.currentGroupName.toString())
            world.currentGroupName == groupName -> messages.lines("gui-worlds-default")
            else -> messages.lines("gui-worlds-assigned-to", "group" to world.currentGroupName.toString())
        }

        return GUIItemBuilder()
            .material(material)
            .name(world.name, color)
            .lore(statusLore)
            .lore(messages.lines(if (world.assignedToThisGroup) "gui-worlds-click-remove" else "gui-worlds-click-add"))
            .onClick { event ->
                val player = event.whoClicked as Player
                val groupService = plugin.serviceManager.groupService

                if (world.assignedToThisGroup) {
                    // Remove from this group
                    groupService.modifyGroup(groupName) {
                        removeWorld(world.name)
                    }
                    messages.sendRaw(player, "gui-worlds-removed", "world" to world.name, "group" to groupName)
                } else {
                    // Add to this group (removes from others)
                    groupService.assignWorldToGroup(world.name, groupName)
                    messages.sendRaw(player, "gui-worlds-added", "world" to world.name, "group" to groupName)
                }

                // Refresh
                GroupWorldsGUI(plugin, groupName, page).open(player)
            }
            .build()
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

    private data class WorldEntry(
        val name: String,
        val assignedToThisGroup: Boolean,
        val currentGroupName: String,
        val isPatternMatch: Boolean
    )
}
