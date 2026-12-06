package sh.pcx.xinventories.internal.listener

import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.util.Logging
import org.bukkit.event.HandlerList
import sh.pcx.xinventories.internal.sync.SwitchNotice

/**
 * Manages registration and unregistration of all event listeners.
 */
class ListenerManager(private val context: PluginContext) {

    private val listeners = mutableListOf<org.bukkit.event.Listener>()
    private var proxyHandoff: ProxyHandoffListener? = null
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
        listeners.add(ConnectionListener(context))
        listeners.add(WorldChangeListener(context))
        listeners.add(GameModeListener(context))
        listeners.add(InventoryListener(context))
        listeners.add(InventoryLockListener(context))
        listeners.add(SwitchGuardListener(context))
        listeners.add(GroupCheckListener(context))
        listeners.add(DeathRestoreListener(context))

        // Register with Bukkit
        listeners.forEach { listener ->
            context.plugin.server.pluginManager.registerEvents(listener, context.plugin)
        }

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

        // Unregister all handlers for this plugin
        HandlerList.unregisterAll(context.plugin)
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
