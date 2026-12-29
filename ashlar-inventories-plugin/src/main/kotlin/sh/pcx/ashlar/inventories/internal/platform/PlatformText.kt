package sh.pcx.ashlar.inventories.internal.platform

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.meta.ItemMeta

// Component-based calls for shared code. On Paper these are members of the Bukkit types; the main
// source set compiles against spigot-api, which does not have them, so calls like
// `sender.sendMessage(component)` there resolve to these extensions (import them) and go through
// the platform bridge. See ServerPlatform.

/** Sends [message] to this sender (Adventure on Paper, legacy text on Spigot). */
fun CommandSender.sendMessage(message: Component) = ServerPlatform.bridge.sendMessage(this, message)

/** Shows [message] above this player's hotbar. */
fun Player.sendActionBar(message: Component) = ServerPlatform.bridge.sendActionBar(this, message)

/** The item's custom name, or null when it has none. */
fun ItemMeta.displayName(): Component? = ServerPlatform.bridge.displayName(this)

/** Sets (or, with null, removes) the item's custom name. */
fun ItemMeta.displayName(name: Component?) = ServerPlatform.bridge.displayName(this, name)

/** A copy of the item's lore lines, or null when it has none. Change it and set it back with lore(lines). */
fun ItemMeta.lore(): MutableList<Component>? = ServerPlatform.bridge.lore(this)?.toMutableList()

/** Sets (or, with null, removes) the item's lore. */
fun ItemMeta.lore(lines: List<Component>?) = ServerPlatform.bridge.lore(this, lines)

/** Disconnects this player with [reason]. */
fun Player.kick(reason: Component) = ServerPlatform.bridge.kick(this, reason)

/** A chest-style inventory with a component title. */
fun createInventory(holder: InventoryHolder?, size: Int, title: Component): Inventory =
    ServerPlatform.bridge.createInventory(holder, size, title)

/** Sends [message] (a component or a builder) to this sender. */
fun CommandSender.sendMessage(message: ComponentLike) = ServerPlatform.bridge.sendMessage(this, message.asComponent())
