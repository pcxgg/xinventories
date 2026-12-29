package sh.pcx.ashlar.inventories.internal.config.migrations

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.ConfigMigration
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Config version 1 to 2: removes settings that never did anything.
 *
 * - `economy.provider`: Vault was the only provider and the value was never read.
 * - `gui` (`theme`, `sounds.*`): read but never used by any menu. Not in the bundled config.
 */
object Migration_1_to_2 : ConfigMigration {
    override val fromVersion: Int = 1
    override val toVersion: Int = 2

    /** The keys this migration removes. */
    val removedKeys = listOf("economy.provider", "gui")

    override fun migrate(config: YamlConfiguration): YamlConfiguration {
        removedKeys.filter { config.contains(it) }.forEach { key ->
            config.set(key, null)
            Logging.info("config.yml: removed '$key', which had no effect")
        }
        return config
    }
}
