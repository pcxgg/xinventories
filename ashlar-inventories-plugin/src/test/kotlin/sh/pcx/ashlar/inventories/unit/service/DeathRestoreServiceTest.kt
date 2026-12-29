package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.addSavingPlayer
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SelfServiceConfig
import sh.pcx.ashlar.inventories.internal.hook.Charge
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService.Pickup
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService.Result
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger

/** /ashinv mine death: giving back what was lost at a death, never what was picked up. */
@DisplayName("Self-service death restore")
class DeathRestoreServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val inventoryService = mockk<InventoryService>(relaxed = true)
    private var config = MainConfig(selfService = SelfServiceConfig(deathRestoreEnabled = true, deathRestoreCooldownSeconds = 60, deathRestoreMaxAgeSeconds = 300))
    private var now = 1_000_000L
    private var economy: Charge? = null
    private val group = mutableMapOf<Player, String>()
    private lateinit var file: File

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("DeathRestoreServiceTest"), false)
        val mockPlugin = MockBukkit.createMockPlugin()
        file = File(tempDir.toFile(), "restored-deaths.txt")
        every { plugin.plugin } returns mockPlugin
        every { plugin.configManager.mainConfig } answers { config }
        every { plugin.serviceManager.inventoryService } returns inventoryService
        every { inventoryService.getCurrentGroup(any()) } answers { group[firstArg()] ?: "survival" }
        every { plugin.scheduler } returns mockk<PlatformScheduler>(relaxed = true) {
            every { runAsync(any()) } answers { firstArg<Runnable>().run(); TaskHandle { } }
        }
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun service() = DeathRestoreService(plugin, file, { economy }, { now }).also { it.initialize() }

    private fun player(): PlayerMock = server.addSavingPlayer().also { it.addAttachment(MockBukkit.createMockPlugin(), DeathRestoreService.PERMISSION, true) }

    private fun drops() = mutableListOf(ItemStack(Material.DIAMOND, 3), ItemStack(Material.IRON_INGOT, 10), ItemStack(Material.BREAD, 5))

    private fun PlayerMock.has(material: Material) = inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }

    @Test
    fun `everything nobody picked up comes back, and the rest of the drops can no longer be picked up`() {
        val service = service()
        val player = player()
        val drops = drops()
        service.onDeath(player, drops)

        // Someone picked up the iron; the diamonds and bread are still lying around.
        assertEquals(Pickup.ALLOWED, service.onPickup(drops[1]))
        assertEquals(Pickup.UNMARKED, service.onPickup(ItemStack(Material.IRON_INGOT)))

        val outcome = service.restore(player)
        assertEquals(Result.RESTORED, outcome.result)
        assertEquals("2", outcome.value)
        assertEquals(3, player.has(Material.DIAMOND))
        assertEquals(5, player.has(Material.BREAD))
        assertEquals(0, player.has(Material.IRON_INGOT))

        // The diamonds still on the ground would be a second copy.
        assertEquals(Pickup.BLOCKED, service.onPickup(drops[0]))
        assertEquals(Result.NOTHING_TO_RESTORE, service.restore(player).result)
    }

    @Test
    fun `restored items carry no mark and stack with ordinary items`() {
        val service = service()
        val player = player()
        service.onDeath(player, drops())
        service.restore(player)
        val diamonds = player.inventory.contents.filterNotNull().first { it.type == Material.DIAMOND }
        assertTrue(diamonds.isSimilar(ItemStack(Material.DIAMOND)))
    }

    @Test
    fun `a picked up stack loses its mark once in an inventory`() {
        val service = service()
        val player = player()
        val drops = drops()
        service.onDeath(player, drops)
        val other = server.addSavingPlayer()
        other.inventory.addItem(drops[0])
        assertTrue(!other.inventory.getItem(0)!!.isSimilar(ItemStack(Material.DIAMOND)))
        service.unmark(other.inventory)
        assertTrue(other.inventory.getItem(0)!!.isSimilar(ItemStack(Material.DIAMOND)))
    }

    @Test
    fun `restores are refused in another group, after the window, in the cooldown, without space`() {
        val service = service()
        val player = player()
        service.onDeath(player, drops())

        group[player] = "creative"
        assertEquals(Result.OTHER_GROUP, service.restore(player).result)
        assertEquals("survival", service.restore(player).value)
        group.remove(player)

        repeat(36) { player.inventory.setItem(it, ItemStack(Material.DIRT)) }
        val full = service.restore(player)
        assertEquals(Result.NO_SPACE, full.result)
        assertEquals("3", full.value)
        player.inventory.clear()

        now += 301_000
        assertEquals(Result.TOO_OLD, service.restore(player).result)

        now -= 301_000
        assertEquals(Result.RESTORED, service.restore(player).result)
        service.onDeath(player, drops())
        now += 30_000
        val cooldown = service.restore(player)
        assertEquals(Result.COOLDOWN, cooldown.result)
        assertEquals("30", cooldown.value)
    }

    @Test
    fun `a cost is charged once, and refused when it cannot be paid or there is no economy`() {
        config = config.copy(selfService = config.selfService.copy(deathRestoreCost = 25.0))
        val service = service()
        val player = player()
        service.onDeath(player, drops())

        assertEquals(Result.NO_ECONOMY, service.restore(player).result)
        var balance = 10.0
        economy = object : Charge {
            override fun withdraw(player: Player, amount: Double) = (balance >= amount).also { if (it) balance -= amount }
            override fun refund(player: Player, amount: Double) { balance += amount }
        }
        assertEquals(Result.CANNOT_PAY, service.restore(player).result)
        assertEquals(0, player.has(Material.DIAMOND))
        balance = 30.0
        val paid = service.restore(player)
        assertEquals(Result.RESTORED, paid.result)
        assertEquals(25.0, paid.cost)
        assertEquals(5.0, balance)
    }

    @Test
    fun `when everything was picked up there is nothing to restore and nothing is charged`() {
        val service = service()
        val player = player()
        val drops = drops()
        service.onDeath(player, drops)
        drops.forEach { service.onPickup(it) }
        assertEquals(Result.NOTHING_LEFT, service.restore(player).result)
    }

    @Test
    fun `nothing is tracked when the feature is off or the player lacks the permission`() {
        config = MainConfig()
        val service = service()
        val player = player()
        val drops = drops()
        service.onDeath(player, drops)
        assertEquals(Pickup.UNMARKED, service.onPickup(drops[0]))
        assertEquals(Result.DISABLED, service.restore(player).result)

        config = MainConfig(selfService = SelfServiceConfig(deathRestoreEnabled = true))
        val unpermitted = server.addSavingPlayer()
        val other = drops()
        service.onDeath(unpermitted, other)
        assertEquals(Pickup.UNMARKED, service.onPickup(other[0]))
        assertEquals(Result.NOTHING_TO_RESTORE, service.restore(unpermitted).result)
    }

    @Test
    fun `drops of a restored death stay blocked after a restart`() {
        val first = service()
        val player = player()
        val drops = drops()
        first.onDeath(player, drops)
        first.restore(player)

        val afterRestart = service()
        assertEquals(Pickup.BLOCKED, afterRestart.onPickup(drops[0]))
        // An unrestored death from before the restart is just items now.
        val other = drops()
        first.onDeath(server.addSavingPlayer().also { it.addAttachment(MockBukkit.createMockPlugin(), DeathRestoreService.PERMISSION, true) }, other)
        assertEquals(Pickup.ALLOWED, afterRestart.onPickup(other[0]))
    }

    @Test
    fun `a restore that cannot be written down gives nothing, takes no money and can be tried again`() {
        config = config.copy(selfService = config.selfService.copy(deathRestoreCost = 25.0))
        var balance = 30.0
        economy = object : Charge {
            override fun withdraw(player: Player, amount: Double) = (balance >= amount).also { if (it) balance -= amount }
            override fun refund(player: Player, amount: Double) { balance += amount }
        }
        val service = service()
        val player = player()
        val drops = drops()
        service.onDeath(player, drops)
        val inTheWay = File(file.path + ".tmp/x").also { it.parentFile.mkdirs(); it.writeText("") }

        assertEquals(Result.NOT_RECORDED, service.restore(player).result)
        assertEquals(0, player.has(Material.DIAMOND))
        assertEquals(30.0, balance)
        assertEquals(Pickup.ALLOWED, service.onPickup(drops[1]))

        inTheWay.parentFile.deleteRecursively()
        assertEquals(Result.RESTORED, service.restore(player).result)
        assertEquals(3, player.has(Material.DIAMOND))
        // Written before the items were given: a server killed now still blocks the dropped stacks.
        assertEquals(Pickup.BLOCKED, DeathRestoreService(plugin, file, { economy }, { now }).also { it.initialize() }.onPickup(drops[0]))
    }
}
