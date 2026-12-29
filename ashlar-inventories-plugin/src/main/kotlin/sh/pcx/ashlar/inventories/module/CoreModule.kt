package sh.pcx.ashlar.inventories.module

import kotlinx.coroutines.runBlocking
import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.command.CommandManager
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.service.ServiceManager
import sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.bukkit.lifecycle.Mortar
import sh.pcx.mortar.bukkit.lifecycle.Setup
import sh.pcx.mortar.core.lifecycle.Context
import sh.pcx.mortar.core.lifecycle.Drain
import sh.pcx.mortar.core.lifecycle.ReloadReport
import sh.pcx.mortar.core.lifecycle.Service
import sh.pcx.mortar.core.lifecycle.SettingsDiff

/** The configuration and the services of 1.x (storage, inventories, groups, and the rest). */
internal fun Setup<Settings>.coreModules(body: AshlarInventoriesBody) {
    service(CoreModule(body))
}

/**
 * [ConfigManager] and [ServiceManager] as one module, started before every other and stopped after
 * them: its stop saves every player and hands their network locks over while storage is still
 * open. A slice takes its services out of [ServiceManager] into modules of their own.
 */
internal class CoreModule(private val body: AshlarInventoriesBody) : Service<Settings> {

    override fun name(): String = "Inventories"

    override fun start(ctx: Context<Settings>) {
        val mortar = Mortar.of(ctx)
        val config = ConfigManager(body, mortar.config(), { mortar.texts().languages() })
        body.configManager = config
        config.loadAll()
        // Nothing may run on defaults: they would open the wrong storage or merge every group.
        // Mortar then keeps the plugin enabled but not running, and says why.
        check(config.usable) { config.problems.joinToString("; ").ifEmpty { "config.yml or groups.yml cannot be read" } }
        body.storageDispatcher = AsyncStorageDispatcher(config.mainConfig.performance.threadPoolSize)
        body.serviceManager = ServiceManager(body, body)
        runBlocking { body.serviceManager.initialize() }
        body.commandManager = CommandManager(body).also { it.initialize() }
    }

    /** `/ashinv mortar config` changed a setting; [AshlarInventoriesBody.reload] does this itself. */
    override fun apply(diff: SettingsDiff<Settings>, report: ReloadReport) {
        if (body.reloading) return
        body.scheduler.runGlobal {
            body.reloadServices()
            body.configManager.problems.forEach { Logging.warning(it) }
        }
    }

    override fun stop(ctx: Context<Settings>): Drain {
        // Work that was waiting for the main thread when the server began to stop (a switch or a
        // save in flight, holding the player's guard) runs now: the server will not run it any
        // more, and the saves below would wait for that guard for ever. Scheduling stops with the
        // plugin, so what it does next runs in place.
        val ran = body.scheduler.runPendingNow()
        if (ran > 0) Logging.info("Ran $ran task(s) that were waiting for the main thread when the server began to stop")
        runBlocking {
            try {
                // What is in flight finishes, the online players are saved, every network lock is
                // handed over, and only then are Redis and storage closed.
                body.serviceManager.stop(body.plugin.server.onlinePlayers)
            } catch (e: Exception) {
                Logging.error("Error during shutdown", e)
            }
        }
        return Drain.DONE
    }

    override fun close(ctx: Context<Settings>) {
        body.commandManager.shutdown()
        body.job.cancel()
        body.scheduler.cancelAll()
        body.storageDispatcher.shutdown()
    }
}
