package sh.pcx.ashlar.inventories.internal.listener

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService.Pickup

/**
 * Marks the drops of a death that can be restored and keeps track of who picks them up (see
 * [sh.pcx.ashlar.inventories.internal.service.DeathRestoreService]). Every handler returns at once for
 * items without the mark.
 */
class DeathRestoreListener(private val plugin: PluginContext) : Listener {

    private val service get() = plugin.serviceManager.deathRestoreService

    /** After other plugins changed the drops (HIGHEST), before anything reads them (MONITOR). */
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDeath(event: PlayerDeathEvent) {
        if (event.keepInventory) return
        service.onDeath(event.entity, event.drops)
    }

    /** Blocks the pickup of a restored death's stack early, before other plugins act on it. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onEntityPickupCheck(event: EntityPickupItemEvent) {
        if (service.check(event.item.itemStack) != Pickup.BLOCKED) return
        event.isCancelled = true
        event.item.remove()
    }

    /**
     * Counts a pickup that goes ahead (nothing cancelled it) as claimed, and takes the mark off
     * the stack once the picker holds it: a player, or a mob whose equipment it ends up in.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onEntityPickup(event: EntityPickupItemEvent) {
        when (service.onPickup(event.item.itemStack)) {
            Pickup.UNMARKED -> Unit
            Pickup.BLOCKED -> {
                // Restored on another thread since the check above (Folia): the restore gave
                // this stack back already.
                event.isCancelled = true
                event.item.remove()
            }
            Pickup.ALLOWED -> {
                val entity = event.entity
                // The stack reaches the picker after this event; take the mark off then.
                plugin.scheduler.runForEntityLater(entity, 1, null) { service.unmarkHeldBy(entity) }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onHopperPickupCheck(event: InventoryPickupItemEvent) {
        if (service.check(event.item.itemStack) != Pickup.BLOCKED) return
        event.isCancelled = true
        event.item.remove()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onHopperPickup(event: InventoryPickupItemEvent) {
        when (service.onPickup(event.item.itemStack)) {
            Pickup.UNMARKED -> Unit
            Pickup.BLOCKED -> {
                event.isCancelled = true
                event.item.remove()
            }
            Pickup.ALLOWED -> {
                val location = event.item.location
                val inventory = event.inventory
                plugin.scheduler.runAt(location) { service.unmark(inventory) }
            }
        }
    }
}
