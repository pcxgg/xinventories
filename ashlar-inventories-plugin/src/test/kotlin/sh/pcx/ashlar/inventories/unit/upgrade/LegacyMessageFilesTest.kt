package sh.pcx.ashlar.inventories.unit.upgrade

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.LegacyMessageFiles
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.testsupport.pluginIn
import sh.pcx.ashlar.inventories.testsupport.released
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.mortar.core.lang.LanguageSettings
import sh.pcx.mortar.core.lang.Languages
import java.io.File

/** The owner's changed texts of messages.yml and messages_<code>.yml, taken over into lang/. */
@DisplayName("Message files of 1.x")
class LegacyMessageFilesTest {

    @TempDir
    lateinit var folder: File

    private val log = mutableListOf<String>()
    private fun convert() = LegacyMessageFiles.convert(folder.toPath()) { log += it }

    @ParameterizedTest
    @CsvSource("1.1.0,messages.yml", "1.3.0,messages.yml", "main,messages.yml", "1.3.0,messages_de.yml", "main,messages_de.yml")
    fun `a file as it was shipped holds nothing to keep`(version: String, name: String) {
        File(folder, name).writeText(released(version, name))
        convert()
        assertFalse(File(folder, "lang").exists())
        assertEquals(listOf("$name.v1.bak"), folder.list()!!.toList())
        assertEquals(released(version, name), File(folder, "$name.v1.bak").readText())
    }

    @Test
    fun `changed texts and the prefix are kept with their placeholders, the rest follows the plugin`() {
        val old = YamlConfiguration().apply { loadFromString(released("1.3.0", "messages.yml")) }
        old.set("prefix", "<gold>[Mine] ")
        old.set("messages.no-versions-found", "<red>Nothing for {player} in {group}")
        File(folder, "messages.yml").writeText(old.saveToString())

        val manager = ConfigManager(pluginIn(folder))
        assertTrue(manager.loadAll())

        val messages = manager.messagesConfig
        assertEquals("<gold>[Mine] ", messages.prefix)
        assertEquals("<red>Nothing for {player} in {group}", messages.messages["no-versions-found"])
        val defaults = MessagesConfig.defaultMessages()
        assertEquals(defaults - "no-versions-found", messages.messages - "no-versions-found")
        val english = YamlConfiguration.loadConfiguration(File(folder, "lang/en.yml"))
        assertEquals("<red>Nothing for <player> in <group>", english.getString("no-versions-found"))
        assertTrue(File(folder, "messages.yml.v1.bak").exists())
    }

    @Test
    fun `a translation keeps the owner's texts in its own file`() {
        File(folder, "messages_pt-BR.yml").writeText("messages:\n  no-versions-found: \"Nada para {player}\"\n")
        convert()
        val yaml = YamlConfiguration.loadConfiguration(File(folder, "lang/pt_br.yml"))
        assertEquals(setOf("no-versions-found"), yaml.getKeys(false))
        assertEquals("Nada para <player>", yaml.getString("no-versions-found"))
    }

    @ParameterizedTest
    @CsvSource("messages.yml,en", "messages_de.yml,de")
    fun `an owner's refusal is also the one Mortar gives`(name: String, code: String) {
        File(folder, name).writeText("messages:\n  no-permission: \"<red>Nope\"\n")
        convert()
        val problems = mutableListOf<String>()
        val file = File(folder, "lang/$code.yml").readText()
        val languages = Languages.of(LangGen.BUNDLE.bundleSpec(), mapOf(code to file), LanguageSettings(code, LanguageSettings.PerPlayer.OFF)) {
            problems += it.toString()
        }
        assertEquals(emptyList<String>(), problems)
        assertEquals("<red>Nope", languages.text("mortar.command.no-permission", code))
        assertEquals("<red>Nope", languages.text("no-permission", code))
    }

    @Test
    fun `a text of a message that is gone is named, not lost`() {
        val text = "messages:\n  no-such-message: \"Mine\"\n"
        File(folder, "messages.yml").writeText(text)
        convert()
        assertTrue(log.any { "no-such-message" in it }, log.toString())
        assertEquals(text, File(folder, "messages.yml.v1.bak").readText())
    }

    @Test
    fun `a language file that is there already is not written over`() {
        File(folder, "lang").mkdirs()
        File(folder, "lang/de.yml").writeText("no-versions-found: \"neu\"\n")
        File(folder, "messages_de.yml").writeText("messages:\n  no-versions-found: \"alt\"\n")
        convert()
        assertEquals("no-versions-found: \"neu\"\n", File(folder, "lang/de.yml").readText())
        assertTrue(File(folder, "messages_de.yml.v1.bak").exists())
    }

    @Test
    fun `a broken file is set aside under a name of its own each time`() {
        repeat(2) {
            File(folder, "messages.yml").writeText("a: [unclosed\n")
            convert()
        }
        assertEquals(setOf("messages.yml.unreadable", "messages.yml.unreadable.1"), folder.list()!!.toSet())
    }
}
