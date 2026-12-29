package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.LocationRestoreMode
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.GroupConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.effectiveSettings
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

/** A child group runs with the settings it inherits from its parent, not just its own. */
@DisplayName("Group settings inheritance at runtime")
class GroupSettingsRuntimeInheritanceTest {

    private lateinit var configManager: ConfigManager
    private lateinit var groupService: GroupService
    private var groups = GroupsConfig()

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("GroupSettingsRuntimeInheritanceTest"), false)
        configManager = mockk(relaxed = true) {
            every { groupsConfig } answers { groups }
            every { mainConfig } returns MainConfig()
        }
        val plugin = mockk<MockedPlugin>(relaxed = true) { every { this@mockk.configManager } returns this@GroupSettingsRuntimeInheritanceTest.configManager }
        groups = GroupsConfig(
            groups = mapOf(
                "parent" to GroupConfig(
                    worlds = listOf("hub"),
                    settings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS, clearOnJoin = true),
                    explicitSettings = setOf("saveLocation", "restoreLocation", "clearOnJoin")
                ),
                // Sets nothing itself: inherits everything.
                "child" to GroupConfig(worlds = listOf("hub_2"), parent = "parent"),
                // Overrides one setting.
                "override" to GroupConfig(
                    worlds = listOf("hub_3"),
                    parent = "parent",
                    settings = GroupSettings(clearOnJoin = false),
                    explicitSettings = setOf("clearOnJoin")
                ),
                "plain" to GroupConfig(worlds = listOf("world"), settings = GroupSettings(saveHealth = false), explicitSettings = setOf("saveHealth"))
            ),
            defaultGroup = "plain"
        )
        groupService = GroupService(plugin).also { it.initialize() }
    }

    @Test
    @DisplayName("a child without settings of its own inherits all of its parent's")
    fun childInheritsEverything() {
        val child = groupService.getGroup("child")!!
        val settings = groupService.effectiveSettings(child)

        assertTrue(settings.saveLocation)
        assertEquals(LocationRestoreMode.ALWAYS, settings.restoreLocation)
        assertTrue(settings.clearOnJoin)
        assertEquals(settings, groupService.effectiveSettings(child.toApiModel()), "the API model resolves the same")
    }

    @Test
    @DisplayName("a child's own setting wins over the parent's")
    fun childOverrides() {
        val settings = groupService.effectiveSettings(groupService.getGroup("override")!!)

        assertFalse(settings.clearOnJoin)
        assertTrue(settings.saveLocation)
    }

    @Test
    @DisplayName("a group without a parent runs with its own settings, as before")
    fun noParentUnchanged() {
        val plain = groupService.getGroup("plain")!!
        assertEquals(plain.settings, groupService.effectiveSettings(plain))
    }

    @Test
    @DisplayName("a reload and a settings change on the parent reach the child")
    fun changesReachChild() {
        assertTrue(groupService.effectiveSettings(groupService.getGroup("child")!!).clearOnJoin)

        groupService.modifyGroup("parent") { modifySettings { copy(clearOnJoin = false) } }
        assertFalse(groupService.effectiveSettings(groupService.getGroup("child")!!).clearOnJoin)

        groupService.reload()
        assertTrue(groupService.effectiveSettings(groupService.getGroup("child")!!).clearOnJoin, "back to the configured value")
    }

    @Test
    @DisplayName("a setting changed on a child becomes its own and stops being inherited")
    fun childChangeBecomesExplicit() {
        groupService.modifyGroup("child") { modifySettings { copy(saveLocation = false) } }

        val settings = groupService.effectiveSettings(groupService.getGroup("child")!!)
        assertFalse(settings.saveLocation)
        assertTrue(settings.clearOnJoin, "the rest is still inherited")
    }
}
