package sh.pcx.ashlar.inventories.integration.listener

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Material
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.entity.Zombie
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
import sh.pcx.ashlar.inventories.internal.listener.DeathRestoreListener
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService.Result
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger

/**
 * The death-restore pickup handlers through the server's event dispatch: a pickup only counts as
 * claimed when nothing cancelled it, and a mob that picks up a marked stack ends up holding it
 * without the mark.
 */
@DisplayName("Death restore pickups")
class DeathRestoreListenerTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var mockPlugin: org.bukkit.plugin.java.JavaPlugin
    private lateinit var service: DeathRestoreService
    private var cancelPickups = false

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("DeathRestoreListenerTest"), false)
        mockPlugin = MockBukkit.createMockPlugin()
        val inventoryService = mockk<InventoryService>(relaxed = true) {
            every { getCurrentGroup(any()) } returns "survival"
        }
        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.plugin } returns mockPlugin
        every { plugin.configManager.mainConfig } returns
            MainConfig(selfService = SelfServiceConfig(deathRestoreEnabled = true, deathRestoreMaxAgeSeconds = 300))
        every { plugin.serviceManager.inventoryService } returns inventoryService
        // Delayed entity tasks run at once: the picker already holds the stack in these tests.
        every { plugin.scheduler } returns mockk<PlatformScheduler>(relaxed = true) {
            every { runAsync(any()) } answers { firstArg<Runnable>().run(); TaskHandle { } }
            every { runForEntityLater(any<Entity>(), any(), any(), any()) } answers { arg<Runnable>(3).run(); TaskHandle { } }
        }
        service = DeathRestoreService(plugin, File(tempDir.toFile(), "restored.txt")).also { it.initialize() }
        every { plugin.serviceManager.deathRestoreService } returns service
        server.pluginManager.registerEvents(DeathRestoreListener(plugin), mockPlugin)
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler(priority = EventPriority.HIGH)
            fun cancel(event: EntityPickupItemEvent) {
                if (cancelPickups) event.isCancelled = true
            }
        }, mockPlugin)
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun owner(): PlayerMock =
        server.addSavingPlayer().also { it.addAttachment(mockPlugin, DeathRestoreService.PERMISSION, true) }

    private fun marked(owner: Player): ItemStack {
        val drops = mutableListOf(ItemStack(Material.DIAMOND, 3))
        service.onDeath(owner, drops)
        return drops[0]
    }

    private fun PlayerMock.has(material: Material) =
        inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }

    @Test
    @DisplayName("a cancelled pickup is not counted as claimed")
    fun cancelledPickupNotClaimed() {
        val owner = owner()
        val stack = marked(owner)
        val item = owner.world.dropItem(owner.location, stack)
        cancelPickups = true

        val event = EntityPickupItemEvent(server.addSavingPlayer(), item, 0)
        server.pluginManager.callEvent(event)

        assertTrue(event.isCancelled)
        assertEquals(Result.RESTORED, service.restore(owner).result, "the stack is still lost, so it comes back")
        assertEquals(3, owner.has(Material.DIAMOND))
    }

    @Test
    @DisplayName("a mob that picks up a marked stack holds it unmarked, and the stack is not given back")
    fun mobPickupUnmarked() {
        val owner = owner()
        val stack = marked(owner)
        val item = owner.world.dropItem(owner.location, stack)
        val zombie = owner.world.spawn(owner.location, Zombie::class.java)

        // MockBukkit does not move the stack; the server puts it in the mob's hand, which is where
        // the delayed unmark (run at once here) finds it.
        zombie.equipment.setItem(EquipmentSlot.HAND, stack.clone())
        val event = EntityPickupItemEvent(zombie, item, 0)
        server.pluginManager.callEvent(event)

        assertFalse(event.isCancelled)
        assertTrue(zombie.equipment.itemInMainHand.isSimilar(ItemStack(Material.DIAMOND)), "the mark is gone")
        assertEquals(Result.NOTHING_LEFT, service.restore(owner).result, "the mob has it: nothing to give back")
        assertEquals(DeathRestoreService.Pickup.UNMARKED, service.check(zombie.equipment.itemInMainHand))
    }
}
