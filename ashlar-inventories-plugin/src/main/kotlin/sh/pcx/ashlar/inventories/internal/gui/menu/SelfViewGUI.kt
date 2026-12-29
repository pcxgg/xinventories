package sh.pcx.ashlar.inventories.internal.gui.menu

import net.kyori.adventure.text.Component
import org.bukkit.Material
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.model.PlayerData

/**
 * A player's own stored inventory of another group (`/ashinv mine view`), to look at only. The
 * items shown are copies with no click handlers, and the menu offers no editable slots, so
 * GUIManager cancels every click, drag, shift-click, number-key swap, double-click gather and
 * creative middle-click on it: nothing can be taken out.
 *
 * Layout: slots 0-35 as in the player inventory (hotbar first), 36-39 boots to helmet, 40 the
 * offhand, a bottom row of panes with a close button.
 */
class SelfViewGUI(plugin: PluginContext, title: Component, data: PlayerData) : AbstractGUI(plugin, title, SIZE) {

    init {
        data.mainInventory.forEach { (slot, item) ->
            if (slot in 0 until MAIN_SLOTS && !item.type.isAir) setItem(slot, GUIItem(item.clone()))
        }
        data.armorInventory.forEach { (slot, item) ->
            if (slot in 0 until ARMOR_SLOTS && !item.type.isAir) setItem(MAIN_SLOTS + slot, GUIItem(item.clone()))
        }
        data.offhand?.takeUnless { it.type.isAir }?.let { setItem(OFFHAND_SLOT, GUIItem(it.clone())) }
        for (slot in SIZE - 9 until SIZE) setItem(slot, GUIComponents.filler())
        setItem(CLOSE_SLOT, GUIComponents.closeButton(messages))
    }

    private companion object {
        const val SIZE = 54
        const val MAIN_SLOTS = 36
        const val ARMOR_SLOTS = 4
        const val OFFHAND_SLOT = 40
        const val CLOSE_SLOT = 49
    }
}
