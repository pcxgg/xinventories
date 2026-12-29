package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A config.yml, groups.yml or messages.yml that is not valid YAML must never turn into defaults:
 * the last copy that loaded is used at startup, and a reload keeps what is in force.
 */
@DisplayName("Configuration files that cannot be parsed")
class BrokenConfigTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var plugin: MockedPlugin
    private lateinit var dataFolder: File

    private val config get() = File(dataFolder, "config.yml")
    private val groups get() = File(dataFolder, "groups.yml")
    private val messages get() = File(dataFolder, "messages.yml")

    private val broken = "storage:\n  type: mysql\n   bad-indent: [\n"

    private val mysqlConfig = "config-version: 5\nstorage:\n  type: MYSQL\n  mysql:\n    host: db.example\n"
    private val twoGroups = """
        groups:
          creative:
            worlds: [creative]
          minigames:
            worlds: [arena]
        default-group: creative
    """.trimIndent()
    private val customMessages = "prefix: \"[Inv] \"\nmessages:\n  reloaded: \"custom reloaded\"\n"

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("BrokenConfigTest"), false)
        dataFolder = tempDir.resolve("plugin").toFile().apply { mkdirs() }
        plugin = mockk(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        every { plugin.saveResource(any(), any()) } answers {
            val target = File(dataFolder, firstArg<String>())
            if (!target.exists()) target.createNewFile()
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun startWithGoodFiles(): ConfigManager {
        config.writeText(mysqlConfig)
        groups.writeText(twoGroups)
        messages.writeText(customMessages)
        return ConfigManager(plugin).also { assertTrue(it.loadAll()) }
    }

    @Test
    fun `a file that loads is kept as its last-good copy`() {
        val manager = startWithGoodFiles()

        // Mortar adds the keys config.yml lacks before it copies it.
        assertEquals(config.readText(), File(dataFolder, "config.last-good.yml").readText())
        assertTrue("host: db.example" in config.readText())
        assertEquals(twoGroups, File(dataFolder, "groups.last-good.yml").readText())
        assertTrue(manager.problems.isEmpty())
    }

    @Test
    fun `a broken config yml at startup starts from the last-good copy, not the defaults`() {
        startWithGoodFiles()
        config.writeText(broken)

        val manager = ConfigManager(plugin)
        assertFalse(manager.loadAll())

        assertTrue(manager.usable)
        assertEquals(StorageType.MYSQL, manager.mainConfig.storage.type)
        assertEquals("db.example", manager.mainConfig.storage.mysql.host)
        assertTrue(manager.problems.any { "config.yml" in it })
        // The broken file is left for the owner to fix.
        assertEquals(broken, config.readText())
    }

    @Test
    fun `a broken config yml with no last-good copy makes the plugin unusable instead of using defaults`() {
        config.writeText(broken)
        groups.writeText(twoGroups)

        val manager = ConfigManager(plugin)
        assertFalse(manager.loadAll())

        assertFalse(manager.usable)
    }

    @Test
    fun `a reload with a broken config yml keeps every setting in force`() {
        val manager = startWithGoodFiles()
        config.writeText(broken)
        groups.writeText("groups:\n  other:\n    worlds: [x]\n")

        assertFalse(manager.reloadAll())

        assertTrue(manager.usable)
        assertEquals(StorageType.MYSQL, manager.mainConfig.storage.type)
        assertEquals(setOf("creative", "minigames"), manager.groupsConfig.groups.keys)
        assertTrue(manager.problems.any { "config.yml" in it })
    }

    @Test
    fun `a reload after the file is fixed loads it`() {
        val manager = startWithGoodFiles()
        config.writeText(broken)
        assertFalse(manager.reloadAll())

        config.writeText("storage:\n  type: SQLITE\n")
        assertTrue(manager.reloadAll())

        assertEquals(StorageType.SQLITE, manager.mainConfig.storage.type)
    }

    @Test
    fun `a broken groups yml at startup uses the last-good groups, never no groups`() {
        startWithGoodFiles()
        groups.writeText("groups:\n  creative:\n    worlds: [creative\n")

        val manager = ConfigManager(plugin)
        assertFalse(manager.loadAll())

        assertTrue(manager.usable)
        assertEquals(setOf("creative", "minigames"), manager.groupsConfig.groups.keys)
        assertEquals("creative", manager.groupsConfig.defaultGroup)
    }

    @Test
    fun `a broken groups yml with no last-good copy makes the plugin unusable`() {
        config.writeText(mysqlConfig)
        groups.writeText("groups:\n  creative:\n    worlds: [creative\n")

        val manager = ConfigManager(plugin)
        assertFalse(manager.loadAll())

        assertFalse(manager.usable)
    }

    @Test
    fun `a reload with a broken groups yml keeps the groups and the storage in force`() {
        val manager = startWithGoodFiles()
        config.writeText("storage:\n  type: YAML\n")
        groups.writeText("groups: [\n")

        assertFalse(manager.reloadAll())

        assertEquals(StorageType.MYSQL, manager.mainConfig.storage.type)
        assertEquals(setOf("creative", "minigames"), manager.groupsConfig.groups.keys)
    }

    @Test
    fun `a broken messages yml of 1_x is set aside, and the plugin starts with its own texts`() {
        config.writeText(mysqlConfig)
        groups.writeText(twoGroups)
        messages.writeText("messages:\n  reloaded: \"unterminated\n")

        val manager = ConfigManager(plugin)
        assertTrue(manager.loadAll())

        assertTrue(manager.usable)
        assertEquals(MessagesConfig.defaultMessages()["reloaded"], manager.messagesConfig.messages["reloaded"])
        assertTrue(File(dataFolder, "messages.yml.unreadable").exists())
        assertFalse(messages.exists())
    }

    @Test
    fun `a language file that breaks later keeps the other texts`() {
        val manager = startWithGoodFiles()
        val before = manager.messagesConfig.messages
        assertEquals("custom reloaded", before["reloaded"])
        File(dataFolder, "lang/en.yml").writeText("reloaded: \"unterminated\n")

        manager.reloadAll()

        assertTrue(manager.usable)
        assertEquals(before - "reloaded", manager.messagesConfig.messages - "reloaded")
    }
}
