package sh.pcx.ashlar.inventories.internal.gui

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import sh.pcx.ashlar.inventories.internal.platform.createInventory
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import java.time.Instant

/**
 * Abstract base class for GUI implementations.
 */
abstract class AbstractGUI(
    protected val plugin: PluginContext,
    override val title: Component,
    override val size: Int
) : GUI {

    protected val items = mutableMapOf<Int, GUIItem>()

    /** Every word a menu shows comes from the messages files. */
    protected val messages: MessageService get() = plugin.serviceManager.messageService

    /** [key] as an item name built by hand: not italic. */
    protected fun nameOf(key: String, vararg placeholders: Pair<String, String>): Component =
        messages.get(key, *placeholders).decoration(TextDecoration.ITALIC, false)

    /** [key]'s lines as item lore built by hand: not italic, gray unless a line has a colour of its own. */
    protected fun loreOf(key: String, vararg placeholders: Pair<String, String>): List<Component> =
        messages.lines(key, *placeholders).map { it.colorIfAbsent(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false) }
    protected var inventory: Inventory? = null

    /** [time] as every menu writes a date: the messages' pattern, the server's time zone, named. */
    protected fun dateTime(time: Instant): String = HistoryText.dateTime(messages, null, time)

    override fun createInventory(player: Player): Inventory {
        // Use a custom holder so the inventory carries its own GUI identity. Event handlers can then
        // recognize our GUIs via the holder instead of a side tracking map, which prevents clicks
        // from slipping through uncancelled when that map is out of sync (reload/navigation).
        val holder = XInvGuiHolder(this)
        val inv = createInventory(holder, size, title)
        holder.attach(inv)

        // Populate with items from the items map
        items.forEach { (slot, guiItem) ->
            if (slot in 0 until size) {
                inv.setItem(slot, guiItem.itemStack)
            }
        }

        // Fill empty slots if needed
        fillEmptySlots(inv)

        inventory = inv
        return inv
    }

    override fun open(player: Player) {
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
                messages.sendRaw(player, "storage-unavailable-command", "reason" to plugin.serviceManager.storageService.unavailableReason())
                return@launch
            } catch (e: Exception) {
                Logging.error("Failed to load ${this@AbstractGUI.javaClass.simpleName}", e)
                messages.sendRaw(player, "gui-load-failed")
                return@launch
            }
            if (player.isOnline) plugin.guiManager.open(player, this@AbstractGUI)
        }
    }

    /**
     * Runs [block] in the plugin's scope on [player]'s thread (an action started from a click);
     * storage being unavailable is reported to them instead of failing silently.
     */
    protected fun launchFor(player: Player, block: suspend () -> Unit) {
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            try {
                block()
            } catch (e: StorageUnavailableException) {
                messages.sendRaw(player, "storage-unavailable-command", "reason" to plugin.serviceManager.storageService.unavailableReason())
            }
        }
    }

    /**
     * Runs [block] on the plugin's storage threads and returns its result to the caller's thread.
     * For reads inside [openAfterLoading] that block (JDBC without a dispatcher of its own, or
     * walking every stored player): the load itself runs on the viewer's thread.
     */
    protected suspend fun <T> offThread(block: suspend () -> T): T = withContext(plugin.storageDispatcher) { block() }

    override fun onClick(event: InventoryClickEvent): Boolean {
        val slot = event.rawSlot

        // Validate slot is within our GUI bounds
        if (slot < 0 || slot >= size) {
            // Click in player inventory or outside - ignore
            return true
        }

        // Look up the GUIItem for this slot
        val guiItem = items[slot]
        Logging.debug { "Click at slot $slot in ${this.javaClass.simpleName}, hasItem=${guiItem != null}, hasHandler=${guiItem?.onClick != null}" }

        if (guiItem != null && guiItem.onClick != null) {
            try {
                Logging.debug { "Invoking click handler for slot $slot in ${this.javaClass.simpleName}" }
                guiItem.onClick.invoke(event)
                Logging.debug { "Click handler completed for slot $slot" }
            } catch (e: Exception) {
                Logging.error("Error in GUI click handler at slot $slot", e)
            }
        } else {
            Logging.debug { "No click handler for slot $slot (item=${guiItem?.itemStack?.type})" }
        }

        return true // Always cancel
    }

    override fun onClose(event: InventoryCloseEvent) {
        // Override in subclasses if needed
    }

    override fun refresh(player: Player) {
        val inv = inventory ?: return

        items.forEach { (slot, guiItem) ->
            if (slot in 0 until size) {
                inv.setItem(slot, guiItem.itemStack)
            }
        }
    }

    /**
     * Sets an item in a slot.
     */
    protected fun setItem(slot: Int, item: GUIItem) {
        if (slot in 0 until size) {
            items[slot] = item
        } else {
            Logging.warning("Attempted to set item at invalid slot $slot (size=$size) in ${this.javaClass.simpleName}")
        }
    }

    /**
     * Sets an item using row and column.
     */
    protected fun setItem(row: Int, col: Int, item: GUIItem) {
        val slot = row * 9 + col
        setItem(slot, item)
    }

    /**
     * Fills a row with an item.
     */
    protected fun fillRow(row: Int, item: GUIItem) {
        for (col in 0..8) {
            setItem(row, col, item)
        }
    }

    /**
     * Fills a column with an item.
     */
    protected fun fillColumn(col: Int, item: GUIItem) {
        for (row in 0 until (size / 9)) {
            setItem(row, col, item)
        }
    }

    /**
     * Fills the border with an item.
     */
    protected fun fillBorder(item: GUIItem) {
        val rows = size / 9

        // Top and bottom rows
        fillRow(0, item)
        if (rows > 1) {
            fillRow(rows - 1, item)
        }

        // Left and right columns (excluding corners already filled)
        for (row in 1 until (rows - 1)) {
            setItem(row, 0, item)
            setItem(row, 8, item)
        }
    }

    /**
     * Fills empty slots with an item.
     * Note: This only fills the Bukkit inventory visually.
     * For click handling, items must be added to the items map via setItem().
     */
    protected open fun fillEmptySlots(inventory: Inventory) {
        // Override in subclasses to fill empty slots with filler items
    }

    /**
     * Gets the number of items registered for click handling.
     */
    protected fun getRegisteredItemCount(): Int = items.size
}

/**
 * Represents an item in a GUI with optional click handler.
 */
data class GUIItem(
    val itemStack: ItemStack,
    val onClick: ((InventoryClickEvent) -> Unit)? = null
)
