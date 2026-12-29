package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.ConditionsConfig
import sh.pcx.ashlar.inventories.internal.config.GroupChecksConfig
import sh.pcx.ashlar.inventories.internal.config.GroupConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.hook.RegionProvider
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.service.ConditionEvaluator
import sh.pcx.ashlar.inventories.internal.service.ConditionEvaluationResult
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

/** Groups bound to WorldGuard regions (groups.yml `regions`) in [GroupService]'s resolution. */
@DisplayName("Region groups in group resolution")
class RegionGroupResolutionTest {

    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private var mainConfig = MainConfig()
    private val conditionEvaluator = mockk<ConditionEvaluator>()
    private val regionsAt = mutableMapOf<String, Set<String>>() // world -> regions at the player

    private val world = mockk<World> { every { name } returns "world" }
    private val nether = mockk<World> { every { name } returns "world_nether" }
    private lateinit var player: Player
    private lateinit var service: GroupService

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("RegionGroupResolutionTest"), false)
        every { plugin.configManager.mainConfig } answers { mainConfig }
        every { plugin.serviceManager.conditionEvaluator } returns conditionEvaluator
        every { plugin.configManager.groupsConfig } returns GroupsConfig(
            groups = mapOf(
                "survival" to GroupConfig(worlds = listOf("world", "world_nether")),
                "arena" to GroupConfig(regions = listOf("arena", "world_nether:pit"), priority = 1),
                "vip_arena" to GroupConfig(
                    regions = listOf("arena"),
                    priority = 5,
                    conditions = ConditionsConfig(permission = "arena.vip")
                )
            ),
            defaultGroup = "survival"
        )
        every { conditionEvaluator.evaluateConditions(any(), any()) } answers {
            ConditionEvaluationResult(matches = false, matchedConditions = emptyList(), failedConditions = listOf("permission"))
        }
        player = mockk(relaxed = true) {
            every { name } returns "Steve"
            every { this@mockk.world } returns this@RegionGroupResolutionTest.world
            every { location } answers { Location(this@mockk.world, 0.0, 64.0, 0.0) }
        }
        service = GroupService(plugin)
        service.initialize()
        service.regionProvider = RegionProvider { loc -> regionsAt[loc.world!!.name].orEmpty() }
    }

    private fun groupOf(p: Player = player): Group = service.getGroupForPlayer(p)

    @Test
    fun `outside every region the world decides`() {
        assertEquals("survival", groupOf().name)
    }

    @Test
    fun `inside a bound region the region group wins over the world group`() {
        regionsAt["world"] = setOf("arena")
        assertEquals("arena", groupOf().name)
    }

    @Test
    fun `a world-limited entry only matches in its world`() {
        regionsAt["world"] = setOf("pit")
        assertEquals("survival", groupOf().name)
        every { player.world } returns nether
        regionsAt["world_nether"] = setOf("pit")
        assertEquals("arena", groupOf().name)
    }

    @Test
    fun `a region group with conditions applies only when they match, highest priority first`() {
        regionsAt["world"] = setOf("arena")
        assertEquals("arena", groupOf().name)
        every { conditionEvaluator.evaluateConditions(player, match { it.name == "vip_arena" }) } returns
            ConditionEvaluationResult(matches = true, matchedConditions = listOf("permission"), failedConditions = emptyList())
        assertEquals("vip_arena", groupOf().name)
    }

    @Test
    fun `a region group is not a catch-all group for every world`() {
        // arena lists no worlds and no patterns, like a conditions-only group, but must not match
        // outside its regions.
        regionsAt.clear()
        every { conditionEvaluator.evaluateConditions(any(), any()) } returns
            ConditionEvaluationResult(matches = true, matchedConditions = listOf("x"), failedConditions = emptyList())
        assertEquals("survival", groupOf().name)
    }

    @Test
    fun `without WorldGuard or with region checks off, region groups never match`() {
        regionsAt["world"] = setOf("arena")
        mainConfig = MainConfig(groupChecks = GroupChecksConfig(regions = false))
        assertEquals("survival", groupOf().name)
        mainConfig = MainConfig()
        service.regionProvider = RegionProvider.NONE
        assertEquals("survival", groupOf().name)
    }

    @Test
    fun `regions are only known for the world the player is in`() {
        regionsAt["world"] = setOf("arena")
        assertEquals("survival", service.getGroupForPlayer(player, "world_nether").name)
    }

    @Test
    fun `a failing region lookup counts as outside every region`() {
        service.regionProvider = RegionProvider { error("WorldGuard broke") }
        assertEquals("survival", groupOf().name)
    }
}
