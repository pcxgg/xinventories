package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.api.model.LocationRestoreMode
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.model.RestrictionConfig
import sh.pcx.ashlar.inventories.internal.model.RestrictionMode
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger

/**
 * Group changes made at runtime are written to groups.yml and are there after a restart.
 *
 * Real ConfigManager and GroupService over a groups.yml in a temporary folder; "restart" is a new
 * ConfigManager and GroupService reading the same folder.
 */
@DisplayName("Runtime group changes persist to groups.yml")
class GroupPersistenceTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var dataFolder: File
    private val groupsFile get() = File(dataFolder, "groups.yml")

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("GroupPersistenceTest"), false)
        dataFolder = tempDir.resolve("plugin").toFile().apply { mkdirs() }
    }

    private class Server(val config: ConfigManager, val groups: GroupService)

    /** Starts the plugin's config and groups over [dataFolder], as on server start. */
    private fun start(configYml: String = ""): Server {
        val plugin = mockk<XInventories>(relaxed = true)
        val mainConfig: FileConfiguration = YamlConfiguration().apply { loadFromString(configYml.trimIndent()) }
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        every { plugin.config } returns mainConfig
        every { plugin.saveResource("groups.yml", false) } answers {
            File(dataFolder, "groups.yml").writeText(File("src/main/resources/groups.yml").readText())
        }
        every { plugin.saveResource("messages.yml", false) } answers { File(dataFolder, "messages.yml").createNewFile() }
        val config = ConfigManager(plugin)
        every { plugin.configManager } returns config
        assertTrue(config.loadAll())
        val groups = GroupService(plugin)
        groups.initialize()
        return Server(config, groups)
    }

    private fun write(text: String) = groupsFile.writeText(text.trimIndent() + "\n")

    private val twoGroups = """
        # Header comment the owner wrote
        groups:
          survival:
            # The overworld and the end
            worlds:
              - "world"
              - "world_the_end"
            patterns: []
            priority: 10
            settings:
              # Keep health separate
              save-health: true
              separate-gamemode-inventories: true
          nether:
            worlds:
              - "world_nether"
            priority: 10

        default-group: survival

        global-settings:
          notify-on-switch: true
          switch-sound: null
    """

    @Test
    @DisplayName("a group created and given a world by command is there after a restart")
    fun createAndAssign() {
        write(twoGroups)
        val first = start()
        assertTrue(first.groups.createGroup("arena").isSuccess)
        assertTrue(first.groups.assignWorldToGroup("world_the_end", "arena").isSuccess)

        val second = start()
        val arena = second.groups.getGroup("arena")
        assertNotNull(arena)
        assertEquals(setOf("world_the_end"), arena!!.worlds)
        assertEquals(setOf("world"), second.groups.getGroup("survival")!!.worlds)
        assertEquals("arena", second.groups.getGroupForWorld("world_the_end").name)
    }

    @Test
    @DisplayName("a deleted group stays deleted, and the comments on the other groups stay")
    fun deleteKeepsComments() {
        write(twoGroups)
        assertTrue(start().groups.deleteGroup("nether").isSuccess)

        val text = groupsFile.readText()
        assertTrue("# Header comment the owner wrote" in text, text)
        assertTrue("# The overworld and the end" in text, text)
        assertTrue("# Keep health separate" in text, text)
        assertNull(start().groups.getGroup("nether"))
    }

    @Test
    @DisplayName("settings changed in a menu or by the API persist; settings the group never set stay unset")
    fun modifySettings() {
        write(twoGroups)
        start().groups.modifyGroup("survival") {
            modifySettings { copy(saveHunger = false, saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS) }
            setPriority(42)
            addPattern("^smp_.*")
        }

        val yaml = YamlConfiguration.loadConfiguration(groupsFile)
        assertFalse(yaml.getBoolean("groups.survival.settings.save-hunger", true))
        assertEquals("always", yaml.getString("groups.survival.settings.restore-location"))
        // Never set by the group: not written, so it keeps following the default.
        assertFalse(yaml.contains("groups.survival.settings.save-experience"))
        assertFalse(yaml.contains("groups.nether.settings.save-health"))

        val survival = start().groups.getGroup("survival")!!
        assertFalse(survival.settings.saveHunger)
        assertTrue(survival.settings.saveLocation)
        assertEquals(LocationRestoreMode.ALWAYS, survival.settings.restoreLocation)
        assertEquals(42, survival.priority)
        assertEquals(listOf("^smp_.*"), survival.patternStrings)
    }

    @Test
    @DisplayName("a child group keeps inheriting what it does not set after a save")
    fun childKeepsInheriting() {
        write(
            """
            groups:
              base:
                worlds: ["world"]
                settings:
                  save-health: false
              child:
                worlds: ["child_world"]
                parent: base
            default-group: base
            """
        )
        start().groups.modifyGroup("child") { modifySettings { copy(saveHunger = false) } }
        start().groups.modifyGroup("base") { modifySettings { copy(saveHealth = true) } }

        val restarted = start().groups
        assertTrue(restarted.resolveSettings("child").saveHealth, "save-health still comes from the parent")
        assertFalse(restarted.resolveSettings("child").saveHunger)
        assertFalse(YamlConfiguration.loadConfiguration(groupsFile).contains("groups.child.settings.save-health"))
    }

    @Test
    @DisplayName("unchanged conditions are written back as the owner wrote them; changed restrictions persist")
    fun conditionsAndRestrictions() {
        write(
            """
            groups:
              survival:
                worlds: ["world"]
              event:
                worlds: ["world"]
                priority: 50
                conditions:
                  permission: "xinventories.group.event"
                  schedule:
                    - start: "2026-10-25T00:00:00"
                      end: "2026-11-01T23:59:59"
                      timezone: "UTC"
                  require-all: true
            default-group: survival
            """
        )
        val first = start()
        first.groups.getGroup("survival")!!.restrictions =
            RestrictionConfig(mode = RestrictionMode.BLACKLIST, blacklist = listOf("TNT"))
        first.groups.saveToConfig()

        val yaml = YamlConfiguration.loadConfiguration(groupsFile)
        assertEquals("2026-10-25T00:00:00", yaml.getMapList("groups.event.conditions.schedule")[0]["start"])
        assertEquals("UTC", yaml.getMapList("groups.event.conditions.schedule")[0]["timezone"])

        val second = start()
        val event = second.groups.getGroup("event")!!
        assertEquals("xinventories.group.event", event.conditions?.permission)
        assertEquals(1, event.conditions?.schedule?.size)
        assertEquals(RestrictionMode.BLACKLIST, second.groups.getGroup("survival")!!.restrictions?.mode)
        assertEquals(listOf("TNT"), second.groups.getGroup("survival")!!.restrictions?.blacklist)

        // Conditions changed at runtime are written from the model and read back the same.
        event.conditions = event.conditions!!.copy(permission = "other.permission")
        second.groups.saveToConfig()
        val third = start().groups.getGroup("event")!!
        assertEquals("other.permission", third.conditions?.permission)
        assertEquals(event.conditions!!.schedule, third.conditions?.schedule)
    }

    @Test
    @DisplayName("saving the bundled groups.yml unchanged reads back the same groups and keeps its comments")
    fun bundledRoundTrip() {
        groupsFile.writeText(File("src/main/resources/groups.yml").readText())
        val first = start()
        val before = first.config.groupsConfig
        first.groups.saveToConfig()

        val after = start().config.groupsConfig
        assertEquals(before.groups.keys.toList(), after.groups.keys.toList())
        before.groups.forEach { (name, group) ->
            val reread = after.groups[name]!!
            assertEquals(group.copy(conditions = null), reread.copy(conditions = null), name)
            assertEquals(group.conditions, reread.conditions, name)
        }
        assertEquals(before.defaultGroup, after.defaultGroup)
        assertEquals(before.globalSettings, after.globalSettings)
        assertTrue("# Regex patterns for automatic world matching" in groupsFile.readText())
    }

    @Test
    @DisplayName("config.yml player: defaults apply to the settings a group does not set, and are not written into groups.yml")
    fun playerDefaults() {
        write(
            """
            groups:
              survival:
                worlds: ["world"]
                settings:
                  save-health: true
              nether:
                worlds: ["world_nether"]
              child:
                worlds: ["child_world"]
                parent: survival
            default-group: survival
            """
        )
        val configYml = """
            player:
              save-health: false
              save-experience: false
              save-statistics: true
        """
        val server = start(configYml)
        val survival = server.groups.getGroup("survival")!!.settings
        assertTrue(survival.saveHealth, "a setting the group sets wins over the default")
        assertFalse(survival.saveExperience)
        assertTrue(survival.saveStatistics)
        val nether = server.groups.getGroup("nether")!!.settings
        assertFalse(nether.saveHealth)
        assertFalse(nether.saveExperience)
        assertTrue(nether.saveHunger, "not in player:, so the built-in default")
        assertTrue(server.groups.resolveSettings("child").saveHealth, "a child inherits what its parent sets")
        assertFalse(server.groups.resolveSettings("child").saveExperience)

        assertTrue(server.groups.createGroup("arena").isSuccess)
        assertFalse(server.groups.getGroup("arena")!!.settings.saveHealth, "a new group follows the defaults")
        assertFalse(YamlConfiguration.loadConfiguration(groupsFile).contains("groups.arena.settings.save-health"))

        // Changing the default changes every group that does not set it, after a restart.
        val after = start("player:\n  save-health: true")
        assertTrue(after.groups.getGroup("nether")!!.settings.saveHealth)
        assertTrue(after.groups.getGroup("arena")!!.settings.saveHealth)
        assertTrue(after.groups.getGroup("nether")!!.settings.saveExperience)
    }

    @Test
    @DisplayName("the file is replaced through a temporary file, and an unreadable one is kept aside")
    fun atomicAndUnreadable() {
        write(twoGroups)
        val server = start()
        groupsFile.writeText("groups: [this is: not: valid")
        assertTrue(server.config.saveGroupsConfig(server.groups.toGroupsConfig()))

        assertFalse(File(dataFolder, "groups.yml.tmp").exists())
        assertTrue(dataFolder.listFiles()!!.any { it.name.startsWith("groups.yml.unreadable-") })
        assertEquals(setOf("survival", "nether"), start().groups.getAllGroups().map { it.name }.toSet())
    }
}
