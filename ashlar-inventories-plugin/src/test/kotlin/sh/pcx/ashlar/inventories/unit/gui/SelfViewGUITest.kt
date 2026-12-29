package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.mockk
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.menu.SelfViewGUI
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.stacks
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import sh.pcx.mortar.menus.SlotClick

/** The read-only view of a player's own inventory in another group (/ashinv mine view). */
@DisplayName("Self-service inventory view")
class SelfViewGUITest {

    private lateinit var server: ServerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        plugin.useRealMessages()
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
        val shown = SelfViewGUI(plugin, Words.plain("x"), stored).stacks(server.addPlayer())
        assertEquals(ItemStack(Material.DIAMOND, 5), shown[0])
        assertEquals(Material.STONE, shown[35]!!.type)
        assertEquals(Material.DIAMOND_HELMET, shown[39]!!.type)
        assertEquals(Material.SHIELD, shown[40]!!.type)
        assertEquals(Material.BARRIER, shown[49]!!.type)
        assertNotSame(stored.mainInventory[0], shown[0])
    }

    /** Mortar cancels every click in a menu; what a menu can add to that is a button, and an item is none. */
    @Test
    fun `no click on a stored item does anything`() {
        val player = server.addPlayer()
        val gui = SelfViewGUI(plugin, Words.plain("x"), data())
        assertEquals(setOf(49), gui.draw(player).buttons)
        for (slot in 0..40) for (click in SlotClick.entries) assertFalse(gui.press(player, slot, click), "$click on $slot")
    }
}
