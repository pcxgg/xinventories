package sh.pcx.ashlar.inventories.module

import org.bukkit.event.HandlerList
import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.Service

/** The plugin's menus and the questions between them, shown by Mortar. */
internal fun Setup<Settings>.menuModules(body: AshlarInventoriesBody) {
    service(MenusModule(body))
}

internal class MenusModule(private val body: AshlarInventoriesBody) : Service<Settings> {
    override fun name(): String = "Admin menus"
    override fun after(): Set<Class<out Service<*>>> = setOf(CoreModule::class.java, ListenersModule::class.java)

    override fun start(ctx: Context<Settings>) {
        body.guiManager = GUIManager(body) { body.mortar.menus() }
        body.plugin.server.pluginManager.registerEvents(body.guiManager.editors, body.plugin)
    }

    /** Mortar closes the menus that are still open; the editors are the plugin's own. */
    override fun stop(ctx: Context<Settings>): Drain {
        body.guiManager.editors.stop()
        HandlerList.unregisterAll(body.guiManager.editors)
        return Drain.DONE
    }
}
