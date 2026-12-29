package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.mockk
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.menu.SelfViewGUI
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

/** The read-only view of a player's own inventory in another group (/ashinv mine view). */
@DisplayName("Self-service inventory view")
class SelfViewGUITest {

    private lateinit var server: ServerMock
    private lateinit var manager: GUIManager
    private val plugin = mockk<MockedPlugin>(relaxed = true)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("SelfViewGUITest"), false)
        manager = GUIManager(plugin)
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun data(): PlayerData = PlayerData(java.util.UUID.randomUUID(), "Alex", "creative", GameMode.SURVIVAL).apply {
        mainInventory[0] = ItemStack(Material.DIAMOND, 5)
        mainInventory[35] = ItemStack(Material.STONE, 64)
        armorInventory[3] = ItemStack(Material.DIAMOND_HELMET)
        offhand = ItemStack(Material.SHIELD)
    }

    @Test
    fun `stored items are shown in place, as copies`() {
        val stored = data()
        val inv = SelfViewGUI(plugin, Component.text("x"), stored).createInventory(server.addPlayer())
        assertEquals(Material.DIAMOND, inv.getItem(0)!!.type)
        assertEquals(5, inv.getItem(0)!!.amount)
        assertEquals(Material.STONE, inv.getItem(35)!!.type)
        assertEquals(Material.DIAMOND_HELMET, inv.getItem(39)!!.type)
        assertEquals(Material.SHIELD, inv.getItem(40)!!.type)
        assertEquals(Material.BARRIER, inv.getItem(49)!!.type)
        assertNotSame(stored.mainInventory[0], inv.getItem(0))
    }

    @Test
    fun `no click, drop, swap or drag can take an item out`() {
        val player = server.addPlayer()
        val gui = SelfViewGUI(plugin, Component.text("x"), data())
        assertTrue(gui.editableSlots().isEmpty())
        val view = player.openInventory(gui.createInventory(player))!!
        val attempts = listOf(
            InventoryAction.PICKUP_ALL to ClickType.LEFT,
            InventoryAction.PICKUP_HALF to ClickType.RIGHT,
            InventoryAction.MOVE_TO_OTHER_INVENTORY to ClickType.SHIFT_LEFT,
            InventoryAction.HOTBAR_SWAP to ClickType.NUMBER_KEY,
            InventoryAction.DROP_ALL_SLOT to ClickType.CONTROL_DROP,
            InventoryAction.DROP_ONE_SLOT to ClickType.DROP,
            InventoryAction.CLONE_STACK to ClickType.MIDDLE,
            InventoryAction.COLLECT_TO_CURSOR to ClickType.DOUBLE_CLICK
        )
        for ((action, click) in attempts) {
            val event = InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, 0, click, action)
            manager.onInventoryClick(event)
            assertTrue(event.isCancelled, "$action on a shown item must be cancelled")
        }
        // Shift-clicking an own item would push it into the view.
        val fromBelow = InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, 60, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY)
        manager.onInventoryClick(fromBelow)
        assertTrue(fromBelow.isCancelled)

        val drag = InventoryDragEvent(view, null, ItemStack(Material.DIRT), false, mapOf(0 to ItemStack(Material.DIRT)))
        manager.onInventoryDrag(drag)
        assertTrue(drag.isCancelled)
        assertEquals(Material.DIAMOND, view.topInventory.getItem(0)!!.type)
    }
}
