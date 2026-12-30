package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import sh.pcx.ashlar.inventories.internal.service.WorldMembership
import org.bukkit.Material

/**
 * GUI for managing all world-to-group assignments.
 */
class WorldManagerGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-worldmgr-title"),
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

        when (groupService.membership.state) {
            WorldMembership.State.OWN -> Unit
            WorldMembership.State.FOLLOWING -> setItem(41, GUIItemBuilder()
                .material(Material.GRASS_BLOCK)
                .name(messages.get("gui-worldmgr-elsewhere"))
                .lore(messages.lines("gui-worldmgr-elsewhere-lore"))
                .build()
            )
            WorldMembership.State.HOLDING -> {
                setItem(39, confirmItem(false, Material.WRITABLE_BOOK))
                setItem(41, confirmItem(true, Material.GRASS_BLOCK))
            }
        }

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-worldmgr-back"))
            .lore(messages.lines("gui-worldmgr-back-lore"))
            .onClick { event ->
                val player = event.player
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
                    val player = event.player
                    WorldManagerGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-worldmgr-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-worldmgr-page-lore", "count" to allWorlds.size))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-worldmgr-next-page"))
                .onClick { event ->
                    val player = event.player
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
                event.close()
            }
            .build()
        )
    }

    /** Ashlar Worlds is gone: says that groups.yml counts now, with its [last] groups or as the file is. */
    private fun confirmItem(last: Boolean, material: Material): GUIItem {
        val name = messages.get(if (last) "gui-worldmgr-confirm-last" else "gui-worldmgr-confirm-file")
        val what = messages.lines(if (last) "gui-worldmgr-confirm-last-lore" else "gui-worldmgr-confirm-file-lore")
        return GUIItemBuilder()
            .material(material)
            .name(name)
            .lore(what)
            .onClick { event ->
                val player = event.player
                val again = { WorldManagerGUI(plugin, page).open(player) }
                confirm(player, "worlds-confirm", name, what, no = again) {
                    plugin.scope.launch(plugin.globalDispatcher) {
                        val done = plugin.serviceManager.worldGroupsLink?.confirm(last) == true
                        withContext(plugin.dispatcherFor(player)) {
                            messages.sendRaw(player, if (!done) "worlds-confirm-nothing" else if (last) "worlds-confirmed-last" else "worlds-confirmed-file")
                            again()
                        }
                    }
                }
            }
            .build()
    }

    private fun createWorldItem(world: WorldInfo, groups: List<Group>): GUIItem {
        val material = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> Material.LIME_CONCRETE
            AssignmentType.PATTERN -> Material.YELLOW_CONCRETE
            AssignmentType.DEFAULT -> Material.GRAY_CONCRETE
        }

        val color = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> Shade.GREEN
            AssignmentType.PATTERN -> Shade.YELLOW
            AssignmentType.DEFAULT -> Shade.GRAY
        }

        val assignmentLore = when (world.assignmentType) {
            AssignmentType.EXPLICIT -> messages.lines("gui-worldmgr-explicit")
            AssignmentType.PATTERN -> messages.lines("gui-worldmgr-pattern")
            AssignmentType.DEFAULT -> messages.lines("gui-worlds-default")
        }

        return GUIItemBuilder()
            .material(material)
            .name(world.name, color)
            .lore(messages.lines("gui-worldmgr-lore-group", "group" to world.groupName))
            .lore(assignmentLore)
            .lore(messages.lines("gui-worldmgr-lore-left-click-cycle"))
            .onClick { event ->
                val player = event.player
                val groupService = plugin.serviceManager.groupService

                if (event.isRightClick) {
                    // Remove explicit assignment
                    groupService.unassignWorld(world.name).fold(
                        onSuccess = { messages.sendRaw(player, "gui-worldmgr-removed", "world" to world.name) },
                        onFailure = { messages.sendRaw(player, "worlds-elsewhere") }
                    )
                } else {
                    // Cycle to next group
                    val sortedGroups = groups.sortedBy { it.name }
                    val currentIndex = sortedGroups.indexOfFirst { it.name == world.groupName }
                    val nextIndex = (currentIndex + 1) % sortedGroups.size
                    val nextGroup = sortedGroups[nextIndex]

                    groupService.assignWorldToGroup(world.name, nextGroup.name).fold(
                        onSuccess = { messages.sendRaw(player, "gui-worldmgr-assigned", "world" to world.name, "group" to nextGroup.name) },
                        onFailure = { messages.sendRaw(player, "worlds-elsewhere") }
                    )
                }

                // Refresh
                WorldManagerGUI(plugin, page).open(player)
            }
            .build()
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
