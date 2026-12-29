package sh.pcx.ashlar.inventories.internal.pcxapi

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Ashlar Inventories' side of the PCX service (api.pcx.sh), held together: the [client], what its
 * answers mean for admins ([notices]) and the last error for `/ashinv report` ([reports]).
 *
 * [start] asks the service once (off the main thread) and again every six hours, unless every
 * part that needs the answer is switched off under `service:`. [applySettings] after /ashinv reload
 * starts or stops the six-hourly check to match the switches and asks at once when a part was
 * switched on. Nothing waits for an answer, nothing is disabled or changed because of one, and an
 * unreachable service changes nothing. [stop] on disable.
 */
class PcxService(private val plugin: PluginContext, baseUrl: String = ServiceClient.configuredUrl()) {

    @Suppress("DEPRECATION")
    private val version: String = plugin.plugin.description.version

    val client = ServiceClient(baseUrl, version)

    /**
     * The server's Minecraft version (`26.3`). Paper 26.x reports `26.3.build.273-stable` as its
     * Bukkit version, so the platform's own answer comes first (Paper: getMinecraftVersion).
     */
    val minecraftVersion: String = minecraftVersion(plugin)

    val notices = ServiceNotices({ settings }, version, minecraftVersion, plugin.plugin.dataFolder)

    val reports = ErrorReports(plugin.plugin.dataFolder)

    /** The `service:` settings in force. Read on every use, so /ashinv reload applies at once. */
    val settings: ServiceConfig get() = plugin.configManager.mainConfig.service

    @Volatile
    private var stopping = false
    private var timer: TaskHandle? = null

    /** The switches last put in force by [applySettings]; null before [start]. */
    private var applied: ServiceConfig? = null

    /** Remembers the plugin's errors for /ashinv report, asks the service, and every six hours again. */
    fun start() {
        // Remembers the last error for /ashinv report; sends nothing.
        plugin.plugin.logger.addHandler(reports.handler())
        applySettings()
    }

    /**
     * Puts the `service:` switches in force, at start and after /ashinv reload: the six-hourly check
     * runs while a part that needs it is on and is stopped otherwise, and the service is asked at
     * once when such a part is on for the first time or was just switched on.
     */
    @Synchronized
    fun applySettings() {
        if (stopping) return
        val now = settings
        val before = applied
        applied = now
        if (!now.checks) {
            timer?.cancel()
            timer = null
            return
        }
        if (timer == null) timer = plugin.scheduler.runGlobalTimer(CHECK_TICKS, CHECK_TICKS) { askService() }
        if (before == null || now.checkSwitchedOn(before)) askService()
    }

    /**
     * Asks the PCX service what is new for Ashlar Inventories, unless `service:` switches every part
     * that needs it off. Off the main thread; the answer is logged by [ServiceNotices] and kept
     * for admins who join.
     */
    fun askService() {
        if (stopping || !settings.checks) return
        plugin.scheduler.runAsync {
            client.fetch().thenAccept { answer ->
                if (answer != null && !stopping) {
                    try {
                        notices.handle(answer)
                    } catch (e: RuntimeException) {
                        Logging.debug { "PCX service: the answer could not be shown: $e" }
                    }
                }
            }
        }
    }

    /** What a report says about this server. */
    fun environment(): ErrorReports.Environment = ErrorReports.Environment(
        ServiceClient.PLUGIN_ID,
        version,
        "${ServerPlatform.kind.displayName} ${plugin.plugin.server.version}",
        minecraftVersion,
        System.getProperty("java.version", "unknown")
    )

    /** Stops the timer and the HTTP client and forgets the error handler. */
    fun stop() {
        stopping = true
        synchronized(this) {
            timer?.cancel()
            timer = null
        }
        client.close()
        plugin.plugin.logger.removeHandler(reports.handler())
    }

    companion object {
        /** The platform's Minecraft version, or Bukkit's version without its suffix when that fails. */
        fun minecraftVersion(plugin: PluginContext): String =
            runCatching { ServerPlatform.bridge.minecraftVersion() }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: Versions.minecraftOf(plugin.plugin.server.bukkitVersion)

        /** How often the PCX service is asked again after start-up: every six hours, in ticks. */
        const val CHECK_TICKS = 6 * 60 * 60 * 20L
    }
}
