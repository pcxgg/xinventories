package sh.pcx.ashlar.inventories.internal.listener

import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Notices world changes on servers that do not fire PlayerChangedWorldEvent.
 *
 * Folia never fires it: Folia 26.3 (build 30) has no call site for the event, and its vanilla
 * `/tp` into another dimension fires no PlayerTeleportEvent either (seen in the Folia smoke run).
 * So on Folia this looks at every online player's world once a tick, on the player's own thread
 * (an entity task, which follows the player across regions and worlds), and reports a change to
 * [onChange] with the world they left and the last location seen in it. That is one tick after the
 * move at most; Paper fires its event after the move as well.
 */
class WorldChangeWatcher(
    private val scheduler: () -> PlatformScheduler,
    private val onChange: (player: Player, from: World, lastLocation: Location) -> Unit
) : Listener {

    private class Watch {
        @Volatile var world: World? = null
        @Volatile var location: Location? = null
        @Volatile var handle: TaskHandle? = null
        @Volatile var stopped = false
    }

    private val watches = ConcurrentHashMap<UUID, Watch>()

    /** Number of players being watched (for tests and debug output). */
    val watching: Int get() = watches.size

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) = start(event.player, onOwnThread = true)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) = stop(event.player.uniqueId)

    /**
     * Starts watching [player]. [onOwnThread] says the caller runs on the player's thread (their
     * join event), so their world is read now; otherwise (players already online when the plugin
     * enables) it is read on the first check.
     */
    fun start(player: Player, onOwnThread: Boolean = false) {
        val watch = Watch()
        if (onOwnThread) {
            watch.world = player.world
            watch.location = player.location
        }
        watches.put(player.uniqueId, watch)?.let { cancel(it) }
        schedule(player, watch)
    }

    fun stop(uuid: UUID) {
        watches.remove(uuid)?.let { cancel(it) }
    }

    fun stopAll() {
        watches.keys.toList().forEach(::stop)
    }

    private fun cancel(watch: Watch) {
        watch.stopped = true
        watch.handle?.cancel()
    }

    private fun schedule(player: Player, watch: Watch) {
        if (watch.stopped) return
        watch.handle = scheduler().runForEntityLater(player, 1L, { watches.remove(player.uniqueId, watch) }) {
            if (watch.stopped) return@runForEntityLater
            try {
                check(player, watch)
            } catch (e: Exception) {
                Logging.error("World change check failed for ${player.name}", e)
            }
            schedule(player, watch)
        }
    }

    private fun check(player: Player, watch: Watch) {
        val world = player.world
        val here = player.location
        val from = watch.world
        val last = watch.location
        watch.world = world
        watch.location = here
        if (from == null || last == null || from.uid == world.uid) return
        Logging.debug { "Player ${player.name} changed world (watched): ${from.name} -> ${world.name}" }
        onChange(player, from, last)
    }
}
