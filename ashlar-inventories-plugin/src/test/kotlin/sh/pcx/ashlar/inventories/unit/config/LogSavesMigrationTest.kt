package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.AuditConfig
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.config.MigrationResult
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.InputStreamReader
import java.util.logging.Logger

/**
 * Inventory saves and loads are not audited by default (`audit.log-saves: false`): the bundled
 * config, the default for a config without the key, and config version 3, which writes the key as
 * false into a config that never had it and keeps a value the owner wrote.
 */
@DisplayName("audit.log-saves is off by default")
class LogSavesMigrationTest {

    @TempDir
    lateinit var dataFolder: File

    private fun migrator(): ConfigMigrator {
        Logging.init(Logger.getLogger("LogSavesMigrationTest"), false)
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        return ConfigMigrator(plugin)
    }

    // Each migration backs the file up under its name and the second it ran: one name per call.
    private var files = 0

    private fun migrate(text: String): YamlConfiguration {
        val file = File(dataFolder, "config-${++files}.yml")
        file.writeText(text.trimIndent())
        val result = migrator().migrate(file)
        assertTrue(result is MigrationResult.Success, result.toString())
        return YamlConfiguration.loadConfiguration(file)
    }

    @Test
    fun `the bundled config has log-saves off and log-views off, at the current config version`() {
        val bundled = javaClass.classLoader.getResourceAsStream("config.yml")!!.use {
            YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8))
        }
        assertFalse(bundled.getBoolean("audit.log-saves", true))
        assertFalse(bundled.getBoolean("audit.log-views", true))
        assertTrue(bundled.getBoolean("audit.enabled", false))
        assertEquals(ConfigMigrator.CURRENT_VERSION, bundled.getInt("config-version"))
    }

    @Test
    fun `without the key, saves and loads are not audited`() {
        assertFalse(AuditConfig().logSaves)
        assertFalse(AuditConfig().logViews)
        assertTrue(AuditConfig().enabled)
    }

    @Test
    fun `a version 2 config that never had the key gets it written as false`() {
        val migrated = migrate(
            """
            audit:
              enabled: true
              retention-days: 14
            config-version: 2
            """
        )
        assertTrue(migrated.contains("audit.log-saves"))
        assertFalse(migrated.getBoolean("audit.log-saves", true))
        assertEquals(14, migrated.getInt("audit.retention-days"))
        assertEquals(ConfigMigrator.CURRENT_VERSION, migrated.getInt("config-version"))
    }

    @Test
    fun `a version 2 config without an audit section gets the key as false`() {
        val migrated = migrate("debug: true\nconfig-version: 2")
        assertFalse(migrated.getBoolean("audit.log-saves", true))
        assertTrue(migrated.getBoolean("debug"))
    }

    @Test
    fun `a value the owner wrote is kept`() {
        val on = migrate(
            """
            audit:
              log-saves: true
            config-version: 2
            """
        )
        assertTrue(on.getBoolean("audit.log-saves", false))

        val off = migrate(
            """
            audit:
              log-saves: false
            config-version: 2
            """
        )
        assertFalse(off.getBoolean("audit.log-saves", true))
        assertEquals(ConfigMigrator.CURRENT_VERSION, off.getInt("config-version"))
    }

    @Test
    fun `a version 1 config goes through every migration`() {
        val migrated = migrate(
            """
            economy:
              provider: VAULT
            config-version: 1
            """
        )
        assertFalse(migrated.contains("economy.provider"))
        assertFalse(migrated.getBoolean("audit.log-saves", true))
        assertEquals(ConfigMigrator.CURRENT_VERSION, migrated.getInt("config-version"))
    }
}
