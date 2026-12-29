package sh.pcx.ashlar.inventories.internal.listener

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import org.bukkit.event.HandlerList
import sh.pcx.ashlar.inventories.internal.platform.PlatformKind
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.sync.SwitchNotice

/**
 * Manages registration and unregistration of all event listeners.
 */
class ListenerManager(private val context: PluginContext) {

    private val listeners = mutableListOf<org.bukkit.event.Listener>()
    private var proxyHandoff: ProxyHandoffListener? = null
    private var watcher: WorldChangeWatcher? = null
    private var registered = false

    /**
     * Registers all event listeners.
     */
    fun registerAll() {
        if (registered) {
            Logging.warning("Listeners already registered")
            return
        }

        // Create listeners
        // Folia never fires PlayerChangedWorldEvent; WorldChangeWatcher stands in for it there.
        val watched = ServerPlatform.kind == PlatformKind.FOLIA
        val worldChange = WorldChangeListener(context, watched)
        val groupCheck = GroupCheckListener(context, watched)
        listeners.add(ConnectionListener(context))
        listeners.add(worldChange)
        listeners.add(GameModeListener(context))
        listeners.add(InventoryListener(context))
        listeners.add(InventoryLockListener(context))
        listeners.add(SwitchGuardListener(context))
        listeners.add(groupCheck)
        listeners.add(DeathRestoreListener(context))
        listeners.add(ServiceNoticeListener(context))

        if (watched) {
            watcher = WorldChangeWatcher({ context.scheduler }) { player, from, last ->
                worldChange.departed(player, last)
                worldChange.changedWorld(player, from)
                groupCheck.arrived(player)
            }.also { listeners.add(it) }
        }

        // Register with Bukkit
        listeners.forEach { listener ->
            context.plugin.server.pluginManager.registerEvents(listener, context.plugin)
        }
        // Players already online (a reload) are watched from the next tick.
        watcher?.let { w -> context.plugin.server.onlinePlayers.forEach { w.start(it) } }

        // Switch notices from the optional Velocity companion
        if (context.configManager.mainConfig.sync.proxyCompanion) {
            proxyHandoff = ProxyHandoffListener(context).also {
                context.plugin.server.messenger.registerIncomingPluginChannel(context.plugin, SwitchNotice.CHANNEL, it)
            }
            Logging.info("Listening for server switch notices from the Velocity companion")
        }

        registered = true
        Logging.debug { "Registered ${listeners.size} event listeners" }
    }

    /**
     * Unregisters all event listeners.
     */
    fun unregisterAll() {
        if (!registered) return

        // Only these: Mortar's own listeners stop with their modules.
        listeners.forEach { HandlerList.unregisterAll(it) }
        watcher?.stopAll()
        watcher = null
        proxyHandoff?.let {
            context.plugin.server.messenger.unregisterIncomingPluginChannel(context.plugin, SwitchNotice.CHANNEL, it)
        }
        proxyHandoff = null

        listeners.clear()
        registered = false
        Logging.debug { "Unregistered all event listeners" }
    }

    /**
     * Checks if listeners are registered.
     */
    fun isRegistered(): Boolean = registered
}
