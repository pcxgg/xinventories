package sh.pcx.ashlar.inventories.internal.listener

import kotlinx.coroutines.launch
import org.bukkit.entity.Player
import org.bukkit.plugin.messaging.PluginMessageListener
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.sync.SwitchNotice
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Receives the switch notices of the optional Velocity companion (`sync.proxy-companion: true`).
 *
 * - LEAVING (on the server being left): the player's inventory is saved and written to storage
 *   right away, before the proxy moves them. The quit still saves and hands over as usual; this
 *   only means a crash between the switch and the quit loses less.
 * - ARRIVED (on the new server): logged; with network sync off, an error says that switching
 *   servers on a shared database without sync lets servers overwrite each other's saves.
 *
 * Neither changes what is loaded, so a faked notice (the companion drops players' messages on the
 * channel; without it, a client could send one) can at most cause one extra save per second.
 */
class ProxyHandoffListener(private val plugin: PluginContext) : PluginMessageListener {

    private val lastEarlySave = ConcurrentHashMap<UUID, Long>()
    private val warnedSyncOff = AtomicBoolean(false)

    override fun onPluginMessageReceived(channel: String, player: Player, message: ByteArray) {
        if (channel != SwitchNotice.CHANNEL) return
        val notice = SwitchNotice.decode(message)
        if (notice == null || notice.player != player.uniqueId) {
            Logging.debug { "Ignoring a malformed switch notice for ${player.name}" }
            return
        }
        when (notice.type) {
            SwitchNotice.Type.LEAVING -> onLeaving(player, notice)
            SwitchNotice.Type.ARRIVED -> onArrived(player, notice)
        }
    }

    private fun onLeaving(player: Player, notice: SwitchNotice) {
        val now = System.currentTimeMillis()
        val last = lastEarlySave.put(player.uniqueId, now)
        if (last != null && now - last < MIN_EARLY_SAVE_INTERVAL_MILLIS) return
        lastEarlySave.keys.removeIf { plugin.plugin.server.getPlayer(it) == null }

        Logging.debug { "${player.name} is leaving for ${notice.to}; saving them now" }
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            try {
                plugin.serviceManager.inventoryService.saveForHandoff(player)
            } catch (e: Exception) {
                Logging.error("Early save of ${player.name} before their server switch failed", e)
            }
        }
    }

    private fun onArrived(player: Player, notice: SwitchNotice) {
        Logging.debug { "${player.name} arrived from ${notice.from ?: "outside the network"}" }
        val sync = plugin.serviceManager.syncService
        if (notice.from != null && (sync == null || !sync.isEnabled) && warnedSyncOff.compareAndSet(false, true)) {
            Logging.severe(
                "Players switch servers through the proxy (${player.name} came from ${notice.from}) but network " +
                    "sync is off here. If the servers share a database, each can overwrite the others' saves; " +
                    "enable sync (REDIS) on every server."
            )
        }
    }

    private companion object {
        const val MIN_EARLY_SAVE_INTERVAL_MILLIS = 1_000L
    }
}
