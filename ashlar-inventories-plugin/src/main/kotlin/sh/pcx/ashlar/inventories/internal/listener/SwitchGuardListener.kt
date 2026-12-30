package sh.pcx.ashlar.inventories.internal.listener

import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.LooseItems

/**
 * Blocks everything that moves items in or out of a player's inventory while their inventory is
 * being switched (a join load, world or gamemode switch is running or queued) or while anti-dupe
 * has frozen them.
 *
 * Between the snapshot of the old inventory and the apply of the new one the player still holds
 * the old items; a drop, a chest click or an item use in that window would put the items both in
 * storage and in the world. The window is normally a few ticks.
 */
class SwitchGuardListener(private val plugin: PluginContext) : Listener {

    private val inventoryService get() = plugin.serviceManager.inventoryService
    private val antiDupeService get() = plugin.serviceManager.antiDupeService

    private fun isGuarded(player: Player): Boolean =
        inventoryService.isSwitching(player.uniqueId) || antiDupeService.isFrozen(player)

    private fun guard(player: Player?, event: Cancellable, what: String) {
        if (player == null || !isGuarded(player)) return
        event.isCancelled = true
        Logging.debug { "Blocked $what by ${player.name}: inventory switch in progress or frozen" }
    }

    /**
     * Two drops are let through, because their item is in no snapshot and nowhere else:
     * - of a player who is leaving. The server drops what was on their cursor or in their crafting
     *   grid after the quit event, when their inventory has been read already;
     * - of an item their inventory has no room for: a closed window hands it over, and the server
     *   would lose what it cannot put back after a refused drop. (An item thrown from the inventory
     *   leaves its own room behind.)
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onDrop(event: PlayerDropItemEvent) {
        val player = event.player
        if (!isGuarded(player) || inventoryService.isLeaving(player)) return
        if (!LooseItems.fits(player, event.itemDrop.itemStack)) return
        guard(player, event, "item drop")
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onClick(event: InventoryClickEvent) = guard(event.whoClicked as? Player, event, "inventory click")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onDrag(event: InventoryDragEvent) = guard(event.whoClicked as? Player, event, "inventory drag")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onPickup(event: EntityPickupItemEvent) = guard(event.entity as? Player, event, "item pickup")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onSwapHands(event: PlayerSwapHandItemsEvent) = guard(event.player, event, "hand swap")

    @Suppress("DEPRECATION") // setCancelled denies both the block and the item use, which is what we want
    @EventHandler(priority = EventPriority.LOWEST)
    fun onInteract(event: PlayerInteractEvent) = guard(event.player, event, "interaction")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onInteractEntity(event: PlayerInteractEntityEvent) = guard(event.player, event, "entity interaction")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onConsume(event: PlayerItemConsumeEvent) = guard(event.player, event, "item consume")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onBlockPlace(event: BlockPlaceEvent) = guard(event.player, event, "block place")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onBucketEmpty(event: PlayerBucketEmptyEvent) = guard(event.player, event, "bucket use")

    @EventHandler(priority = EventPriority.LOWEST)
    fun onBucketFill(event: PlayerBucketFillEvent) = guard(event.player, event, "bucket use")

    /**
     * A death while a switch is in flight keeps the inventory and drops nothing.
     *
     * Once the switch has captured the player's inventory it saves exactly that to the old group.
     * Drops at that point would put the same items in the world as well (and the inventory the
     * switch applies to the dead player then comes back with them on respawn). Kept instead, the
     * items exist once: in the old group's saved record if the switch completes, on the player if
     * it is refused. A death while the switch is still queued is kept the same way, so whatever the
     * switch captures later is what the player had. Experience is kept for the same reason.
     *
     * HIGH: after most plugins changed the drops, before the death-restore marking (HIGHEST),
     * which leaves a kept inventory alone.
     */
    @EventHandler(priority = EventPriority.HIGH)
    fun onDeath(event: PlayerDeathEvent) {
        val player = event.entity
        if (!inventoryService.isSwitching(player.uniqueId)) return
        event.keepInventory = true
        event.drops.clear()
        event.keepLevel = true
        event.droppedExp = 0
        Logging.debug { "${player.name} died during an inventory switch: inventory and experience kept, nothing dropped" }
    }
}
