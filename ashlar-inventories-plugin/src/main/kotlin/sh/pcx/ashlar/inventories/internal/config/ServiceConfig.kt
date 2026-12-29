package sh.pcx.ashlar.inventories.internal.config

import org.bukkit.configuration.ConfigurationSection

/**
 * The `service` section of config.yml: what Ashlar Inventories asks the PCX service (api.pcx.sh) for.
 * Each part needs [enabled] as well as its own switch; the `*On` properties answer for both.
 * Immutable; any thread.
 *
 * @property enabled the master switch: off, the plugin never contacts the service
 * @property updates tell admins about a newer release
 * @property announcements show the plugin author's announcements to admins
 * @property compatibility warn when this Minecraft version needs a newer plugin version, or this
 *   plugin version is known to be unsafe
 * @property changelog `/ashinv changelog`
 * @property languages `/ashinv language download <code>`
 * @property reports `/ashinv report`: an error report the admin confirms before sending
 */
data class ServiceConfig(
    val enabled: Boolean = true,
    val updates: Boolean = true,
    val announcements: Boolean = true,
    val compatibility: Boolean = true,
    val changelog: Boolean = true,
    val languages: Boolean = true,
    val reports: Boolean = true
) {
    val updatesOn: Boolean get() = enabled && updates
    val announcementsOn: Boolean get() = enabled && announcements
    val compatibilityOn: Boolean get() = enabled && compatibility
    val changelogOn: Boolean get() = enabled && changelog
    val languagesOn: Boolean get() = enabled && languages
    val reportsOn: Boolean get() = enabled && reports

    /**
     * The switch to turn on for a part that is off: `service.enabled` first, then `service.<part>`
     * when [partSwitch] (that part's own switch) is off; null while both are on.
     */
    fun offSwitch(part: String, partSwitch: Boolean): String? = when {
        !enabled -> "service.enabled"
        !partSwitch -> "service.$part"
        else -> null
    }

    /** Whether the start-up check runs at all: something it fetches is wanted. */
    val checks: Boolean get() = updatesOn || announcementsOn || compatibilityOn

    /** Whether a part the check serves (updates, announcements, compatibility) is on here but was off in [previous]. */
    fun checkSwitchedOn(previous: ServiceConfig): Boolean =
        (updatesOn && !previous.updatesOn) ||
            (announcementsOn && !previous.announcementsOn) ||
            (compatibilityOn && !previous.compatibilityOn)

    companion object {
        /** Reads `service.*` from [config]; a missing key is on. */
        fun read(config: ConfigurationSection): ServiceConfig {
            val defaults = ServiceConfig()
            return ServiceConfig(
                enabled = config.getBoolean("service.enabled", defaults.enabled),
                updates = config.getBoolean("service.updates", defaults.updates),
                announcements = config.getBoolean("service.announcements", defaults.announcements),
                compatibility = config.getBoolean("service.compatibility", defaults.compatibility),
                changelog = config.getBoolean("service.changelog", defaults.changelog),
                languages = config.getBoolean("service.languages", defaults.languages),
                reports = config.getBoolean("service.reports", defaults.reports)
            )
        }
    }
}
