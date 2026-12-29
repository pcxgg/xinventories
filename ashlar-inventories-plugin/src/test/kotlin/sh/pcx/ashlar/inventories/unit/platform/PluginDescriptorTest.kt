package sh.pcx.ashlar.inventories.unit.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.pcx.mortar.testkit.BodyHarness
import java.io.File

/** What no other test checks: the author everywhere it is named. */
class PluginDescriptorTest {

    private val yaml = YamlConfiguration.loadConfiguration(File(System.getProperty(BodyHarness.DESCRIPTOR_PROPERTY)))

    @Test
    fun `the author is Supatuck in plugin yml, the Velocity descriptor and the licence`() {
        assertEquals(listOf("Supatuck"), yaml.getStringList("authors"))

        val velocity = Json.parseToJsonElement(File("../velocity-companion/src/main/resources/velocity-plugin.json").readText())
        assertEquals(listOf("Supatuck"), velocity.jsonObject.getValue("authors").jsonArray.map { it.jsonPrimitive.content })

        assertTrue(
            File("../LICENSE").readLines().any { it.matches(Regex("""Copyright \(c\) \d{4} Supatuck""")) },
            "LICENSE names Supatuck as the copyright holder"
        )
    }
}
