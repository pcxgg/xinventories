package sh.pcx.ashlar.inventories.internal.listener

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerTeleportEvent
import sh.pcx.ashlar.inventories.PluginContext

/**
 * Feeds player movement to [sh.pcx.ashlar.inventories.internal.service.GroupCheckService] for groups
 * bound to WorldGuard regions. Moves within one block are ignored, and with no region group the
 * service returns at once. World changes are left to WorldChangeListener, whose switch already
 * takes the player's regions in the new world into account.
 */
class GroupCheckListener(
    private val plugin: PluginContext,
    /** Folia: world changes come from [WorldChangeWatcher] through [arrived], not the event. */
    private val watched: Boolean = false
) : Listener {

    private val checks get() = plugin.serviceManager.groupCheckService

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        val from = event.from
        val to = event.to ?: return
        if (from.world != to.world) return
        if (from.blockX == to.blockX && from.blockY == to.blockY && from.blockZ == to.blockZ) return
        checks.onMoved(event.player, to)
    }

    /** Teleports within a world (another world is a world change). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) {
        val to = event.to ?: return
        if (event.from.world != to.world) return
        checks.onMoved(event.player, to)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) = checks.onArrived(event.player)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onWorldChange(event: PlayerChangedWorldEvent) {
        if (!watched) arrived(event.player)
    }

    /** [player] arrived in another world. */
    fun arrived(player: Player) = checks.onArrived(player)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) = checks.forget(event.player.uniqueId)
}
