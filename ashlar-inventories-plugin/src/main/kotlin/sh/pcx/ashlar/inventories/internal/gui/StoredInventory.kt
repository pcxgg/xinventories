package sh.pcx.ashlar.inventories.internal.gui

import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.model.PlayerData

/**
 * One slot of a stored inventory as every menu lays it out: 0-35 as in the player's inventory
 * (hotbar first), 36-39 boots to helmet, 40 the offhand.
 */
class StoredSlot private constructor(val slot: Int, private val empty: Worn?, private val read: (PlayerData) -> ItemStack?) {

    /** What [data] holds here; null when nothing. */
    fun of(data: PlayerData?): ItemStack? = data?.let(read)?.takeUnless { it.type.isAir }

    /** What stands here while nothing is worn or held; null for a slot of the inventory. */
    fun placeholder(viewOnly: Boolean = false): GUIItem? = empty?.let {
        GUIItemBuilder(it.material).apply {
            if (viewOnly) name(it.viewOnly).lore(Words.of("gui-editor-armor-not-editable")) else name(it.name)
        }.build()
    }

    private class Worn(val material: Material, val name: Words, val viewOnly: Words)

    companion object {
        const val MAIN = 36
        const val OFFHAND = 40

        private val WORN = listOf(
            Worn(Material.LEATHER_BOOTS, Words.of("gui-empty-boots"), Words.of("gui-editor-view-only-boots")),
            Worn(Material.LEATHER_LEGGINGS, Words.of("gui-empty-leggings"), Words.of("gui-editor-view-only-leggings")),
            Worn(Material.LEATHER_CHESTPLATE, Words.of("gui-empty-chestplate"), Words.of("gui-editor-view-only-chestplate")),
            Worn(Material.LEATHER_HELMET, Words.of("gui-empty-helmet"), Words.of("gui-editor-view-only-helmet"))
        )

        val all: List<StoredSlot> = (0 until MAIN).map { i -> StoredSlot(i, null) { it.mainInventory[i] } } +
            WORN.mapIndexed { i, piece -> StoredSlot(MAIN + i, piece) { it.armorInventory[i] } } +
            StoredSlot(OFFHAND, Worn(Material.SHIELD, Words.of("gui-empty-offhand"), Words.of("gui-editor-view-only-offhand"))) { it.offhand }
    }
}
