package sh.pcx.ashlar.inventories.internal.platform.paper

import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.PlatformKind
import java.util.concurrent.CompletableFuture

/**
 * Paper's (and Folia's) API: Adventure-native senders and items, async teleports, the byte item
 * format. Loaded by name from ServerPlatform only when the server has Paper's API.
 */
class PaperBridge(override val kind: PlatformKind) : PlatformBridge {

    override fun sendMessage(sender: CommandSender, message: Component) = sender.sendMessage(message)

    override fun sendActionBar(player: Player, message: Component) = player.sendActionBar(message)

    override fun displayName(meta: ItemMeta): Component? = meta.displayName()

    override fun displayName(meta: ItemMeta, name: Component?) = meta.displayName(name)

    override fun lore(meta: ItemMeta): List<Component>? = meta.lore()

    override fun lore(meta: ItemMeta, lines: List<Component>?) = meta.lore(lines)

    override fun createInventory(holder: InventoryHolder?, size: Int, title: Component): Inventory =
        Bukkit.createInventory(holder, size, title)

    override fun kick(player: Player, reason: Component) = player.kick(reason)

    override val supportsItemBytes: Boolean = true

    override fun itemToBytes(item: ItemStack): ByteArray = item.serializeAsBytes()

    override fun itemFromBytes(bytes: ByteArray): ItemStack = ItemStack.deserializeBytes(bytes)

    override fun cachedOfflinePlayer(name: String): OfflinePlayer? = Bukkit.getOfflinePlayerIfCached(name)

    override fun minecraftVersion(): String = Bukkit.getMinecraftVersion()

    override fun teleport(entity: Entity, location: Location): CompletableFuture<Boolean> =
        entity.teleportAsync(location)

    // getPotentialRespawnLocation is newer than 1.20.6; this older name reaches it on newer Paper.
    @Suppress("DEPRECATION")
    override fun respawnLocation(player: Player): Location? = player.potentialBedLocation

    // Paper's own accessor; Player.getLocale() is deprecated there.
    override fun locale(player: Player): String = player.locale().toString().lowercase(java.util.Locale.ROOT)

    override fun limitations(): List<String> = emptyList()
}
