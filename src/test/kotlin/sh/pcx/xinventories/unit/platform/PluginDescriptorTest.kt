package sh.pcx.xinventories.unit.platform

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class PluginDescriptorTest {

    private val yaml = YamlConfiguration.loadConfiguration(File("src/main/resources/plugin.yml"))

    @Test
    fun `Folia loads the plugin`() {
        assertTrue(yaml.getBoolean("folia-supported"), "Folia refuses plugins without folia-supported: true")
    }

    @Test
    fun `the oldest supported API version is declared`() {
        assertEquals("1.20", yaml.getString("api-version"))
    }
}
