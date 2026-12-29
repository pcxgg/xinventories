package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.GroupCommand
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.model.ItemPattern
import sh.pcx.ashlar.inventories.internal.service.MergeService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.LocalizedArgumentException
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.testsupport.recordingSender
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import java.io.InputStreamReader
import java.util.UUID

/**
 * Why an action failed, as the services report it, reaches chat and menus from the message files
 * in the reader's language; the English text stays the exception's message, for the console and
 * the API.
 */
@DisplayName("Service failures shown from the message files")
class LocalizedFailuresTest {

    private fun bundled(name: String): Map<String, String> {
        val stream = javaClass.classLoader.getResourceAsStream(name) ?: error("$name is not in the jar")
        val yaml = InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
        return yaml.getConfigurationSection("messages")!!.getKeys(false).associateWith { yaml.getString("messages.$it")!! }
    }

    /** Messages as a server whose `language` is German has them. */
    private val german = MessagesConfig(
        languages = mapOf("de" to MessagesConfig.Language(null, bundled("messages_de.yml"))),
        defaultLanguage = "de"
    )

    @Test
    fun `a failure with a key is shown in the reader's language with its values, and logged in English`() {
        val failure = LocalizedArgumentException("failure-group-not-found", "Group 'arena' not found", "group" to "arena")

        val english = mockk<PluginContext>(relaxed = true).useRealMessages()
        assertEquals("Group 'arena' not found", english.describe(null, failure))
        val deutsch = mockk<PluginContext>(relaxed = true).useRealMessages(german)
        assertEquals("Gruppe 'arena' nicht gefunden", deutsch.describe(null, failure))

        assertEquals("Group 'arena' not found", failure.message)
        assertTrue(failure is IllegalArgumentException, "callers of the API still get the exception type they got before")
        assertTrue(LocalizedException("failure-tempgroup-none", "x") is IllegalStateException)
    }

    @Test
    fun `any other failure keeps its own text, and no failure reads as unknown`() {
        val messages = mockk<PluginContext>(relaxed = true).useRealMessages(german)
        assertEquals("Connection refused", messages.describe(null, IllegalStateException("Connection refused")))
        assertEquals("Unbekannter Fehler", messages.describe(null, null))
        assertEquals("Unbekannter Fehler", messages.describe(null, RuntimeException()))
    }

    @Test
    fun `a value with a MiniMessage tag in it is shown as typed`() {
        val messages = mockk<PluginContext>(relaxed = true).useRealMessages()
        val failure = LocalizedArgumentException("failure-pattern-not-found", "Pattern not found: <red>x", "pattern" to "<red>x")
        assertEquals("Pattern '<red>x' not found", messages.describe(null, failure))
    }

    @Test
    fun `an item pattern that cannot be read says why by key`() {
        val unknown = ItemPattern.parse("NOT_A_MATERIAL_XYZ:*") as ItemPattern.Invalid
        assertEquals("failure-item-pattern-material", unknown.key)
        assertEquals(listOf("material" to "NOT_A_MATERIAL_XYZ"), unknown.placeholders)
        assertTrue(unknown.reason.startsWith("Unknown material"), "the console keeps the English reason")
    }

    @Test
    fun `merge notes are message keys`() = runBlocking {
        val plugin = mockk<PluginContext>(relaxed = true)
        val merges = MergeService(plugin, CoroutineScope(Dispatchers.Unconfined), mockk<StorageService>(relaxed = true))
        val result = merges.confirmMerge(UUID.randomUUID())
        assertEquals("merge-msg-no-pending", result.messageKey)
        assertEquals("merge-msg-no-pending", result.failure.key)
        val messages = plugin.useRealMessages(german)
        assertEquals("keine Zusammenführung wartet; mit /xinv merge eine beginnen", messages.describe(null, result.failure))
    }

    @Test
    fun `deleting the default group is told apart by its key, not its English text`() {
        val plugin = mockk<PluginContext>(relaxed = true)
        plugin.useRealMessages(german)
        every { plugin.serviceManager.groupService.deleteGroup("survival") } returns
            Result.failure(LocalizedArgumentException("failure-group-default", "Cannot delete the default group"))
        val lines = mutableListOf<String>()
        runBlocking { GroupCommand().execute(plugin, recordingSender(lines), arrayOf("delete", "survival")) }
        assertTrue(lines.any { it.endsWith("Die Standardgruppe kann nicht gelöscht werden.") }, lines.toString())
    }
}
