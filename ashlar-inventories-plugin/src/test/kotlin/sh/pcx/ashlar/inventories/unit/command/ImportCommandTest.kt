package sh.pcx.ashlar.inventories.unit.command

import sh.pcx.ashlar.inventories.testsupport.englishRawMessages
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.coVerify
import kotlinx.coroutines.runBlocking
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.ImportCommand
import sh.pcx.ashlar.inventories.internal.import.ImportService
import sh.pcx.ashlar.inventories.internal.model.ImportSource
import net.kyori.adventure.text.Component
import sh.pcx.ashlar.inventories.testsupport.plain
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import java.io.File

@DisplayName("/ashinv import: mapping syntax and the list of sources")
class ImportCommandTest {

    private val ids = listOf("pwi" to "PerWorldInventory", "mvi" to "Multiverse-Inventories",
        "myworlds" to "MyWorlds", "husksync" to "HuskSync", "mpdb" to "MySQLPlayerDataBridge")
    private lateinit var importService: ImportService
    private lateinit var command: ImportCommand
    private val sent = mutableListOf<String>()
    private lateinit var sender: CommandSender
    private val plugin = mockk<PluginContext>(relaxed = true)

    private fun source(id: String, name: String) = mockk<ImportSource>(relaxed = true) {
        every { this@mockk.id } returns id
        every { this@mockk.name } returns name
        every { isAvailable } returns true
        every { getGroups() } returns emptyList()
    }

    @BeforeEach
    fun setUp() {
        val sources = ids.map { (id, name) -> source(id, name) }
        importService = mockk(relaxed = true) {
            every { getSources() } returns sources
            every { getSource(any()) } answers { sources.firstOrNull { it.id == firstArg<String>() } }
            every { getMappingFile() } returns File("import-mapping.yml")
            every { loadMapping(any()) } returns null
        }
        command = ImportCommand(importService)
        plugin.useRealMessages()
        val message = slot<String>()
        val component = slot<Component>()
        sender = mockk(relaxed = true) {
            every { sendMessage(capture(message)) } answers { sent += message.captured }
            every { sendMessage(capture(component)) } answers { sent += plain(component.captured).split('\n') }
        }
    }

    private fun run(vararg args: String) = runBlocking { command.execute(plugin, sender, arrayOf(*args)) }

    @Test
    @DisplayName("help and usage name 'mapping <plugin>' and every registered source")
    fun helpListsSourcesAndMappingSyntax() {
        run()
        assertTrue(sent.contains("  /ashinv import mapping <plugin>"), sent.toString())
        val supported = sent.first { it.startsWith("Supported plugins:") }
        ids.forEach { (id, _) -> assertTrue(id in supported, "$id missing from: $supported") }
        assertTrue(command.usage(englishRawMessages(), null).contains("mapping <plugin>"))
    }

    @Test
    @DisplayName("'mapping <plugin>' and '<plugin> mapping' both show the mapping, neither imports")
    fun bothMappingFormsWork() {
        run("mapping", "husksync")
        run("husksync", "mapping")
        assertTrue(sent.count { it == "Group Mappings for HuskSync:" } == 2, sent.toString())
        coVerify(exactly = 0) { importService.previewImport(any(), any()) }
    }

    @Test
    @DisplayName("an unknown source lists every registered source as available")
    fun unknownSourceListsAll() {
        run("preview", "nope")
        val available = sent.first { it.startsWith("Available:") }
        ids.forEach { (id, _) -> assertTrue(id in available, "$id missing from: $available") }
    }
}
