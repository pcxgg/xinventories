package sh.pcx.ashlar.inventories.internal.listener

import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceNotices

/**
 * Tells admins on join what the PCX service said at the last check: a newer release, the
 * announcements, and the compatibility and unsafe-version warnings (see [ServiceNotices]). Only
 * players with [PERMISSION] are told, and each part only while its switch under `service:` is on.
 * Runs on the joining player's thread and only reads the last answer; it never goes to the
 * network.
 */
class ServiceNoticeListener(private val plugin: PluginContext) : Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        if (!player.hasPermission(PERMISSION)) return
        val services = plugin.serviceManager
        val messages = services.messageService
        for (notice in services.pcxService.notices.forJoin(player.uniqueId)) {
            val placeholders = notice.placeholders.map { (key, value) -> key to value }.toTypedArray()
            messages.send(player, notice.key, *placeholders)
        }
    }

    companion object {
        const val PERMISSION = "ashlar.inventories.notify"
    }
}
