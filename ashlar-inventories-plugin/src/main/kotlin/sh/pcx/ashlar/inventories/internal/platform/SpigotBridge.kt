package sh.pcx.ashlar.inventories.internal.platform

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.md_5.bungee.api.ChatMessageType
import net.md_5.bungee.api.chat.TextComponent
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
import java.util.concurrent.CompletableFuture

/**
 * The Bukkit-API implementation, for Spigot and anything else without Paper's API. Components are
 * turned into legacy section-sign text (with hex colours), which the Bukkit API takes everywhere.
 * Click and hover actions in chat are dropped; the text itself is kept.
 */
object SpigotBridge : PlatformBridge {

    /** Section-sign text with hex colours in the `§x§r§r§g§g§b§b` form Bukkit reads. */
    val legacy: LegacyComponentSerializer = LegacyComponentSerializer.builder()
        .character(LegacyComponentSerializer.SECTION_CHAR)
        .hexColors()
        .useUnusualXRepeatedCharacterHexFormat()
        .build()

    override val kind: PlatformKind = PlatformKind.SPIGOT

    override fun sendMessage(sender: CommandSender, message: Component) {
        sender.sendMessage(legacy.serialize(message))
    }

    override fun sendActionBar(player: Player, message: Component) {
        @Suppress("DEPRECATION") // fromLegacyText: the form every supported Spigot has
        val text = TextComponent.fromLegacyText(legacy.serialize(message))
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, *text)
    }

    override fun displayName(meta: ItemMeta): Component? = when {
        !meta.hasDisplayName() -> null
        meta.displayName == EMPTY_NAME -> Component.empty()
        else -> legacy.deserialize(meta.displayName)
    }

    // An empty name (the menus' filler panes) is written as a lone reset code: Spigot takes ""
    // for "no name", and the client then shows the item's own name ("Gray Stained Glass Pane")
    // where Paper shows nothing.
    override fun displayName(meta: ItemMeta, name: Component?) {
        meta.setDisplayName(name?.let { legacy.serialize(it).ifEmpty { EMPTY_NAME } })
    }

    /** The legacy form of an empty, but present, item name. */
    const val EMPTY_NAME = "\u00a7r"

    override fun lore(meta: ItemMeta): List<Component>? =
        if (meta.hasLore()) meta.lore?.map { legacy.deserialize(it) } else null

    override fun lore(meta: ItemMeta, lines: List<Component>?) {
        meta.lore = lines?.map { legacy.serialize(it) }
    }

    override fun createInventory(holder: InventoryHolder?, size: Int, title: Component): Inventory =
        Bukkit.createInventory(holder, size, legacy.serialize(title))

    override fun kick(player: Player, reason: Component) {
        player.kickPlayer(legacy.serialize(reason))
    }

    override val supportsItemBytes: Boolean = false

    override fun itemToBytes(item: ItemStack): ByteArray =
        throw UnsupportedOperationException("Writing Paper's byte item format needs a Paper server")

    override fun itemFromBytes(bytes: ByteArray): ItemStack =
        throw UnsupportedOperationException("Reading Paper's byte item format needs a Paper server")

    /**
     * Always null: Spigot keeps no in-memory cache of players by name, and the alternative,
     * `Bukkit.getOfflinePlayers()`, reads every saved player file on the calling thread.
     * [sh.pcx.ashlar.inventories.internal.util.PlayerLookup] uses the plugin's own name index instead.
     */
    override fun cachedOfflinePlayer(name: String): OfflinePlayer? = null

    override fun minecraftVersion(): String = Bukkit.getBukkitVersion().substringBefore('-')

    override fun teleport(entity: Entity, location: Location): CompletableFuture<Boolean> =
        CompletableFuture.completedFuture(entity.teleport(location))

    override fun respawnLocation(player: Player): Location? = player.respawnLocation

    override fun locale(player: Player): String = player.locale.lowercase(java.util.Locale.ROOT)

    override fun limitations(): List<String> = listOf(
        "Chat messages are sent as plain coloured text: click and hover actions are not available.",
        "Importing MyWorlds player files needs Paper; Multiverse-Inventories items stored in " +
            "Paper's byte item format are skipped on import.",
        "storage.item-format paper-bytes is not available: items are stored in the bukkit format, and " +
            "records stored in Paper's byte format (by this plugin on a Paper server) cannot be read here; " +
            "they are left untouched."
    )
}
