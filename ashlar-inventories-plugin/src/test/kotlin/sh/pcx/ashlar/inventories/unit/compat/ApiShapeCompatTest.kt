package sh.pcx.ashlar.inventories.unit.compat

import io.mockk.every
import io.mockk.mockk
import org.bukkit.attribute.Attribute
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryView
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat

@DisplayName("ApiShapeCompat")
class ApiShapeCompatTest {

    @Test
    fun `inventory view calls reach the view`() {
        val view = mockk<InventoryView>()
        val inventory = mockk<Inventory>()
        every { view.convertSlot(40) } returns 4
        every { view.getInventory(40) } returns inventory

        assertEquals(4, ApiShapeCompat.convertSlot(view, 40))
        assertSame(inventory, ApiShapeCompat.inventoryAt(view, 40))
    }

    @Test
    fun `exceptions thrown by the view are not wrapped`() {
        val view = mockk<InventoryView>()
        every { view.convertSlot(any()) } throws IndexOutOfBoundsException("slot")
        val thrown = runCatching { ApiShapeCompat.convertSlot(view, 99) }.exceptionOrNull()
        assertEquals(IndexOutOfBoundsException::class, thrown!!::class)
    }

    @Test
    fun `attribute names come from the interface name method`() {
        val attribute = mockk<Attribute>()
        every { attribute.name() } returns "MAX_HEALTH"
        assertEquals("MAX_HEALTH", ApiShapeCompat.name(attribute))
    }
}
