package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger

/** Messages in each player's client language (per-player-language) with fallbacks. */
@DisplayName("Per-player message language")
class PerPlayerLanguageTest {

    @TempDir
    lateinit var tempDir: Path

    private val bridge = mockk<PlatformBridge>(relaxed = true)
    private val locales = mutableMapOf<Player, String>()

    private val english = mapOf("hello" to "<green>Hello {player}", "bye" to "Bye", "only-en" to "English only")
    private fun config(perPlayer: Boolean, default: String = "en") = MessagesConfig(
        prefix = "[EN] ",
        messages = english,
        languages = mapOf(
            "de" to MessagesConfig.Language("[DE] ", mapOf("hello" to "<green>Hallo {player}", "bye" to "Tschüss")),
            "pt_br" to MessagesConfig.Language(null, mapOf("hello" to "Olá {player}")),
            "pt" to MessagesConfig.Language(null, mapOf("hello" to "Olá (pt) {player}", "bye" to "Tchau"))
        ),
        defaultLanguage = default,
        perPlayer = perPlayer
    )

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("PerPlayerLanguageTest"), false)
        every { bridge.locale(any()) } answers { locales.getValue(firstArg()) }
        ServerPlatform.override(bridge)
    }

    @AfterEach
    fun tearDown() = ServerPlatform.override(null)

    private fun player(locale: String) = mockk<Player>(relaxed = true).also { locales[it] = locale }

    private fun service(config: MessagesConfig): MessageService {
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.configManager.messagesConfig } returns config
        return MessageService(plugin)
    }

    private fun sentTo(sender: CommandSender): String {
        val message = slot<Component>()
        verify { bridge.sendMessage(sender, capture(message)) }
        return PlainTextComponentSerializer.plainText().serialize(message.captured)
    }

    @Test
    fun `the chain tries the full locale, its language, the default language, then English`() {
        val cfg = config(perPlayer = true, default = "de")
        assertEquals(listOf("pt_br", "pt", "de"), cfg.languageChain("pt_BR"))
        assertEquals(listOf("de"), cfg.languageChain("fr_fr"))
        assertEquals("Tschüss", cfg.getMessage("bye", "fr_fr"))
        assertEquals("Olá {player}", cfg.getMessage("hello", "pt_br"))
        assertEquals("Tchau", cfg.getMessage("bye", "pt_br"))
        assertEquals("English only", cfg.getMessage("only-en", "pt_br"))
        assertTrue(cfg.getMessage("nope", "de_de").contains("Missing message: nope"))
    }

    @Test
    fun `with per-player-language off everyone gets the default language`() {
        val cfg = config(perPlayer = false, default = "de")
        assertEquals("<green>Hallo {player}", cfg.getMessage("hello", "pt_br"))
        val en = config(perPlayer = false)
        assertEquals("<green>Hello {player}", en.getMessage("hello", "de_de"))
    }

    @Test
    fun `players get their own language with that language's prefix, the console the default`() {
        val messages = service(config(perPlayer = true))
        val german = player("de_de")
        val french = player("fr_fr")
        val console = mockk<CommandSender>(relaxed = true)

        messages.send(german, "hello", "player" to "Alex")
        messages.send(french, "hello", "player" to "Alex")
        messages.send(console, "hello", "player" to "Alex")

        assertEquals("[DE] Hallo Alex", sentTo(german))
        assertEquals("[EN] Hello Alex", sentTo(french))
        assertEquals("[EN] Hello Alex", sentTo(console))
    }

    @Test
    fun `sendRaw and the text without a recipient follow the same rules`() {
        val messages = service(config(perPlayer = true, default = "pt"))
        val german = player("de_at")
        messages.sendRaw(german, "bye")
        assertEquals("Tschüss", sentTo(german))
        assertEquals("Olá (pt) Bob", PlainTextComponentSerializer.plainText().serialize(messages.get("hello", "player" to "Bob")))
    }

    @Test
    fun `translation files are read from the plugin folder and a missing default language falls back to English`() {
        val folder = tempDir.resolve("plugin").toFile().apply { mkdirs() }
        File(folder, "messages_de.yml").writeText("prefix: \"[DE] \"\nmessages:\n  reloaded: \"Neu geladen\"\n")
        File(folder, "messages_pt_BR.yml").writeText("messages:\n  reloaded: \"Recarregado\"\n")
        val mainYaml = YamlConfiguration().apply {
            set("language", "de")
            set("per-player-language", true)
        }
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns folder
        every { plugin.config } returns mainYaml
        every { plugin.saveResource(any(), any()) } answers {
            File(folder, firstArg<String>()).let { if (!it.exists()) it.writeText("") }
        }

        val manager = ConfigManager(plugin)
        assertTrue(manager.loadAll())
        val cfg = manager.messagesConfig
        assertEquals("de", cfg.defaultLanguage)
        assertTrue(cfg.perPlayer)
        assertEquals("Neu geladen", cfg.getMessage("reloaded", null))
        assertEquals("Recarregado", cfg.getMessage("reloaded", "pt_br"))
        assertEquals("[DE] ", cfg.prefixFor("pt_br"))

        mainYaml.set("language", "xx")
        manager.loadAll()
        assertEquals("en", manager.messagesConfig.defaultLanguage)
    }

    @Test
    fun `two files under other spellings of one language, one is read and the console names the other`() {
        val records = mutableListOf<java.util.logging.LogRecord>()
        val logger = Logger.getAnonymousLogger().apply {
            useParentHandlers = false
            addHandler(object : java.util.logging.Handler() {
                override fun publish(record: java.util.logging.LogRecord) { records += record }
                override fun flush() {}
                override fun close() {}
            })
        }
        Logging.init(logger, false)
        val folder = tempDir.resolve("spellings").toFile().apply { mkdirs() }
        File(folder, "messages_pt-br.yml").writeText("messages:\n  reloaded: \"minusculas\"\n")
        File(folder, "messages_pt-BR.yml").writeText("messages:\n  reloaded: \"maiusculas\"\n")
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns folder
        every { plugin.config } returns YamlConfiguration().apply { set("language", "pt_br") }
        every { plugin.saveResource(any(), any()) } answers {
            File(folder, firstArg<String>()).let { if (!it.exists()) it.writeText("") }
        }

        val manager = ConfigManager(plugin)
        manager.loadAll()

        assertEquals("maiusculas", manager.messagesConfig.getMessage("reloaded"))
        val warnings = records.filter { it.level == java.util.logging.Level.WARNING }.map { it.message }
        assertTrue(
            warnings.any { it.startsWith("messages_pt-br.yml is not read: messages_pt-BR.yml") && it.contains("messages_pt_br.yml") },
            warnings.toString()
        )
    }
}
