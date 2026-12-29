package sh.pcx.ashlar.inventories.module

import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.hook.HookManager
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.StartupBanner
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.metrics.Chart
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.Service

/** The hooks into other plugins; the public API (ashlar-inventories-api) registers here too once it exists. */
internal fun Setup<Settings>.apiModules(body: AshlarInventoriesBody) {
    service(HooksModule(body))
}

/** PlaceholderAPI, Vault and LuckPerms. Starts last, so it also shows the start-up banner. */
internal class HooksModule(private val body: AshlarInventoriesBody) : Service<Settings> {
    override fun name(): String = "Hooks"
    override fun after(): Set<Class<out Service<*>>> = setOf(CoreModule::class.java, MenusModule::class.java)

    override fun start(ctx: Context<Settings>) {
        body.hookManager = HookManager(body).also { it.registerHooks() }
        StartupBanner.display(body)
        Logging.info("Ashlar Inventories enabled successfully!")
    }

    override fun stop(ctx: Context<Settings>): Drain {
        body.hookManager.unregisterHooks()
        return Drain.DONE
    }
}

/** The bStats charts of 1.x, under their old ids. */
internal fun bStatsCharts(body: AshlarInventoriesBody): Array<Chart> {
    fun switch(id: String, on: () -> Boolean) = Chart.SimplePie(id) { if (on()) "enabled" else "disabled" }
    val config = { body.configManager.mainConfig }
    return arrayOf(
        Chart.SimplePie("storage_type") { config().storage.type.name.lowercase() },
        Chart.SimplePie("group_count") {
            when (body.serviceManager.groupService.getAllGroups().size) {
                0, 1 -> "1"
                2, 3 -> "2-3"
                4, 5 -> "4-5"
                in 6..10 -> "6-10"
                else -> "10+"
            }
        },
        switch("sync_enabled") { config().sync.enabled },
        switch("economy_integration") { config().economy.enabled },
        switch("versioning_enabled") { config().versioning.enabled },
        switch("death_recovery_enabled") { config().deathRecovery.enabled }
    )
}
