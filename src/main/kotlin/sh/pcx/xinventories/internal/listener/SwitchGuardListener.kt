package sh.pcx.xinventories.internal.listener

import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.util.Logging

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

    @EventHandler(priority = EventPriority.LOWEST)
    fun onDrop(event: PlayerDropItemEvent) = guard(event.player, event, "item drop")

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
}
