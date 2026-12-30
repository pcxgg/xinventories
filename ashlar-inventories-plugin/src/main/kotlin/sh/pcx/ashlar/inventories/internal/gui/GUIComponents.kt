package sh.pcx.ashlar.inventories.internal.gui

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.platform.stackOf
import sh.pcx.ashlar.inventories.internal.platform.withNotes
import sh.pcx.mortar.menus.Icon
import sh.pcx.mortar.menus.SlotClick
import java.util.Optional
import java.util.OptionalInt
import java.util.UUID

/** A click on a menu's button. Only plain and shift clicks of the two mouse buttons press one. */
class MenuClick(val player: Player, val slot: Int, val click: SlotClick, private val menus: GUIManager) {
    val isRightClick get() = click == SlotClick.RIGHT || click == SlotClick.SHIFT_RIGHT
    val isLeftClick get() = click == SlotClick.LEFT || click == SlotClick.SHIFT_LEFT
    val isShiftClick get() = click == SlotClick.SHIFT_LEFT || click == SlotClick.SHIFT_RIGHT

    /** Closes the menu. */
    fun close() = menus.close(player)
}

/** One slot of a menu: what it shows and, for a button, what a click does. */
class GUIItem private constructor(private val face: Face, val onClick: ((MenuClick) -> Unit)?) {

    internal constructor(made: Face.Made, onClick: ((MenuClick) -> Unit)?) : this(made as Face, onClick)

    /**
     * A stored item shown as it is (a copy, with its own tooltip), with [notes] under its lore,
     * set apart by a blank line when it has lore of its own.
     */
    constructor(stored: ItemStack, notes: Words? = null, onClick: ((MenuClick) -> Unit)? = null) :
        this(Face.Stored(stored.clone(), notes), onClick)

    /** This item with another click handler. */
    fun onClick(handler: (MenuClick) -> Unit) = GUIItem(face, handler)

    /** This slot as Mortar draws it for whoever [on] writes for. */
    fun icon(messages: () -> Writing): Icon = face.icon(messages)

    internal sealed interface Face {
        fun icon(writing: () -> Writing): Icon

        class Made(
            val material: Material, val amount: Int, val name: Words?, val lore: List<Words>, val head: UUID?
        ) : Face {
            override fun icon(writing: () -> Writing): Icon = Icon.Item(
                material.key.toString(), Optional.empty(), OptionalInt.empty(), Optional.ofNullable(head?.toString()), amount,
                Optional.ofNullable(name?.let { writing().text(it) }), lore.flatMap { writing().lines(it) }, false
            ).let {
                // Mortar writes an empty name as "" on Spigot, where that means "no name" and the client
                // shows the item's own ("Gray Stained Glass Pane"); the plugin's stack keeps it empty.
                if (name === Words.none) Icon.Platform(stackOf(it)) else it
            }
        }

        class Stored(val stack: ItemStack, val notes: Words?) : Face {
            override fun icon(writing: () -> Writing): Icon =
                Icon.Platform(if (notes == null) stack.clone() else stack.withNotes(writing().lines(notes)))
        }
    }
}

/** The buttons every menu shares. */
object GUIComponents {

    /** A pane without a name, for slots with nothing in them. */
    fun filler(material: Material = Material.GRAY_STAINED_GLASS_PANE): GUIItem =
        GUIItemBuilder(material).name(Words.none).build()

    fun backButton(onClick: (MenuClick) -> Unit): GUIItem = button(Material.ARROW, Words.of("gui-back"), onClick)

    fun closeButton(): GUIItem = button(Material.BARRIER, Words.of("gui-close")) { it.close() }

    fun previousPageButton(currentPage: Int, onClick: (MenuClick) -> Unit): GUIItem =
        page(Words.of("gui-previous-page"), currentPage, onClick)

    fun nextPageButton(currentPage: Int, onClick: (MenuClick) -> Unit): GUIItem = page(Words.of("gui-next-page"), currentPage, onClick)

    private fun page(name: Words, currentPage: Int, onClick: (MenuClick) -> Unit): GUIItem = GUIItemBuilder(Material.ARROW)
        .name(name)
        .lore(Words.of("gui-current-page", "page" to currentPage))
        .onClick(onClick)
        .build()

    private fun button(material: Material, name: Words, onClick: (MenuClick) -> Unit): GUIItem =
        GUIItemBuilder(material).name(name).onClick(onClick).build()
}

/** Builds a menu's own item: Mortar shows its name and lore and hides the game's tooltip lines. */
class GUIItemBuilder(private var material: Material = Material.STONE) {

    private var amount = 1
    private var name: Words? = null
    private val lore = mutableListOf<Words>()
    private var head: UUID? = null
    private var onClick: ((MenuClick) -> Unit)? = null

    fun material(material: Material) = apply { this.material = material }
    fun amount(amount: Int) = apply { this.amount = amount }
    fun name(name: Words) = apply { this.name = name }
    fun name(name: Words, shade: Shade) = apply { this.name = name or shade }
    fun name(name: String, shade: Shade = Shade.WHITE) = name(Words.plain(name), shade)

    /** The head of a player, as [Material.PLAYER_HEAD]. */
    fun head(player: UUID) = apply {
        material = Material.PLAYER_HEAD
        head = player
    }

    /** Lore: a line for each line of [words]; gray where it has no colour of its own. */
    fun lore(vararg words: Words) = apply { lore += words }
    fun lore(vararg lines: String) = apply { lines.forEach { lore += Words.plain(it) } }
    fun onClick(handler: (MenuClick) -> Unit) = apply { onClick = handler }

    fun build(): GUIItem = GUIItem(GUIItem.Face.Made(material, amount, name, lore.toList(), head), onClick)
}
