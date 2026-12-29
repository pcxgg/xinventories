package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for editing group settings.
 */
class GroupSettingsGUI(
    plugin: PluginContext,
    private val groupName: String
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-settings-title", "group" to groupName),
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
                .name(messages.get("gui-settings-group-not-found"))
                .build()
            )
            setItem(49, createBackButton())
            return
        }

        fillBorder(GUIComponents.filler())

        val settings = group.settings

        // Row 1: Save settings
        setItem(10, createToggleItem(
            messages.getRaw("gui-settings-save-health"),
            Material.RED_DYE,
            settings.saveHealth,
            messages.lines("gui-settings-save-health-lore")
        ) { newValue ->
            updateSetting { it.copy(saveHealth = newValue) }
        })

        setItem(11, createToggleItem(
            messages.getRaw("gui-settings-save-hunger"),
            Material.COOKED_BEEF,
            settings.saveHunger,
            messages.lines("gui-settings-save-hunger-lore")
        ) { newValue ->
            updateSetting { it.copy(saveHunger = newValue) }
        })

        setItem(12, createToggleItem(
            messages.getRaw("gui-settings-save-saturation"),
            Material.GOLDEN_CARROT,
            settings.saveSaturation,
            messages.lines("gui-settings-save-saturation-lore")
        ) { newValue ->
            updateSetting { it.copy(saveSaturation = newValue) }
        })

        setItem(13, createToggleItem(
            messages.getRaw("gui-settings-save-exhaustion"),
            Material.ROTTEN_FLESH,
            settings.saveExhaustion,
            messages.lines("gui-settings-save-exhaustion-lore")
        ) { newValue ->
            updateSetting { it.copy(saveExhaustion = newValue) }
        })

        setItem(14, createToggleItem(
            messages.getRaw("gui-settings-save-experience"),
            Material.EXPERIENCE_BOTTLE,
            settings.saveExperience,
            messages.lines("gui-settings-save-experience-lore")
        ) { newValue ->
            updateSetting { it.copy(saveExperience = newValue) }
        })

        setItem(15, createToggleItem(
            messages.getRaw("gui-settings-save-potion-effects"),
            Material.POTION,
            settings.savePotionEffects,
            messages.lines("gui-settings-save-potion-effects-lore")
        ) { newValue ->
            updateSetting { it.copy(savePotionEffects = newValue) }
        })

        setItem(16, createToggleItem(
            messages.getRaw("gui-settings-save-ender-chest"),
            Material.ENDER_CHEST,
            settings.saveEnderChest,
            messages.lines("gui-settings-save-ender-chest-lore")
        ) { newValue ->
            updateSetting { it.copy(saveEnderChest = newValue) }
        })

        // Row 2: GameMode settings
        setItem(28, createToggleItem(
            messages.getRaw("gui-settings-separate-gamemode-inventories"),
            Material.COMMAND_BLOCK,
            settings.separateGameModeInventories,
            messages.lines("gui-settings-separate-gamemode-inventories-lore")
        ) { newValue ->
            updateSetting { it.copy(separateGameModeInventories = newValue) }
        })

        setItem(30, createToggleItem(
            messages.getRaw("gui-settings-save-gamemode"),
            Material.IRON_SWORD,
            settings.saveGameMode,
            messages.lines("gui-settings-save-gamemode-lore")
        ) { newValue ->
            updateSetting { it.copy(saveGameMode = newValue) }
        })

        // Row 3: Special settings
        setItem(32, createToggleItem(
            messages.getRaw("gui-settings-clear-on-death"),
            Material.SKELETON_SKULL,
            settings.clearOnDeath,
            messages.lines("gui-settings-clear-on-death-lore")
        ) { newValue ->
            updateSetting { it.copy(clearOnDeath = newValue) }
        })

        setItem(34, createToggleItem(
            messages.getRaw("gui-settings-clear-on-join"),
            Material.BARRIER,
            settings.clearOnJoin,
            messages.lines("gui-settings-clear-on-join-lore")
        ) { newValue ->
            updateSetting { it.copy(clearOnJoin = newValue) }
        })

        // Info
        setItem(4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-settings-group-settings"))
            .lore(messages.lines("gui-settings-group-settings-lore"))
            .build()
        )

        // Back button
        setItem(45, createBackButton())

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-settings-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createToggleItem(
        name: String,
        material: Material,
        enabled: Boolean,
        description: List<Component>,
        onToggle: (Boolean) -> Unit
    ): GUIItem {
        val color = if (enabled) NamedTextColor.GREEN else NamedTextColor.RED
        val status = messages.getRaw(if (enabled) "gui-settings-enabled" else "gui-settings-disabled")

        return GUIItemBuilder()
            .material(material)
            .name(name, color)
            .lore(description)
            .lore(messages.lines("gui-settings-lore-status-click-to", "status" to status.toString()))
            .onClick { event ->
                val player = event.whoClicked as Player
                onToggle(!enabled)
                messages.sendRaw(player, if (!enabled) "gui-settings-turned-on" else "gui-settings-turned-off", "setting" to name)
                GroupSettingsGUI(plugin, groupName).open(player)
            }
            .build()
    }

    private fun updateSetting(modifier: (GroupSettings) -> GroupSettings) {
        val groupService = plugin.serviceManager.groupService
        groupService.modifyGroup(groupName) {
            modifySettings(modifier)
        }
    }

    private fun createBackButton(): GUIItem {
        return GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-settings-back"))
            .lore(messages.lines("gui-settings-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupEditorGUI(plugin, groupName).open(player)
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
}
