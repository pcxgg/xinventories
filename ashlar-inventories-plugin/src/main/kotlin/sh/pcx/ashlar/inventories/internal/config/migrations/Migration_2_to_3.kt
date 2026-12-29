package sh.pcx.ashlar.inventories.internal.config.migrations

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.ConfigMigration
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Config version 2 to 3: `audit.log-saves` is off by default.
 *
 * Until 1.3.1 the setting did nothing; from 1.3.1 it logs every inventory save and load, which on a
 * busy server is most of the audit log. A config that never had the key gets it written as `false`,
 * so the file says what the plugin does. A value the owner wrote (true or false) is kept.
 */
object Migration_2_to_3 : ConfigMigration {
    override val fromVersion: Int = 2
    override val toVersion: Int = 3

    const val LOG_SAVES = "audit.log-saves"

    override fun migrate(config: YamlConfiguration): YamlConfiguration {
        if (!config.contains(LOG_SAVES)) {
            config.set(LOG_SAVES, false)
            Logging.info("config.yml: added '$LOG_SAVES: false' (inventory saves and loads are not audited by default)")
        }
        return config
    }
}
