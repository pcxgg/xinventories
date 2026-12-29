package sh.pcx.ashlar.inventories.testsupport

import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.messageLine
import sh.pcx.ashlar.inventories.internal.platform.stackOf

/** What each slot of this menu shows [viewer]. */
fun AbstractGUI.stacks(viewer: Player): Map<Int, ItemStack> = draw(viewer).icons.mapValues { stackOf(it.value) }

fun AbstractGUI.titleFor(viewer: Player): String = plain(messageLine(draw(viewer).title))

/** Every item name and lore line of this menu as [viewer] reads them. */
fun AbstractGUI.texts(viewer: Player): List<String> = stacks(viewer).toSortedMap().values.flatMap { item ->
    val meta = item.itemMeta ?: return@flatMap emptyList()
    listOfNotNull(meta.displayName()?.let(::plain)) + (meta.lore() ?: emptyList()).map(::plain)
}

/** The slot whose item [viewer] reads as [name]. */
fun AbstractGUI.slotOf(viewer: Player, name: String): Int =
    stacks(viewer).entries.firstOrNull { (_, item) -> item.itemMeta?.displayName()?.let(::plain) == name }?.key ?: error("no '$name' button")
