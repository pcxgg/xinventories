package sh.pcx.ashlar.inventories.module

import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.Service

/** The menus of 1.x, until they are Mortar menus. */
internal fun Setup<Settings>.menuModules(body: AshlarInventoriesBody) {
    service(MenusModule(body))
}

internal class MenusModule(private val body: AshlarInventoriesBody) : Service<Settings> {
    override fun name(): String = "Admin menus"
    override fun after(): Set<Class<out Service<*>>> = setOf(CoreModule::class.java, ListenersModule::class.java)

    override fun start(ctx: Context<Settings>) {
        body.guiManager = GUIManager(body).also { it.initialize() }
    }

    override fun stop(ctx: Context<Settings>): Drain {
        body.guiManager.shutdown()
        return Drain.DONE
    }
}
