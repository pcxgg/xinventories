package sh.pcx.ashlar.inventories.unit.config

import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import java.io.InputStreamReader

/**
 * The shipped translations (messages_<code>.yml) against messages.yml: the same keys, the same
 * placeholders and colour tags, text MiniMessage can parse, and the machine-drafted notice.
 */
@DisplayName("Shipped translations")
class TranslationFilesTest {

    private fun resource(name: String): YamlConfiguration {
        val stream = javaClass.classLoader.getResourceAsStream(name) ?: error("$name is not in the jar")
        return InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
    }

    private fun messages(yaml: YamlConfiguration): Map<String, String> =
        yaml.getConfigurationSection("messages")!!.getKeys(false).associateWith { yaml.getString("messages.$it")!! }

    private val english = messages(resource("messages.yml"))

    private fun placeholders(text: String) = Regex("\\{([a-z_]+)}").findAll(text).map { it.value }.sorted().toList()
    private fun tags(text: String) = Regex("<(/?[a-z_]+)(?::[^>]*)?>").findAll(text).map { it.groupValues[1] }.sorted().toList()

    @Test
    fun `messages_yml and the built-in defaults list the same keys and placeholders`() {
        val defaults = MessagesConfig.defaultMessages()
        assertEquals(english.keys.sorted(), defaults.keys.sorted())
        english.forEach { (key, text) -> assertEquals(placeholders(text), placeholders(defaults.getValue(key)), key) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["de", "es", "fr"])
    fun `a translation has every key with the same placeholders and tags`(code: String) {
        val file = resource("messages_$code.yml")
        val translated = messages(file)
        assertEquals(english.keys.sorted(), translated.keys.sorted(), "keys of messages_$code.yml")
        translated.forEach { (key, text) ->
            val original = english.getValue(key)
            assertEquals(placeholders(original), placeholders(text), "placeholders of $key in messages_$code.yml")
            assertEquals(tags(original), tags(text), "tags of $key in messages_$code.yml")
            MiniMessage.miniMessage().deserialize(text)
        }
        assertTrue(file.getString("prefix")!!.isNotBlank())
    }

    @ParameterizedTest
    @ValueSource(strings = ["de", "es", "fr"])
    fun `a machine-drafted translation says so`(code: String) {
        val stream = javaClass.classLoader.getResourceAsStream("messages_$code.yml")!!
        val header = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.lineSequence().take(10).joinToString("\n")
        assertTrue(header.contains("MACHINE-DRAFTED"), "messages_$code.yml must say it was machine-drafted")
    }

    @ParameterizedTest
    @ValueSource(strings = ["messages.yml", "messages_de.yml", "messages_es.yml", "messages_fr.yml"])
    fun `menu text has no ASCII rules around a heading`(file: String) {
        // "--- Confiscation Info ---" and "------- Search Result -------" read as leftovers in a
        // tooltip; a heading is a word in a quiet colour.
        val ruled = messages(resource(file)).filter { (key, text) ->
            key.startsWith("gui-") && Regex("-{3,}").containsMatchIn(text)
        }
        assertTrue(ruled.isEmpty(), "$file: $ruled")
    }
}
