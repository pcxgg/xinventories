package sh.pcx.ashlar.inventories.module

import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.api.ApiEvents
import sh.pcx.ashlar.inventories.internal.api.AshlarInventoriesApiImpl
import sh.pcx.ashlar.inventories.internal.api.PublicReads
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.hook.HookManager
import sh.pcx.ashlar.inventories.internal.ops.InventoryOperationsImpl
import sh.pcx.ashlar.inventories.internal.ops.OperationWire
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.StartupBanner
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.metrics.Chart
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.Service

/** The hooks into other plugins, and what this one offers them. */
internal fun Setup<Settings>.apiModules(body: AshlarInventoriesBody) {
    service(HooksModule(body))
    service(PublicApiModule(body))
}

/**
 * The Java API (ashlar-inventories-api) and the broker's operations. Starts after everything else, so
 * whoever finds the API finds a running plugin, and stops first: the players' last saves still fire
 * their events, but nobody can start a switch any more.
 */
internal class PublicApiModule(private val body: AshlarInventoriesBody) : Service<Settings> {
    private val reads = PublicReads(body)
    private val events = ApiEvents()
    private val api = AshlarInventoriesApiImpl(body, reads, events)

    /** What the broker will be given: [OperationWire.verbs]. */
    val operations = InventoryOperationsImpl(body, reads)

    override fun name(): String = "API"
    override fun after(): Set<Class<out Service<*>>> = setOf(HooksModule::class.java)

    override fun start(ctx: Context<Settings>) {
        events.onGroupChange = operations::groupChanged
        events.register(body.plugin)
        api.register()
    }

    override fun stop(ctx: Context<Settings>): Drain {
        api.unregister()
        operations.stop()
        return Drain.DONE
    }

    override fun close(ctx: Context<Settings>) = events.unregister()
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
