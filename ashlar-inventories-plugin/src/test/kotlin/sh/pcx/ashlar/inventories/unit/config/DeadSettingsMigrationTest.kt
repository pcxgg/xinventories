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
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.config.MigrationResult
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.util.logging.Logger

/** Config version 2 drops `economy.provider` and `gui`, which never did anything. */
@DisplayName("Migration 1 -> 2: settings without effect")
class DeadSettingsMigrationTest {

    @TempDir
    lateinit var dataFolder: File

    private fun migrator(): ConfigMigrator {
        Logging.init(Logger.getLogger("DeadSettingsMigrationTest"), false)
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        return ConfigMigrator(plugin)
    }

    @Test
    fun `a version 1 config loses the dead keys and keeps the rest`() {
        val file = File(dataFolder, "config.yml")
        file.writeText(
            """
            economy:
              enabled: true
              provider: VAULT
              separate-by-group: false
            gui:
              theme: DARK
              sounds:
                click: UI_BUTTON_CLICK
            debug: true
            config-version: 1
            """.trimIndent()
        )

        val result = migrator().migrate(file)

        assertTrue(result is MigrationResult.Success && result.migrationsApplied == ConfigMigrator.CURRENT_VERSION - 1, result.toString())
        val migrated = YamlConfiguration.loadConfiguration(file)
        assertFalse(migrated.contains("economy.provider"))
        assertFalse(migrated.contains("gui"))
        assertTrue(migrated.getBoolean("economy.enabled"))
        assertFalse(migrated.getBoolean("economy.separate-by-group"))
        assertTrue(migrated.getBoolean("debug"))
        assertEquals(ConfigMigrator.CURRENT_VERSION, migrated.getInt("config-version"))
    }
}
