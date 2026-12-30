package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bukkit.GameMode
import org.bukkit.World
import org.bukkit.event.world.WorldLoadEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.service.GroupCheckService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.WorldGroupsLink
import sh.pcx.ashlar.inventories.internal.service.WorldMembership
import sh.pcx.ashlar.inventories.internal.service.WorldMembership.State
import sh.pcx.ashlar.inventories.internal.service.effectiveSettings
import sh.pcx.ashlar.inventories.internal.service.ownSettings
import sh.pcx.ashlar.inventories.internal.util.Localized
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger

/**
 * Who decides which worlds share an inventory: groups.yml, or Ashlar Worlds through the shared world
 * groups. Real GroupService and files; Ashlar Worlds is [Shared]. A restart is a new [start].
 */
@DisplayName("World groups shared with Ashlar Worlds")
class WorldGroupsLinkTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var folder: File
    private val shared = Shared()

    /** What the broker answers. */
    private class Shared : WorldGroupsLink.Shared {
        var worlds: Map<String, String>? = null
        var behaviours = emptySet<String>()
        var failing = emptySet<String>()
        var ours: Map<String, Set<String>>? = null
        var definitions = 0

        /** The provider stops answering when asked for the behaviours. */
        var breaksOnOwns = false
            set(value) {
                field = value
                broken = false
            }
        private var broken = false
        override fun editor() = if (broken) "" else if (worlds != null) "ashworlds" else if (ours != null) "ashinv" else ""
        override fun groupOf(world: World): String? = if (world.name in failing) null else worlds!![world.name.lowercase()] ?: ""
        override fun owns(): Set<String> {
            broken = breaksOnOwns
            return if (broken) emptySet() else behaviours
        }
        override fun define(groups: Map<String, Set<String>>) { ours = groups; definitions++ }
        override fun withdraw() { ours = null }
    }

    private class Running(val groups: GroupService, val link: WorldGroupsLink, val plugin: MockedPlugin, val held: MutableMap<String, String>)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("WorldGroupsLinkTest"), false)
        listOf("world", "world_nether", "Games").forEach { server.addSimpleWorld(it) }
        folder = tempDir.resolve("plugin").toFile().apply { mkdirs() }
        File(folder, "groups.yml").writeText(
            """
            groups:
              survival:
                worlds: [world]
                settings:
                  enforce-gamemode: SURVIVAL
              Nether:
                worlds: [world_nether]
              vip:
                worlds: [world]
                priority: 50
                conditions:
                  permission: vip.group
            default-group: survival
            """.trimIndent() + "\n"
        )
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun start(): Running {
        val held = mutableMapOf<String, String>()
        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.server } returns server
        every { plugin.dataFolder } returns folder
        val config = ConfigManager(plugin)
        every { plugin.configManager } returns config
        assertTrue(config.loadAll())
        val groups = GroupService(plugin)
        every { plugin.serviceManager.groupService } returns groups
        every { plugin.serviceManager.inventoryService.carriedGroup(any()) } answers { held[firstArg<PlayerMock>().name] }
        every { plugin.serviceManager.conditionEvaluator.evaluateConditions(any(), any()).matches } returns false
        groups.initialize()
        val link = WorldGroupsLink(plugin, shared)
        link.refresh()
        return Running(groups, link, plugin, held)
    }

    private fun Running.groupIn(world: String, player: PlayerMock = server.addPlayer()) = groups.getGroupForPlayer(player, world).name

    @Test
    fun `without Ashlar Worlds the groups of groups yml are shared, those with conditions left out`() {
        val on = start()
        assertEquals(State.OWN, on.groups.membership.state)
        assertEquals(mapOf("survival" to setOf("world", "Games"), "Nether" to setOf("world_nether")), shared.ours)
        on.link.refresh()
        assertEquals(1, shared.definitions, "told once while nothing changes")
        on.groups.assignWorldToGroup("Games", "Nether")
        on.link.refresh()
        assertEquals(setOf("world_nether", "Games"), shared.ours!!["Nether"])
        val late = server.addSimpleWorld("late")
        on.link.onLoad(WorldLoadEvent(late))
        assertTrue("late" in shared.ours!!.getValue("survival"))
        assertFalse(File(folder, "data/world-groups.yml").exists())
    }

    @Test
    fun `Ashlar Worlds' groups replace groups yml whole, by any case, and unknown ones are made`() {
        shared.worlds = mapOf("world" to "nether", "games" to "arena")
        val on = start()
        assertEquals(State.FOLLOWING, on.groups.membership.state)
        assertNull(shared.ours, "this plugin's definition is taken back")
        assertEquals("Nether", on.groupIn("world"))
        assertEquals("arena", on.groupIn("Games"))
        assertEquals("survival", on.groupIn("world_nether"), "in no group: the default group, not what the file says")
        assertEquals(setOf("world"), on.groups.worldsOf(on.groups.getGroup("Nether")!!))
        assertTrue("arena:" in File(folder, "groups.yml").readText())
    }

    @Test
    fun `a change of the groups looks at every online player again, and no change does not`() {
        val player = server.addPlayer()
        val on = start()
        val checks = mockk<GroupCheckService>(relaxed = true)
        every { on.plugin.serviceManager.groupCheckService } returns checks
        shared.worlds = mapOf("world" to "survival")
        on.link.refresh()
        verify(exactly = 1) { checks.check(player, any()) }
        on.link.refresh()
        verify(exactly = 1) { checks.check(player, any()) }
        shared.worlds = mapOf("world" to "nether")
        on.link.refresh()
        verify(exactly = 2) { checks.check(player, any()) }
    }

    @Test
    fun `a world without an answer keeps its group, and one never answered for changes nobody`() {
        shared.worlds = mapOf("world" to "nether")
        shared.failing = setOf("Games")
        val on = start()
        val player = server.addPlayer()
        on.held[player.name] = "vip"
        assertEquals("vip", on.groupIn("Games", player), "not known: they keep what they hold")
        shared.failing = setOf("world")
        shared.worlds = mapOf("world" to "survival")
        on.link.refresh()
        assertEquals("Nether", on.groupIn("world", player))
    }

    @Test
    fun `which worlds belong to a group is changed in Ashlar Worlds only, its settings here`() {
        shared.worlds = mapOf("world" to "nether")
        val on = start()
        val refused = listOf(
            on.groups.assignWorldToGroup("world", "survival"), on.groups.unassignWorld("world"),
            on.groups.addPattern("survival", "a.*"), on.groups.removePattern("survival", "a.*"), on.groups.deleteGroup("Nether")
        )
        assertEquals(List(5) { "failure-worlds-elsewhere" }, refused.map { (it.exceptionOrNull() as Localized).key })
        assertTrue(on.groups.modifyGroup("Nether") { modifySettings { copy(saveHunger = false) } }.isSuccess)
        assertTrue(on.groups.deleteGroup("vip").isSuccess)
    }

    @Test
    fun `when Ashlar Worlds is gone everybody keeps what they hold, also after a restart, until an admin decides`() {
        shared.worlds = mapOf("world" to "nether")
        start()
        shared.worlds = null
        for (on in listOf(start(), start())) {
            assertEquals(State.HOLDING, on.groups.membership.state)
            assertNull(shared.ours, "nothing is shared while nobody decides")
            val player = server.addPlayer()
            on.held[player.name] = "vip"
            listOf("world", "world_nether", "Games").forEach { assertEquals("vip", on.groupIn(it, player)) }
            assertEquals("Nether", on.groupIn("world"), "nothing held yet: what Ashlar Worlds said last")
        }

        val on = start()
        assertTrue(on.link.confirm(takeLast = false))
        assertFalse(on.link.confirm(takeLast = false))
        assertEquals("survival", on.groupIn("world"))
        assertEquals(setOf("world_nether"), shared.ours!!["Nether"])
        assertEquals(State.OWN, start().groups.membership.state)
    }

    @Test
    fun `an admin can keep Ashlar Worlds' last groups, which are then in groups yml`() {
        shared.worlds = mapOf("world" to "nether", "games" to "arena")
        start()
        shared.worlds = null
        assertTrue(start().link.confirm(takeLast = true))
        val again = start()
        assertEquals(State.OWN, again.groups.membership.state)
        assertEquals(listOf("Nether", "arena", "survival"), listOf("world", "Games", "world_nether").map { again.groups.getGroupForWorld(it).name })
        assertEquals(setOf("Games"), again.groups.getGroup("arena")!!.worlds, "under the world's own name")
    }

    @Test
    fun `Ashlar Worlds coming back ends the hold by itself`() {
        shared.worlds = mapOf("world" to "nether")
        val on = start()
        val said = shared.worlds
        shared.worlds = null
        on.link.refresh()
        assertEquals(State.HOLDING, on.groups.membership.state)
        shared.worlds = said
        on.link.refresh()
        assertEquals(State.FOLLOWING, on.groups.membership.state)
    }

    @Test
    fun `behaviours Ashlar Worlds runs are left alone, stay so while it is gone, and never end up in groups yml`() {
        shared.worlds = mapOf("world" to "survival")
        shared.behaviours = setOf("gamemode", "flight", "respawn", "weather")
        start()
        shared.worlds = null
        val on = start()
        val survival = on.groups.getGroup("survival")!!
        with(on.groups.effectiveSettings(survival)) {
            assertNull(enforceGameMode)
            assertEquals(listOf(false, false, false, false), listOf(saveGameMode, saveFlying, saveAllowFlight, saveRespawnPoint))
        }
        on.groups.modifyGroup("survival") { modifySettings { copy(saveHunger = false) } }
        assertEquals(GameMode.SURVIVAL, on.groups.ownSettings(survival).enforceGameMode)
        on.link.confirm(takeLast = false)
        assertEquals(GameMode.SURVIVAL, on.groups.effectiveSettings(survival).enforceGameMode)
        assertTrue(on.groups.effectiveSettings(survival).saveFlying)
    }

    @Test
    fun `a behaviour Ashlar Worlds gives up is this plugin's again, but not because it gave no answer`() {
        shared.worlds = mapOf("world" to "survival")
        shared.behaviours = setOf("gamemode")
        val on = start()
        fun enforced() = on.groups.effectiveSettings(on.groups.getGroup("survival")!!).enforceGameMode
        shared.breaksOnOwns = true
        on.link.refresh()
        assertNull(enforced())
        shared.breaksOnOwns = false
        shared.behaviours = emptySet()
        on.link.refresh()
        assertEquals(GameMode.SURVIVAL, enforced())
        assertEquals(emptySet<String>(), start().groups.membership.owns)
    }

    @Test
    fun `a file that cannot be read holds everybody rather than letting groups yml decide`() {
        File(folder, "data").mkdirs()
        File(folder, "data/world-groups.yml").writeText("editor: [broken")
        assertEquals(State.HOLDING, WorldMembership(File(folder, "data/world-groups.yml")).apply { load() }.state)
    }
}
