package sh.pcx.ashlar.inventories.internal.gui

import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.event.player.PlayerPortalEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerTeleportEvent
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID

/**
 * The inventory editors that are open. They are the plugin's only chests in which items move, so
 * they are not Mortar's: Mortar's menus let no item move at all. Which clicks may is decided here.
 */
class Editors(private val plugin: PluginContext) : Listener {

    private val byAdmin = HashMap<UUID, EditorSession>()
    private val byTarget = HashMap<UUID, EditorSession>()

    fun of(admin: Player): EditorSession? = synchronized(this) { byAdmin[admin.uniqueId] }

    /**
     * Opens an editor on [target] for [admin], on their thread. False when someone edits that
     * player already, or when one of the two is on the other side of another editor: what they
     * carry is then not settled.
     */
    fun open(admin: Player, target: EditorTarget, data: PlayerData): Boolean {
        val session = EditorSession(plugin, admin, target, data) { ended ->
            synchronized(this) {
                byAdmin.remove(admin.uniqueId, ended)
                byTarget.remove(target.id, ended)
            }
        }
        synchronized(this) {
            if (byAdmin.containsKey(admin.uniqueId) || byTarget.containsKey(target.id)) return false
            if (admin.uniqueId != target.id && (byAdmin.containsKey(target.id) || byTarget.containsKey(admin.uniqueId))) return false
            byAdmin[admin.uniqueId] = session
            byTarget[target.id] = session
        }
        session.open()
        return true
    }

    /** Undoes every edit that is not saved. The plugin is stopping and could not save it any more. */
    fun stop() {
        val open = synchronized(this) { byAdmin.toMap() }
        open.forEach { (id, session) ->
            session.interrupt()
            plugin.plugin.server.getPlayer(id)?.takeIf { it.openInventory.topInventory.holder === session }?.closeInventory()
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onClick(event: InventoryClickEvent) {
        val session = event.inventory.holder as? EditorSession ?: return
        if (session.frozen() || event.action in NEVER) return deny(event)
        val clicked = event.clickedInventory ?: return deny(event)
        if (clicked != event.inventory) {
            if (event.action != InventoryAction.MOVE_TO_OTHER_INVENTORY) return
            if (session.mergesIntoOwnItem(event.currentItem)) return deny(event)
        } else if (!session.editable(event.rawSlot)) {
            deny(event)
            if (event.click !in PRESSES) return
            try {
                session.press(event)
            } catch (e: Exception) {
                Logging.error("Error in the inventory editor of ${event.whoClicked.name}", e)
            }
            return
        }
        touchedNextTick(session, event.whoClicked as? Player ?: return)
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onDrag(event: InventoryDragEvent) {
        val session = event.inventory.holder as? EditorSession ?: return
        val inside = event.rawSlots.filter { it < EditorSession.SIZE }
        if (session.frozen() || !inside.all(session::editable)) {
            event.isCancelled = true
            event.result = Event.Result.DENY
        } else if (inside.isNotEmpty()) {
            touchedNextTick(session, event.whoClicked as? Player ?: return)
        }
    }

    private fun deny(event: InventoryClickEvent) {
        event.isCancelled = true
        event.result = Event.Result.DENY
    }

    /** The chest holds the outcome of a click only after the event. */
    private fun touchedNextTick(session: EditorSession, admin: Player) {
        plugin.scheduler.runForEntity(admin, null) { session.touched() }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onClose(event: InventoryCloseEvent) {
        (event.inventory.holder as? EditorSession)?.closed()
    }

    /** What an admin holds in an open editor may be the player's still: it cannot leave them. */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onDrop(event: PlayerDropItemEvent) {
        if (of(event.player) != null) event.isCancelled = true
    }

    /** Closing now puts the save before the switch of the admin's own inventory. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) = leftWorld(event)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPortal(event: PlayerPortalEvent) = leftWorld(event)

    private fun leftWorld(event: PlayerTeleportEvent) {
        if (event.to?.world != event.from.world && of(event.player) != null) event.player.closeInventory()
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onGameMode(event: PlayerGameModeChangeEvent) {
        if (of(event.player) != null) event.player.closeInventory()
    }

    /** Before the quit save reads what they carry. */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onQuit(event: PlayerQuitEvent) {
        of(event.player)?.interrupt()
    }

    /** Before anything counts the drops. */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onDeath(event: PlayerDeathEvent) {
        of(event.entity)?.interrupt(if (event.keepInventory) null else event.drops)
    }

    private companion object {
        /**
         * A double click gathers from both inventories, a middle click copies, and a drop would put
         * an item on the ground that may have to go back.
         */
        val NEVER = setOf(
            InventoryAction.COLLECT_TO_CURSOR, InventoryAction.CLONE_STACK, InventoryAction.DROP_ALL_CURSOR,
            InventoryAction.DROP_ONE_CURSOR, InventoryAction.DROP_ALL_SLOT, InventoryAction.DROP_ONE_SLOT
        )

        /** Number keys and the like press no button. */
        val PRESSES = setOf(ClickType.LEFT, ClickType.RIGHT, ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT)
    }
}
