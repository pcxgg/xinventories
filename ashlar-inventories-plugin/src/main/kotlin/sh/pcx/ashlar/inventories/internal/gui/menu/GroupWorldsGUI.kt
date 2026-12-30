package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import org.bukkit.Bukkit
import org.bukkit.Material

/**
 * GUI for managing worlds assigned to a group.
 */
class GroupWorldsGUI(
    plugin: PluginContext,
    private val groupName: String,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-worlds-title", "group" to groupName),
    54
) {

    private val itemsPerPage = 36
    private val allWorlds: List<WorldEntry>

    init {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName)
        val assignedWorlds = group?.let { groupService.worldsOf(it) } ?: emptySet()

        // Get all loaded worlds and mark which are assigned
        allWorlds = Bukkit.getWorlds()
            .map { world ->
                val currentGroup = groupService.getGroupForWorld(world.name)
                WorldEntry(
                    name = world.name,
                    assignedToThisGroup = assignedWorlds.any { it.equals(world.name, ignoreCase = true) },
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
                val player = event.player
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
                    val player = event.player
                    GroupWorldsGUI(plugin, groupName, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-worlds-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-worlds-page-lore", "count" to allWorlds.size))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worlds-next-page"))
                .onClick { event ->
                    val player = event.player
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
                event.close()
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
            world.assignedToThisGroup -> Shade.GREEN
            world.currentGroupName != groupName -> Shade.YELLOW
            else -> Shade.GRAY
        }

        val statusLore = when {
            world.assignedToThisGroup -> messages.lines("gui-worlds-assigned-here")
            world.isPatternMatch -> messages.lines("gui-worlds-pattern-match", "group" to world.currentGroupName)
            world.currentGroupName == groupName -> messages.lines("gui-worlds-default")
            else -> messages.lines("gui-worlds-assigned-to", "group" to world.currentGroupName)
        }

        return GUIItemBuilder()
            .material(material)
            .name(world.name, color)
            .lore(statusLore)
            .lore(messages.lines(if (world.assignedToThisGroup) "gui-worlds-click-remove" else "gui-worlds-click-add"))
            .onClick { event ->
                val player = event.player
                val groupService = plugin.serviceManager.groupService

                if (world.assignedToThisGroup) {
                    // Remove from this group
                    groupService.unassignWorld(world.name).fold(
                        onSuccess = { messages.sendRaw(player, "gui-worlds-removed", "world" to world.name, "group" to groupName) },
                        onFailure = { messages.sendRaw(player, "worlds-elsewhere") }
                    )
                } else {
                    // Add to this group (removes from others)
                    groupService.assignWorldToGroup(world.name, groupName).fold(
                        onSuccess = { messages.sendRaw(player, "gui-worlds-added", "world" to world.name, "group" to groupName) },
                        onFailure = { messages.sendRaw(player, "worlds-elsewhere") }
                    )
                }

                // Refresh
                GroupWorldsGUI(plugin, groupName, page).open(player)
            }
            .build()
    }

    private data class WorldEntry(
        val name: String,
        val assignedToThisGroup: Boolean,
        val currentGroupName: String,
        val isPatternMatch: Boolean
    )
}
