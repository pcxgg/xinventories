package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat

/**
 * Items a player holds outside their inventory: on the cursor, in the crafting grid, in an anvil. A save
 * reads the inventory only, so before one that is followed by another inventory (or by the server's end)
 * they are put back into it. Left where they are, they came along into the next group or gamemode.
 */
object LooseItems {

    /** Blocks whose slots hold the player's own items only while the window is open. */
    private val WORK_BLOCKS = setOf(
        InventoryType.ANVIL, InventoryType.ENCHANTING, InventoryType.GRINDSTONE, InventoryType.STONECUTTER,
        InventoryType.CARTOGRAPHY, InventoryType.LOOM, InventoryType.SMITHING, InventoryType.MERCHANT, InventoryType.BEACON
    )

    /** Puts them back into [player]'s inventory; what does not fit falls at their feet, as when a window closes. On their thread. */
    fun putBack(player: Player) {
        val loose = ArrayList<ItemStack>()
        val cursor = player.itemOnCursor
        if (!cursor.type.isAir) {
            loose += cursor.clone()
            player.setItemOnCursor(null)
        }
        val top = ApiShapeCompat.topInventory(player.openInventory)
        if (top is CraftingInventory) {
            val grid = top.matrix
            val inGrid = grid.filterNotNull().filter { !it.type.isAir }.map { it.clone() }
            if (inGrid.isNotEmpty()) {
                loose += inGrid
                top.matrix = arrayOfNulls(grid.size)
            }
        } else if (top != null && top.type in WORK_BLOCKS) {
            // The server gives back what lies in it.
            player.closeInventory()
        }
        if (loose.isEmpty()) return
        player.inventory.addItem(*loose.toTypedArray()).values.forEach { player.world.dropItem(player.location, it) }
        player.updateInventory()
    }

    /** Whether [item] still fits into [player]'s inventory. */
    fun fits(player: Player, item: ItemStack): Boolean =
        player.inventory.storageContents.sumOf { slot ->
            when {
                slot == null || slot.type.isAir -> item.maxStackSize
                slot.isSimilar(item) -> maxOf(0, slot.maxStackSize - slot.amount)
                else -> 0
            }
        } >= item.amount
}
