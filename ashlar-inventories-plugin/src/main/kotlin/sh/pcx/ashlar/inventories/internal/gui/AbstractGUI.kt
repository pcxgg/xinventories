package sh.pcx.ashlar.inventories.internal.gui

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.menus.Icon
import sh.pcx.mortar.menus.SlotClick
import sh.pcx.mortar.menus.Text
import java.time.Instant

/**
 * A menu of buttons in a chest, drawn and guarded by Mortar: no click ever moves an item into or
 * out of it. A subclass fills [items] with what its slots show; [open] shows it.
 */
abstract class AbstractGUI(
    plugin: PluginContext,
    val title: Words,
    val size: Int
) : MenuPart(plugin) {

    protected val items = mutableMapOf<Int, GUIItem>()

    /** What fills the slots without an item of their own; null leaves them empty. */
    protected open val emptySlots: Material? = Material.GRAY_STAINED_GLASS_PANE

    /** What a menu shows, written for one viewer. */
    class Drawing(val title: Text, val rows: Int, val icons: Map<Int, Icon>, val buttons: Set<Int>)

    /** This menu as [viewer] sees it now. On the viewer's thread. */
    fun draw(viewer: Player): Drawing {
        val writing = { Writing(plugin.serviceManager.messageService, viewer) }
        val icons = HashMap<Int, Icon>()
        items.forEach { (slot, item) -> icons[slot] = item.icon(writing) }
        emptySlots?.let { pane ->
            val filler = GUIComponents.filler(pane).icon(writing)
            for (slot in 0 until size) icons.putIfAbsent(slot, filler)
        }
        return Drawing(writing().text(title), size / 9, icons, items.filterValues { it.onClick != null }.keys.toSet())
    }

    /** Shows this menu to [player]; the menu they had open makes room without the chest closing. */
    open fun open(player: Player) {
        plugin.guiManager.open(player, this)
    }

    /**
     * Opens this menu for [player] once [load] has run. For menus that read storage: [load] runs
     * in the plugin's scope, so storage calls suspend instead of blocking the server thread, and
     * the menu opens afterwards if the player is still online. [load] should fill the menu.
     */
    protected fun openAfterLoading(player: Player, load: suspend () -> Unit) {
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            try {
                load()
            } catch (e: StorageUnavailableException) {
                storageUnavailable(player)
                return@launch
            } catch (e: Exception) {
                Logging.error("Failed to load ${this@AbstractGUI.javaClass.simpleName}", e)
                messages.sendRaw(player, "gui-load-failed")
                return@launch
            }
            if (player.isOnline) plugin.guiManager.open(player, this@AbstractGUI)
        }
    }

    /** Presses the button in [slot]. False when there is none, or [click] is a key that presses no button. */
    fun press(player: Player, slot: Int, click: SlotClick): Boolean {
        val button = items[slot]?.onClick ?: return false
        if (click !in PRESSES) return false
        button(MenuClick(player, slot, click, plugin.guiManager))
        return true
    }

    /** This menu left [player]'s screen: closed, or another took its place. Not when it is drawn again. */
    open fun onClose(player: Player) {}

    /** Draws this menu again where it is open, after its [items] changed. */
    protected fun redraw() = plugin.guiManager.redraw(this)

    protected fun setItem(slot: Int, item: GUIItem) {
        if (slot in 0 until size) {
            items[slot] = item
        } else {
            Logging.warning("Attempted to set item at invalid slot $slot (size=$size) in ${this.javaClass.simpleName}")
        }
    }

    /**
     * Shows what [data] holds as real items, to look at only: [shown] draws an item, [gone] an empty
     * slot of the inventory; empty armour and offhand slots say so.
     */
    protected fun setStoredItems(
        data: PlayerData,
        gone: (StoredSlot) -> GUIItem? = { null },
        shown: (ItemStack, StoredSlot) -> GUIItem = { item, _ -> GUIItem(item) }
    ) = StoredSlot.all.forEach { stored ->
        val item = stored.of(data)
        val icon = if (item != null) shown(item, stored) else stored.placeholder() ?: gone(stored)
        icon?.let { setItem(stored.slot, it) }
    }

    protected fun setItem(row: Int, col: Int, item: GUIItem) = setItem(row * 9 + col, item)

    protected fun fillRow(row: Int, item: GUIItem) {
        for (col in 0..8) setItem(row, col, item)
    }

    /** Puts [item] into every slot of the edge. */
    protected fun fillBorder(item: GUIItem) {
        val rows = size / 9
        fillRow(0, item)
        if (rows > 1) fillRow(rows - 1, item)
        for (row in 1 until (rows - 1)) {
            setItem(row, 0, item)
            setItem(row, 8, item)
        }
    }

    private companion object {
        /** A number key, the drop key or a middle click over a button is no press of it. */
        val PRESSES = setOf(SlotClick.LEFT, SlotClick.RIGHT, SlotClick.SHIFT_LEFT, SlotClick.SHIFT_RIGHT)
    }
}
