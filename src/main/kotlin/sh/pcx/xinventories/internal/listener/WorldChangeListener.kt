package sh.pcx.xinventories.internal.listener

import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.util.Logging
import kotlinx.coroutines.launch
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerPortalEvent
import org.bukkit.event.player.PlayerTeleportEvent

/**
 * Handles world change events for inventory switching.
 */
class WorldChangeListener(private val plugin: PluginContext) : Listener {

    private val inventoryService get() = plugin.serviceManager.inventoryService

    /**
     * Handles world change after teleportation completes.
     *
     * The switch starts here, within the event: the coroutine runs on the player's dispatcher,
     * which runs it in place up to its first suspension (the event fires on the thread that owns
     * the player: the main thread, or on Folia the player's region after a cross-region teleport),
     * so the player is marked as switching (see PlayerSwitchGuard) before any further tick can let
     * them drop or move items. Starting it a tick later left that tick open.
     * (`performance.save-delay-ticks` is no longer used for this.)
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onWorldChange(event: PlayerChangedWorldEvent) {
        val player = event.player
        val fromWorld = event.from.name
        val toWorld = player.world.name

        // Same world (shouldn't happen, but check anyway)
        if (fromWorld == toWorld) return

        Logging.debug { "Player ${player.name} changed world: $fromWorld -> $toWorld" }

        plugin.launch(plugin.dispatcherFor(player)) {
            try {
                inventoryService.handleWorldChange(player, fromWorld, toWorld)
            } catch (e: Exception) {
                Logging.error("Failed to handle world change for ${player.name}", e)
            }
        }
    }

    /**
     * Notes where the player was before a teleport to another world: when the world change is
     * handled they are already in the new world, and this is their last location in the group they
     * left (save-location).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) = recordDeparture(event)

    /** Portals fire their own event (their own handler list), not PlayerTeleportEvent's. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPortal(event: PlayerPortalEvent) = recordDeparture(event)

    private fun recordDeparture(event: PlayerTeleportEvent) {
        val from = event.from
        val to = event.to ?: return
        if (from.world == null || from.world == to.world) return
        Logging.debug { "Player ${event.player.name} teleporting from ${from.world?.name} to ${to.world?.name}" }
        inventoryService.recordDeparture(event.player, from)
    }
}
