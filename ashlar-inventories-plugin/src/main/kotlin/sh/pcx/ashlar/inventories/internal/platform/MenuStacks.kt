package sh.pcx.ashlar.inventories.internal.platform

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.util.miniMessage
import sh.pcx.mortar.menus.Icon
import sh.pcx.mortar.menus.Text

/** [text] of a menu as a component. */
fun messageLine(text: Text): Component = when (text) {
    is Text.Mini -> miniMessage.deserialize(
        text.miniMessage, TagResolver.resolver(text.unparsed.map { (name, value) -> Placeholder.unparsed(name, value) })
    )
    is Text.Plain -> Component.text(text.text)
    else -> throw IllegalArgumentException("a stored item's notes are MiniMessage or plain text, not $text")
}

/** One line of lore a menu adds: gray unless it has a colour of its own, never italic. */
fun loreLine(text: Text): Component = messageLine(text).colorIfAbsent(NamedTextColor.GRAY).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)

/**
 * A copy of this stored item for a menu to show, with [notes] under its own lore (after a blank
 * line when it has any). Never handed to a player: the item's lore is what they had.
 */
fun ItemStack.withNotes(notes: List<Text>): ItemStack {
    val shown = clone()
    val meta = shown.itemMeta ?: return shown
    val lore = meta.lore() ?: mutableListOf()
    if (lore.isNotEmpty()) lore += Component.empty()
    notes.mapTo(lore, ::loreLine)
    meta.lore(lore)
    shown.itemMeta = meta
    return shown
}

/** The name someone gave this item, without its formatting; null when it has none. */
fun ItemStack.customName(): String? =
    itemMeta?.displayName()?.let { PlainTextComponentSerializer.plainText().serialize(it) }

/** An item of a menu as an item of a chest that is not Mortar's: what Mortar makes of the same [icon]. */
fun stackOf(icon: Icon): ItemStack = when (icon) {
    is Icon.Platform -> (icon.stack as ItemStack).clone()
    is Icon.Item -> ItemStack(Material.matchMaterial(icon.material) ?: Material.STONE, icon.amount).also { stack ->
        stack.itemMeta = stack.itemMeta?.also { meta ->
            meta.addItemFlags(*ItemFlag.values())
            meta.displayName(icon.name.map { messageLine(it).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) }.orElse(null))
            meta.lore(icon.lore.map(::loreLine))
        }
    }
    else -> throw IllegalArgumentException("not an item of this plugin's menus: $icon")
}
