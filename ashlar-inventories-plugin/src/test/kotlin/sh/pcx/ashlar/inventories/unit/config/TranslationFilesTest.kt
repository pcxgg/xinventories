package sh.pcx.ashlar.inventories.unit.config

import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import java.io.InputStreamReader

/**
 * The shipped translations (lang/<code>.yml) against [sh.pcx.ashlar.inventories.internal.lang.Lang]: the same keys, the same
 * placeholders and colour tags, text MiniMessage can parse, and the machine-drafted notice.
 */
@DisplayName("Shipped translations")
class TranslationFilesTest {

    private fun resource(name: String): YamlConfiguration {
        val stream = javaClass.classLoader.getResourceAsStream(name) ?: error("$name is not in the jar")
        return InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
    }

    private fun messages(yaml: YamlConfiguration): Map<String, String> =
        yaml.getKeys(false).filter { it != "prefix" && it != "mortar" }.associateWith { yaml.getString(it)!! }

    private val english = LangGen.BUNDLE.bundleSpec().index().messages()
        .filterKeys { !it.startsWith("mortar.") }.mapValues { it.value.text() }

    private fun placeholders(text: String) = Regex("(?<!\\\\)<([a-z-]+)>").findAll(text).map { it.value }.sorted().toList()
    private fun tags(text: String) = Regex("<(/?[a-z_]+)(?::[^>]*)?>").findAll(text).map { it.groupValues[1] }.sorted().toList()

    @ParameterizedTest
    @ValueSource(strings = ["de", "es", "fr"])
    fun `a translation has every key with the same placeholders and tags`(code: String) {
        val file = resource("lang/$code.yml")
        val translated = messages(file)
        assertEquals(english.keys.sorted(), translated.keys.sorted(), "keys of lang/$code.yml")
        translated.forEach { (key, text) ->
            val original = english.getValue(key)
            assertEquals(placeholders(original), placeholders(text), "placeholders of $key in lang/$code.yml")
            assertEquals(tags(original), tags(text), "tags of $key in lang/$code.yml")
            MiniMessage.miniMessage().deserialize(text)
        }
        assertTrue(file.getString("prefix")!!.isNotBlank())
    }

    @ParameterizedTest
    @ValueSource(strings = ["de", "es", "fr"])
    fun `a machine-drafted translation says so`(code: String) {
        val stream = javaClass.classLoader.getResourceAsStream("lang/$code.yml")!!
        val header = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.lineSequence().take(10).joinToString("\n")
        assertTrue(header.contains("MACHINE-DRAFTED"), "lang/$code.yml must say it was machine-drafted")
    }

    @ParameterizedTest
    @ValueSource(strings = ["lang/en.yml", "lang/de.yml", "lang/es.yml", "lang/fr.yml"])
    fun `menu text has no ASCII rules around a heading`(file: String) {
        // "--- Confiscation Info ---" and "------- Search Result -------" read as leftovers in a
        // tooltip; a heading is a word in a quiet colour.
        val ruled = messages(resource(file)).filter { (key, text) ->
            key.startsWith("gui-") && Regex("-{3,}").containsMatchIn(text)
        }
        assertTrue(ruled.isEmpty(), "$file: $ruled")
    }
}
