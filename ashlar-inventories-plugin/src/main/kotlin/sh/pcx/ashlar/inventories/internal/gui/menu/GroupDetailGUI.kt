package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * GUI showing details of a specific group.
 */
class GroupDetailGUI(
    plugin: PluginContext,
    private val groupName: String
) : AbstractGUI(
    plugin,
    Words.of("gui-browser-group-title", "group" to groupName),
    45
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName)

        if (group == null) {
            // Group not found
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-groupdetail-group-not-found"))
                .build()
            )
            setItem(40, GUIComponents.backButton {})
            return
        }

        // Fill border
        fillBorder(GUIComponents.filler())

        // Group info
        setItem(1, 1, GUIItemBuilder()
            .material(if (group.isDefault) Material.ENDER_CHEST else Material.CHEST)
            .name(group.name, Shade.GOLD)
            .lore(messages.lines(if (group.isDefault) "gui-groupdetail-default" else "gui-groupedit-custom"))
            .build()
        )

        // Settings info
        setItem(1, 3, GUIItemBuilder()
            .material(Material.COMPARATOR)
            .name(messages.get("gui-groupdetail-settings"))
            .lore(messages.lines("gui-groupdetail-settings-lore", "separate" to group.settings.separateGameModeInventories, "ender_chest" to group.settings.saveEnderChest))
            .build()
        )

        // Worlds list
        val worldsLore = if (group.worlds.isEmpty()) {
            messages.lines("gui-groupdetail-no-worlds")
        } else {
            (group.worlds.take(10).map { messages.lines("gui-groupdetail-entry", "value" to it) } +
                listOfNotNull(if (group.worlds.size > 10) messages.lines("gui-groupdetail-more", "count" to (group.worlds.size - 10)) else null)).reduce(Words::below)
        }

        setItem(1, 5, GUIItemBuilder()
            .material(Material.GRASS_BLOCK)
            .name(messages.get("gui-groupdetail-worlds", "worlds" to group.worlds.size))
            .apply {
                lore(worldsLore)
            }
            .build()
        )

        // Patterns list
        val patternsLore = if (group.patterns.isEmpty()) {
            messages.lines("gui-patterns-none-defined-lore")
        } else {
            (group.patterns.take(10).map { messages.lines("gui-groupdetail-entry", "value" to it) } +
                listOfNotNull(if (group.patterns.size > 10) messages.lines("gui-groupdetail-more", "count" to (group.patterns.size - 10)) else null)).reduce(Words::below)
        }

        setItem(1, 7, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-groupdetail-patterns", "patterns" to group.patterns.size))
            .apply {
                lore(patternsLore)
            }
            .build()
        )

        // Statistics
        setItem(3, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-groupdetail-statistics"))
            .lore(messages.lines("gui-groupdetail-statistics-lore"))
            .build()
        )

        // Back button
        setItem(4, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-groupdetail-back"))
            .lore(messages.lines("gui-groupdetail-back-lore"))
            .onClick { event ->
                val player = event.player
                GroupListGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(4, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-groupdetail-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }
}
