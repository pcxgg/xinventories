package sh.pcx.ashlar.inventories

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import sh.pcx.ashlar.inventories.internal.command.CommandManager
import sh.pcx.ashlar.inventories.internal.command.InventoriesCommand
import sh.pcx.ashlar.inventories.internal.command.InventoriesCommandGen
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.LegacyConfig
import sh.pcx.ashlar.inventories.internal.config.LegacyMessageFiles
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.config.settings.SettingsGen
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.hook.HookManager
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.ashlar.inventories.internal.listener.ListenerManager
import sh.pcx.ashlar.inventories.internal.platform.EntityDispatcher
import sh.pcx.ashlar.inventories.internal.platform.GlobalDispatcher
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.service.ServiceManager
import sh.pcx.ashlar.inventories.internal.upgrade.FolderTakeover
import sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.module.apiModules
import sh.pcx.ashlar.inventories.module.bStatsCharts
import sh.pcx.ashlar.inventories.module.coreModules
import sh.pcx.ashlar.inventories.module.listenerModules
import sh.pcx.ashlar.inventories.module.menuModules
import sh.pcx.mortar.bukkit.Boot
import sh.pcx.mortar.bukkit.BukkitBody
import sh.pcx.mortar.bukkit.lifecycle.Mortar
import sh.pcx.mortar.bukkit.teleport.TeleportResult
import sh.pcx.mortar.integrations.broker.BrokerService
import sh.pcx.mortar.kotlin.MortarCoroutines
import sh.pcx.mortar.kotlin.mortar
import sh.pcx.mortar.model.lang.Message
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Ashlar Inventories on Mortar. [enable] takes the old plugin's folder over, brings its files into
 * the layouts Mortar reads, and starts the modules in `module/`: one registration file per area, so
 * the work on two areas meets in no file. Until an area has moved, its module starts the classes
 * of 1.x, which get what they need through [PluginContext].
 */
class AshlarInventoriesBody : BukkitBody, PluginContext {

    private lateinit var boot: Boot

    /** Mortar, attached to this plugin. */
    lateinit var mortar: Mortar<Settings>
        private set

    /** Mortar's coroutines, for new code; the old services use this object's own [scope]. */
    lateinit var coroutines: MortarCoroutines<Settings>
        private set

    override lateinit var plugin: JavaPlugin
        private set
    override lateinit var scheduler: PlatformScheduler
        private set
    override lateinit var globalDispatcher: CoroutineDispatcher
        private set

    // Set by the core module as it starts; see module/CoreModule.kt.
    override lateinit var storageDispatcher: AsyncStorageDispatcher
        internal set
    override lateinit var configManager: ConfigManager
        internal set
    override lateinit var serviceManager: ServiceManager
        internal set
    override lateinit var listenerManager: ListenerManager
        internal set
    override lateinit var commandManager: CommandManager
        internal set
    override lateinit var guiManager: GUIManager
        internal set
    override lateinit var hookManager: HookManager
        internal set

    /** What this plugin and its siblings on the server ask each other (module/ApiModule.kt). */
    internal val broker: BrokerService<Settings> = BrokerService.create()

    internal val job = SupervisorJob()
    override val coroutineContext
        get() = job + globalDispatcher
    override val scope: CoroutineScope
        get() = this

    /** True while [reload] runs: it reloads the services itself, once, whatever changed. */
    @Volatile
    internal var reloading = false
        private set

    override fun enable(boot: Boot) {
        this.boot = boot
        plugin = boot.host()
        Logging.init(plugin.logger, false)
        ServerPlatform.logStartup()
        scheduler = PlatformScheduler.create(plugin)
        globalDispatcher = GlobalDispatcher(scheduler)

        // Before anything reads or writes the folder. A failure here stops the plugin.
        refuseBesideTheOldJar()
        val folder = plugin.dataFolder.toPath()
        FolderTakeover(folder, folder.resolveSibling(FolderTakeover.OLD_NAME), Logging::info).run()
        LegacyConfig.prepare(folder, Logging::warning)
        LegacyMessageFiles.convert(folder, Logging::info)

        mortar = boot.mortar(SettingsGen.SPEC) { c ->
            coroutines = c
            // The disable waits for every player's save and the hand-over of the network locks.
            stopDeadline(STOP_DEADLINE)
            messages(LangGen.BUNDLE)
            commands(InventoriesCommandGen.tree(InventoriesCommand(this@AshlarInventoriesBody)))
            metrics(BSTATS_ID, *bStatsCharts(this@AshlarInventoriesBody))
            coreModules(this@AshlarInventoriesBody)
            listenerModules(this@AshlarInventoriesBody)
            menuModules(this@AshlarInventoriesBody)
            apiModules(this@AshlarInventoriesBody)
        }
    }

    /** Two plugins that both save and load every inventory would overwrite each other's. */
    private fun refuseBesideTheOldJar() {
        check(plugin.server.pluginManager.getPlugin(FolderTakeover.OLD_NAME) == null) {
            "The old plugin (${FolderTakeover.OLD_NAME}) is installed as well. Remove its jar from plugins/ and start again; " +
                "leave the folder plugins/${FolderTakeover.OLD_NAME} there, it is taken over then."
        }
    }

    override fun disable() {
        if (::mortar.isInitialized) mortar.detach()
        job.cancel()
    }

    override fun dispatcherFor(entity: Entity): CoroutineDispatcher = EntityDispatcher(scheduler, entity)

    override fun driverLoader(feature: String): ClassLoader {
        try {
            boot.feature(feature).get(DRIVER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw IOException("the $feature driver could not be fetched: ${e.cause?.message ?: e.message}", e.cause ?: e)
        } catch (e: TimeoutException) {
            throw IOException(
                "the $feature driver did not arrive within $DRIVER_TIMEOUT_SECONDS s: can the server reach libs.pcx.sh? " +
                    "The bundled jar has the driver inside", e
            )
        }
        return AshlarInventoriesBody::class.java.classLoader
    }

    override fun teleport(player: Player, target: Location, nearestSafe: Boolean, cause: String): CompletableFuture<TeleportResult> {
        val request = mortar.teleports().to(player, target).cause(cause)
        return (if (nearestSafe) request.safe() else request).start()
    }

    override fun tell(player: Player, message: Message) = mortar.texts().send(player, message)

    override fun reload(): Boolean {
        Logging.info("Reloading the configuration...")
        val broken = configManager.brokenFiles()
        val read = if (broken) {
            // Reports what is broken, and changes nothing.
            configManager.reloadAll()
        } else {
            reloading = true
            // An old config.yml put back while the server runs is read as at a start.
            LegacyConfig.prepare(plugin.dataFolder.toPath(), Logging::warning)
            try {
                mortar.reloadNow()
            } finally {
                reloading = false
            }
            reloadServices()
        }
        if (read) Logging.info("Configuration reloaded.") else Logging.warning("Some configuration files could not be reloaded.")
        return read
    }

    /** Puts what the files say now into the services. Global thread. */
    internal fun reloadServices(): Boolean {
        val read = configManager.reloadAll()
        serviceManager.reload()
        return read
    }

    companion object {
        /** xInventories' plugin id on bStats, so the charts go on. */
        const val BSTATS_ID = 29163
        private const val DRIVER_TIMEOUT_SECONDS = 90L
        private val STOP_DEADLINE: Duration = Duration.ofSeconds(60)
    }
}
