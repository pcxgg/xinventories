package sh.pcx.ashlar.inventories.module

import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.listener.ListenerManager
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.Service

/** The event listeners of 1.x: joins, quits, world and gamemode changes, menus' and locks' guards. */
internal fun Setup<Settings>.listenerModules(body: AshlarInventoriesBody) {
    service(ListenersModule(body))
}

internal class ListenersModule(private val body: AshlarInventoriesBody) : Service<Settings> {
    override fun name(): String = "Listeners"
    override fun after(): Set<Class<out Service<*>>> = setOf(CoreModule::class.java)

    override fun start(ctx: Context<Settings>) {
        body.listenerManager = ListenerManager(body).also { it.registerAll() }
    }

    override fun stop(ctx: Context<Settings>): Drain {
        body.listenerManager.unregisterAll()
        return Drain.DONE
    }
}
