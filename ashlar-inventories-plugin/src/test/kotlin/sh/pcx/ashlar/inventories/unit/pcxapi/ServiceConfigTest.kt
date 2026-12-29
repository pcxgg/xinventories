package sh.pcx.ashlar.inventories.unit.pcxapi

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import java.io.File

/** The `service:` section of config.yml. */
@DisplayName("service settings")
class ServiceConfigTest {

    private fun read(yaml: String) = ServiceConfig.read(YamlConfiguration().apply { loadFromString(yaml) })

    @Test
    fun `the bundled config has every switch, all on`() {
        val yaml = YamlConfiguration.loadConfiguration(File("src/main/resources/config.yml"))
        assertEquals(
            setOf("enabled", "updates", "announcements", "compatibility", "changelog", "languages", "reports"),
            yaml.getConfigurationSection("service")!!.getKeys(false)
        )
        assertEquals(ServiceConfig(), ServiceConfig.read(yaml))
    }

    @Test
    fun `a config without the section, from before 1_3_0, has everything on`() {
        val settings = read("debug: false\n")
        assertEquals(ServiceConfig(), settings)
        assertTrue(settings.checks && settings.changelogOn && settings.languagesOn && settings.reportsOn)
    }

    @Test
    fun `each part also needs the master switch`() {
        val off = read("service:\n  enabled: false\n")
        assertFalse(off.updatesOn || off.announcementsOn || off.compatibilityOn || off.changelogOn || off.languagesOn || off.reportsOn)
        assertFalse(off.checks, "the start-up check does not run")
    }

    @Test
    fun `the start-up check runs while any part that needs it is on`() {
        assertTrue(read("service:\n  updates: false\n  announcements: false\n").checks)
        assertFalse(read("service:\n  updates: false\n  announcements: false\n  compatibility: false\n").checks)
        val commandsOnly = read("service:\n  updates: false\n  announcements: false\n  compatibility: false\n")
        assertTrue(commandsOnly.changelogOn && commandsOnly.languagesOn && commandsOnly.reportsOn)
    }
}
