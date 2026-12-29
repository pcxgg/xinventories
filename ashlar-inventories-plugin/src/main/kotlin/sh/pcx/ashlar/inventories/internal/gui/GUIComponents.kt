package sh.pcx.ashlar.inventories.internal.gui

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * Hides what the game adds to a menu button's tooltip by itself, so only its name and lore show:
 * attribute lines ("When in Main Hand: 2 Attack Damage"), enchantments, potion effects, dye,
 * trims, the "can break" lists and the like. Every flag the running server knows is set: on
 * 1.20.5 to 1.21.4 HIDE_ATTRIBUTES also hides the item's default attributes (the server writes an
 * empty, hidden attribute list for it), from 1.21.5 it hides the attribute component itself.
 * Not for a player's own items shown as they are (inventory views, previews): those keep their
 * real tooltip.
 */
fun ItemMeta.hideDefaultTooltip(): ItemMeta = apply { addItemFlags(*ItemFlag.values()) }

/**
 * Common GUI components and item builders.
 */
object GUIComponents {

    /**
     * Creates a filler item (typically gray stained glass pane).
     */
    fun filler(material: Material = Material.GRAY_STAINED_GLASS_PANE): GUIItem {
        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(Component.empty())
        item.itemMeta = meta
        return GUIItem(item)
    }

    /**
     * Creates a back button.
     */
    fun backButton(messages: MessageService, onClick: () -> Unit): GUIItem {
        val item = ItemStack(Material.ARROW)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-back").decoration(TextDecoration.ITALIC, false))
        item.itemMeta = meta
        return GUIItem(item) { onClick() }
    }

    /**
     * Creates a close button.
     */
    fun closeButton(messages: MessageService): GUIItem {
        val item = ItemStack(Material.BARRIER)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-close").decoration(TextDecoration.ITALIC, false))
        item.itemMeta = meta
        return GUIItem(item) { event ->
            event.whoClicked.closeInventory()
        }
    }

    /**
     * Creates a previous page button.
     */
    fun previousPageButton(messages: MessageService, currentPage: Int, onClick: () -> Unit): GUIItem {
        val item = ItemStack(Material.ARROW)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-previous-page").decoration(TextDecoration.ITALIC, false))
        meta.lore(listOf(
            messages.get("gui-current-page", "page" to currentPage.toString())
                .colorIfAbsent(NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)
        ))
        item.itemMeta = meta
        return GUIItem(item) { onClick() }
    }

    /**
     * Creates a next page button.
     */
    fun nextPageButton(messages: MessageService, currentPage: Int, onClick: () -> Unit): GUIItem {
        val item = ItemStack(Material.ARROW)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-next-page").decoration(TextDecoration.ITALIC, false))
        meta.lore(listOf(
            messages.get("gui-current-page", "page" to currentPage.toString())
                .colorIfAbsent(NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)
        ))
        item.itemMeta = meta
        return GUIItem(item) { onClick() }
    }

    /**
     * Creates a confirmation button.
     */
    fun confirmButton(messages: MessageService, onClick: () -> Unit): GUIItem {
        val item = ItemStack(Material.LIME_WOOL)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-confirm").decoration(TextDecoration.ITALIC, false))
        item.itemMeta = meta
        return GUIItem(item) { onClick() }
    }

    /**
     * Creates a cancel button.
     */
    fun cancelButton(messages: MessageService, onClick: () -> Unit): GUIItem {
        val item = ItemStack(Material.RED_WOOL)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(messages.get("gui-cancel").decoration(TextDecoration.ITALIC, false))
        item.itemMeta = meta
        return GUIItem(item) { onClick() }
    }

    /**
     * Creates an info item.
     */
    fun infoItem(name: Component, vararg lore: Component): GUIItem {
        val item = ItemStack(Material.PAPER)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(name.decoration(TextDecoration.ITALIC, false))
        meta.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
        item.itemMeta = meta
        return GUIItem(item)
    }
}

/**
 * Builder for creating custom GUI items.
 */
class GUIItemBuilder(private var material: Material = Material.STONE) {

    private var amount: Int = 1
    private var displayName: Component? = null
    private var lore: MutableList<Component> = mutableListOf()
    private var customModelData: Int? = null
    private var onClick: ((org.bukkit.event.inventory.InventoryClickEvent) -> Unit)? = null

    fun material(material: Material) = apply { this.material = material }
    fun amount(amount: Int) = apply { this.amount = amount }
    fun name(name: Component) = apply { this.displayName = name }
    fun name(name: String, color: NamedTextColor = NamedTextColor.WHITE) = apply {
        this.displayName = Component.text(name)
            .color(color)
            .decoration(TextDecoration.ITALIC, false)
    }
    fun lore(vararg lines: Component) = apply { this.lore.addAll(lines) }
    fun lore(vararg lines: String) = apply {
        lines.forEach { line ->
            this.lore.add(
                Component.text(line)
                    .color(NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)
            )
        }
    }
    /** Lore lines from the messages files ([sh.pcx.ashlar.inventories.internal.service.MessageService.lines]); a line without a colour of its own is gray. */
    fun lore(lines: List<Component>) = apply {
        lines.forEach { this.lore.add(it.colorIfAbsent(NamedTextColor.GRAY)) }
    }
    fun customModelData(data: Int) = apply { this.customModelData = data }
    fun onClick(handler: (org.bukkit.event.inventory.InventoryClickEvent) -> Unit) = apply {
        this.onClick = handler
    }

    fun build(): GUIItem {
        val item = ItemStack(material, amount)
        val meta = item.itemMeta!!.hideDefaultTooltip()

        displayName?.let { meta.displayName(it.decoration(TextDecoration.ITALIC, false)) }

        if (lore.isNotEmpty()) {
            meta.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
        }

        customModelData?.let { meta.setCustomModelData(it) }

        item.itemMeta = meta
        return GUIItem(item, onClick)
    }
}
