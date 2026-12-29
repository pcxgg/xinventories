package sh.pcx.ashlar.inventories.internal.listener

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.launch
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerPortalEvent
import org.bukkit.event.player.PlayerTeleportEvent

/**
 * Handles world change events for inventory switching.
 *
 * With [watched] set (Folia, which never fires PlayerChangedWorldEvent) the event is ignored and
 * [WorldChangeWatcher] calls [departed] and [changedWorld] instead.
 */
class WorldChangeListener(
    private val plugin: PluginContext,
    private val watched: Boolean = false
) : Listener {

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
        if (watched) return
        changedWorld(event.player, event.from)
    }

    /** Starts the switch for [player], who just left [from]; on their own thread. */
    fun changedWorld(player: Player, from: World) {
        val fromWorld = from.name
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
        departed(event.player, from)
    }

    /** Notes [from] as [player]'s last location before they left its world (save-location). */
    fun departed(player: Player, from: Location) = inventoryService.recordDeparture(player, from)
}
