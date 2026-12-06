package sh.pcx.xinventories.internal.listener

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.service.DeathRestoreService.Pickup

/**
 * Marks the drops of a death that can be restored and keeps track of who picks them up (see
 * [sh.pcx.xinventories.internal.service.DeathRestoreService]). Every handler returns at once for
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

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onEntityPickup(event: EntityPickupItemEvent) {
        when (service.onPickup(event.item.itemStack)) {
            Pickup.UNMARKED -> Unit
            Pickup.BLOCKED -> {
                event.isCancelled = true
                event.item.remove()
            }
            Pickup.ALLOWED -> {
                val player = event.entity as? Player ?: return
                // The stack goes into the inventory after this event; take the mark off then.
                plugin.scheduler.runForEntityLater(player, 1, null) { service.unmark(player.inventory) }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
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
