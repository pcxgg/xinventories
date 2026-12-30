package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * GUI for editing a group's configuration.
 */
class GroupEditorGUI(
    plugin: PluginContext,
    private val groupName: String
) : AbstractGUI(
    plugin,
    Words.of("gui-groupedit-title", "group" to groupName),
    54
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName)

        if (group == null) {
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-groupedit-group-not-found"))
                .build()
            )
            setItem(49, createBackButton())
            return
        }

        fillBorder(GUIComponents.filler())

        // Group info header
        setItem(4, GUIItemBuilder()
            .material(if (group.isDefault) Material.ENDER_CHEST else Material.CHEST)
            .name(group.name, Shade.GOLD)
            .lore(messages.lines(if (group.isDefault) "gui-groupedit-default" else "gui-groupedit-custom"))
            .lore(messages.lines("gui-groupedit-lore-priority", "priority" to group.priority))
            .build()
        )

        // === WORLDS SECTION ===
        setItem(19, GUIItemBuilder()
            .material(Material.GRASS_BLOCK)
            .name(messages.get("gui-groupedit-manage-worlds"))
            .lore(messages.lines("gui-groupedit-manage-worlds-lore", "worlds" to group.worlds.size))
            .onClick { event ->
                val player = event.player
                GroupWorldsGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // === PATTERNS SECTION ===
        setItem(21, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-groupedit-manage-patterns"))
            .lore(messages.lines("gui-groupedit-manage-patterns-lore", "patterns" to group.patterns.size))
            .onClick { event ->
                val player = event.player
                GroupPatternsGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // === SETTINGS SECTION ===
        setItem(23, GUIItemBuilder()
            .material(Material.COMPARATOR)
            .name(messages.get("gui-groupedit-group-settings"))
            .lore(messages.lines("gui-groupedit-group-settings-lore"))
            .onClick { event ->
                val player = event.player
                GroupSettingsGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // === PRIORITY SECTION ===
        setItem(25, GUIItemBuilder()
            .material(Material.ANVIL)
            .name(messages.get("gui-groupedit-priority", "priority" to group.priority))
            .lore(messages.lines("gui-groupedit-priority-lore"))
            .onClick { event ->
                val player = event.player
                val delta = when {
                    event.isShiftClick && event.isLeftClick -> 10
                    event.isShiftClick && event.isRightClick -> -10
                    event.isLeftClick -> 1
                    event.isRightClick -> -1
                    else -> 0
                }
                if (delta != 0) {
                    groupService.modifyGroup(groupName) {
                        setPriority(group.priority + delta)
                    }
                    messages.sendRaw(player, "gui-groupedit-priority-updated", "priority" to (group.priority + delta))
                    GroupEditorGUI(plugin, groupName).open(player)
                }
            }
            .build()
        )

        // === CONDITIONS SECTION ===
        setItem(30, GUIItemBuilder()
            .material(Material.NAME_TAG)
            .name(messages.get("gui-groupedit-conditions"))
            .lore(messages.lines(if (group.conditions?.hasConditions() == true) "gui-groupedit-conditions-set" else "gui-groupedit-no-conditions"))
            .lore(messages.lines("gui-groupedit-conditions-lore"))
            .onClick { event ->
                val player = event.player
                ConditionalGroupsGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // === ITEM RESTRICTIONS SECTION ===
        setItem(32, GUIItemBuilder()
            // Not a barrier: that is the close button's icon in every menu.
            .material(Material.IRON_BARS)
            .name(messages.get("gui-groupedit-item-restrictions"))
            .lore(messages.lines("gui-groupedit-item-restrictions-lore"))
            .onClick { event ->
                val player = event.player
                if (player.hasPermission("ashlar.inventories.command.restrict")) {
                    ItemRestrictionsGUI(plugin, groupName).open(player)
                } else {
                    messages.sendRaw(player, "gui-groupedit-no-permission-restrictions")
                }
            }
            .build()
        )

        // === DELETE BUTTON ===
        if (!group.isDefault) {
            setItem(40, GUIItemBuilder()
                .material(Material.TNT)
                .name(messages.get("gui-groupedit-delete-group"))
                .lore(messages.lines("gui-groupedit-delete-group-lore"))
                .onClick { event ->
                    val player = event.player
                    confirm(player, "group-delete", messages.get("gui-groupedit-delete-group"),
                        messages.lines("gui-groupedit-delete-confirm", "group" to groupName), no = { GroupEditorGUI(plugin, groupName).open(player) }) {
                        val result = groupService.deleteGroup(groupName)
                        if (result.isSuccess) {
                            messages.sendRaw(player, "gui-groupedit-deleted", "group" to groupName)
                            GroupListGUI(plugin).open(player)
                        } else {
                            messages.sendRaw(player, "gui-groupedit-delete-failed", "error" to messages.describe(player, result.exceptionOrNull()))
                        }
                    }
                }
                .build()
            )
        }

        // Back button
        setItem(45, createBackButton())

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-groupedit-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun createBackButton(): GUIItem {
        return GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-groupedit-back"))
            .lore(messages.lines("gui-groupedit-back-lore"))
            .onClick { event ->
                val player = event.player
                GroupListGUI(plugin).open(player)
            }
            .build()
    }
}
