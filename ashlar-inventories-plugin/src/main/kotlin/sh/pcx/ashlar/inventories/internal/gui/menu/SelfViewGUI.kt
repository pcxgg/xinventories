package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import org.bukkit.Material
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.StoredSlot
import sh.pcx.ashlar.inventories.internal.model.PlayerData

/**
 * A player's own stored inventory of another group (`/ashinv mine view`), to look at only. The
 * items shown are copies without click handlers in one of Mortar's guarded chests: nothing can be
 * taken out.
 *
 * Layout: slots 0-35 as in the player inventory (hotbar first), 36-39 boots to helmet, 40 the
 * offhand, a bottom row of panes with a close button.
 */
class SelfViewGUI(plugin: PluginContext, title: Words, data: PlayerData) : AbstractGUI(plugin, title, SIZE) {

    /** What is empty stays empty: this is what they have stored. */
    override val emptySlots: Material? = null

    init {
        StoredSlot.all.forEach { stored -> stored.of(data)?.let { setItem(stored.slot, GUIItem(it)) } }
        for (slot in SIZE - 9 until SIZE) setItem(slot, GUIComponents.filler())
        setItem(CLOSE_SLOT, GUIComponents.closeButton())
    }

    private companion object {
        const val SIZE = 54
        const val CLOSE_SLOT = 49
    }
}
