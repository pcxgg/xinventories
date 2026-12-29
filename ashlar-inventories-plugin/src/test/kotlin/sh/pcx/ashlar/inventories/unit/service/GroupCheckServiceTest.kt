package sh.pcx.ashlar.inventories.unit.service

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent.SwitchReason
import sh.pcx.ashlar.inventories.internal.config.GroupChecksConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.GroupConditions
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.service.GroupCheckService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/** Debounced region checks and condition rechecks of [GroupCheckService]. */
@DisplayName("Group checks while players stay in one world")
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
class GroupCheckServiceTest {

    /** Delayed entity tasks wait here until [runDue] (a hand-driven clock in ticks). */
    private class FakeScheduler : PlatformScheduler by mockk(relaxed = true) {
        var now = 0L
        val tasks = mutableListOf<Triple<Long, Runnable, BooleanArray>>()
        val timers = mutableListOf<Pair<Long, Runnable>>()

        override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle {
            val cancelled = BooleanArray(1)
            tasks += Triple(now + delayTicks, task, cancelled)
            return TaskHandle { cancelled[0] = true }
        }

        override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle {
            val entry = periodTicks to task
            timers += entry
            return TaskHandle { timers.remove(entry) }
        }

        fun advance(ticks: Long) {
            now += ticks
            val due = tasks.filter { it.first <= now }
            tasks.removeAll(due)
            due.filterNot { it.third[0] }.forEach { it.second.run() }
        }
    }

    private val scheduler = FakeScheduler()
    private var config = MainConfig(groupChecks = GroupChecksConfig(regionDebounceTicks = 10))
    private val regions = mutableMapOf<Int, Set<String>>() // block x -> regions there
    private val groupService = mockk<GroupService>(relaxed = true)
    private val inventoryService = mockk<InventoryService>(relaxed = true)
    private val world = mockk<World>(relaxed = true)
    private val player = mockk<Player>(relaxed = true)
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private lateinit var checks: GroupCheckService

    private fun at(x: Int) = Location(world, x.toDouble(), 64.0, 0.0)

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("GroupCheckServiceTest"), false)
        every { player.uniqueId } returns UUID.randomUUID()
        every { player.isOnline } returns true
        every { player.location } returns at(0)
        every { groupService.hasActiveRegionGroups() } returns true
        every { groupService.regionsAt(any()) } answers { regions[firstArg<Location>().blockX].orEmpty() }
        every { plugin.scheduler } returns scheduler
        every { plugin.scope } returns GlobalScope
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.configManager.mainConfig } answers { config }
        every { plugin.serviceManager.groupService } returns groupService
        every { plugin.serviceManager.inventoryService } returns inventoryService
        every { plugin.plugin.server.onlinePlayers } returns listOf(player)
        coEvery { inventoryService.reevaluateGroup(any(), any()) } returns true
        checks = GroupCheckService(plugin)
    }

    @Test
    fun `entering a region checks the group once the debounce has passed`() {
        regions[5] = setOf("arena")
        checks.onArrived(player)
        checks.onMoved(player, at(5))
        scheduler.advance(9)
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
        scheduler.advance(1)
        coVerify(exactly = 1) { inventoryService.reevaluateGroup(player, SwitchReason.REGION) }
    }

    @Test
    fun `crossing back and forth within the debounce checks only once, after the last crossing`() {
        regions[5] = setOf("arena")
        checks.onArrived(player)
        checks.onMoved(player, at(5))
        scheduler.advance(4)
        checks.onMoved(player, at(4))
        scheduler.advance(4)
        checks.onMoved(player, at(5))
        scheduler.advance(9)
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
        scheduler.advance(1)
        coVerify(exactly = 1) { inventoryService.reevaluateGroup(player, SwitchReason.REGION) }
    }

    @Test
    fun `moving within the same regions schedules nothing`() {
        regions[5] = setOf("arena")
        regions[6] = setOf("arena")
        checks.onArrived(player)
        checks.onMoved(player, at(1))
        checks.onMoved(player, at(2))
        scheduler.advance(100)
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
    }

    @Test
    fun `without region groups movement is ignored`() {
        every { groupService.hasActiveRegionGroups() } returns false
        regions[5] = setOf("arena")
        checks.onMoved(player, at(5))
        scheduler.advance(100)
        verify(exactly = 0) { groupService.regionsAt(any()) }
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
    }

    @Test
    fun `a pending check is dropped when the player quits`() {
        regions[5] = setOf("arena")
        checks.onArrived(player)
        checks.onMoved(player, at(5))
        checks.forget(player.uniqueId)
        scheduler.advance(100)
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
    }

    @Test
    fun `condition rechecks run on the configured interval and skip players being switched`() {
        every { groupService.getAllGroups() } returns listOf(
            Group("vip", conditions = GroupConditions(permission = "group.vip"))
        )
        checks.start()
        assert(scheduler.timers.isEmpty()) { "no timer while condition-recheck-seconds is 0" }

        config = MainConfig(groupChecks = GroupChecksConfig(conditionRecheckSeconds = 30))
        checks.reload()
        assert(scheduler.timers.single().first == 600L)

        every { inventoryService.isSwitching(player.uniqueId) } returns true
        scheduler.timers.single().second.run()
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }

        every { inventoryService.isSwitching(player.uniqueId) } returns false
        scheduler.timers.single().second.run()
        coVerify(exactly = 1) { inventoryService.reevaluateGroup(player, SwitchReason.CONDITION) }
        verify { plugin.serviceManager.conditionEvaluator.invalidateCache(player.uniqueId) }
    }

    @Test
    fun `condition rechecks do nothing when no group has conditions`() {
        every { groupService.getAllGroups() } returns listOf(Group("plain"))
        config = MainConfig(groupChecks = GroupChecksConfig(conditionRecheckSeconds = 5))
        checks.start()
        scheduler.timers.single().second.run()
        coVerify(exactly = 0) { inventoryService.reevaluateGroup(any(), any()) }
    }
}
