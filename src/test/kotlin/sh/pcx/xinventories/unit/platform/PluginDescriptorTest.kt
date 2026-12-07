package sh.pcx.xinventories.unit.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    @Test
    fun `the author is Supatuck in plugin yml, the Velocity descriptor and the licence`() {
        assertEquals("Supatuck", yaml.getString("author"))

        val velocity = Json.parseToJsonElement(File("velocity-companion/src/main/resources/velocity-plugin.json").readText())
        assertEquals(listOf("Supatuck"), velocity.jsonObject.getValue("authors").jsonArray.map { it.jsonPrimitive.content })

        assertTrue(
            File("LICENSE").readLines().any { it.matches(Regex("""Copyright \(c\) \d{4} Supatuck""")) },
            "LICENSE names Supatuck as the copyright holder"
        )
    }
}
