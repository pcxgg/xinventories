package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for managing all world-to-group assignments.
 */
class WorldManagerGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-worldmgr-title"),
    54
) {

    private val itemsPerPage = 36
    private val allWorlds: List<WorldInfo>

    init {
        val groupService = plugin.serviceManager.groupService
        val worldAssignments = groupService.getWorldAssignments()

        allWorlds = Bukkit.getWorlds().map { world ->
            val resolvedGroup = groupService.getGroupForWorld(world.name)
            val isExplicit = worldAssignments.containsKey(world.name)
            val isPattern = resolvedGroup.matchesPattern(world.name) && !resolvedGroup.worlds.contains(world.name)

            WorldInfo(
                name = world.name,
                groupName = resolvedGroup.name,
                assignmentType = when {
                    isExplicit -> AssignmentType.EXPLICIT
                    isPattern -> AssignmentType.PATTERN
                    else -> AssignmentType.DEFAULT
                }
            )
        }.sortedBy { it.name }

        setupItems()
    }

    private fun setupItems() {
        val groupService = plugin.serviceManager.groupService
        val groups = groupService.getAllGroups()

        // Fill bottom two rows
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
            setItem(slot, createWorldItem(world, groups))
        }

        // Info
        setItem(40, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-worldmgr-world-assignments"))
            .lore(messages.lines("gui-worldmgr-world-assignments-lore"))
            .build()
        )

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-worldmgr-back"))
            .lore(messages.lines("gui-worldmgr-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Previous page
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worldmgr-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    WorldManagerGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-worldmgr-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-worldmgr-page-lore", "count" to allWorlds.size.toString()))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worldmgr-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    WorldManagerGUI(plugin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-worldmgr-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createWorldItem(world: WorldInfo, groups: List<Group>): GUIItem {
        val material = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> Material.LIME_CONCRETE
            AssignmentType.PATTERN -> Material.YELLOW_CONCRETE
            AssignmentType.DEFAULT -> Material.GRAY_CONCRETE
        }

        val color = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> NamedTextColor.GREEN
            AssignmentType.PATTERN -> NamedTextColor.YELLOW
            AssignmentType.DEFAULT -> NamedTextColor.GRAY
        }

        val assignmentLore = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> messages.lines("gui-worldmgr-explicit")
            AssignmentType.PATTERN -> messages.lines("gui-worldmgr-pattern")
            AssignmentType.DEFAULT -> messages.lines("gui-worlds-default")
        }

        return GUIItemBuilder()
            .material(material)
            .name(world.name, color)
            .lore(messages.lines("gui-worldmgr-lore-group", "group" to world.groupName.toString()))
            .lore(assignmentLore)
            .lore(messages.lines("gui-worldmgr-lore-left-click-cycle"))
            .onClick { event ->
                val player = event.whoClicked as Player
                val groupService = plugin.serviceManager.groupService

                if (event.isRightClick) {
                    // Remove explicit assignment
                    groupService.unassignWorld(world.name)
                    messages.sendRaw(player, "gui-worldmgr-removed", "world" to world.name)
                } else {
                    // Cycle to next group
                    val sortedGroups = groups.sortedBy { it.name }
                    val currentIndex = sortedGroups.indexOfFirst { it.name == world.groupName }
                    val nextIndex = (currentIndex + 1) % sortedGroups.size
                    val nextGroup = sortedGroups[nextIndex]

                    groupService.assignWorldToGroup(world.name, nextGroup.name)
                    messages.sendRaw(player, "gui-worldmgr-assigned", "world" to world.name, "group" to nextGroup.name)
                }

                // Refresh
                WorldManagerGUI(plugin, page).open(player)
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

    private data class WorldInfo(
        val name: String,
        val groupName: String,
        val assignmentType: AssignmentType
    )

    private enum class AssignmentType {
        EXPLICIT,
        PATTERN,
        DEFAULT
    }
}
