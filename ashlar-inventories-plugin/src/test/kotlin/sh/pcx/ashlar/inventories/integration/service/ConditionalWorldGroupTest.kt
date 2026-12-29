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
import sh.pcx.ashlar.inventories.internal.config.GroupConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.ConditionEvaluationResult
import sh.pcx.ashlar.inventories.internal.service.ConditionEvaluator
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

/**
 * A group with conditions and worlds (groups.yml's staff_creative example) applies only to players
 * who meet its conditions: the world alone never selects it, whatever its priority.
 */
@DisplayName("Conditional groups bound to worlds")
class ConditionalWorldGroupTest {

    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val conditionEvaluator = mockk<ConditionEvaluator>()
    private val creative = mockk<World> { every { name } returns "creative" }
    private val staff = mockk<Player>(relaxed = true)
    private val member = mockk<Player>(relaxed = true)
    private lateinit var service: GroupService

    private fun result(matches: Boolean) =
        ConditionEvaluationResult(matches = matches, matchedConditions = emptyList(), failedConditions = emptyList())

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ConditionalWorldGroupTest"), false)
        every { plugin.configManager.mainConfig } returns MainConfig()
        every { plugin.serviceManager.conditionEvaluator } returns conditionEvaluator
        every { plugin.configManager.groupsConfig } returns GroupsConfig(
            groups = mapOf(
                "survival" to GroupConfig(worlds = listOf("world")),
                "creative" to GroupConfig(worlds = listOf("creative"), priority = 10),
                "staff_creative" to GroupConfig(
                    worlds = listOf("creative"),
                    priority = 25,
                    conditions = ConditionsConfig(permission = "xinventories.group.staff")
                ),
                "events" to GroupConfig(
                    patterns = listOf("event_.*"),
                    priority = 30,
                    conditions = ConditionsConfig(permission = "xinventories.group.events")
                )
            ),
            defaultGroup = "survival"
        )
        listOf(staff, member).forEach { p ->
            every { p.world } returns creative
            every { p.location } answers { Location(creative, 0.0, 64.0, 0.0) }
        }
        every { conditionEvaluator.evaluateConditions(staff, any()) } returns result(true)
        every { conditionEvaluator.evaluateConditions(member, any()) } returns result(false)
        service = GroupService(plugin)
        service.initialize()
    }

    @Test
    fun `a player who does not meet the conditions gets the world's plain group`() {
        assertEquals("creative", service.getGroupForPlayer(member).name)
    }

    @Test
    fun `a player who meets them gets the conditional group`() {
        assertEquals("staff_creative", service.getGroupForPlayer(staff).name)
    }

    @Test
    fun `the world's group never picks a conditional group`() {
        assertEquals("creative", service.getGroupForWorld("creative").name)
        assertEquals("survival", service.getGroupForWorld("event_1").name, "a conditional pattern group falls back to the default")
        assertEquals("survival", service.getGroupForPlayer(member, "event_1").name)
    }
}
