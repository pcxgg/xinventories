package sh.pcx.ashlar.inventories.internal.platform

import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.concurrent.CompletableFuture

/** The server software the plugin runs on, from the API it offers (not its brand string). */
enum class PlatformKind(val displayName: String) {
    /** Bukkit API only (Spigot, CraftBukkit): no Adventure on the server, no region schedulers. */
    SPIGOT("Spigot"),

    /** Paper's API (Adventure-native senders and items, async teleports), one main thread. */
    PAPER("Paper"),

    /** Paper's API on Folia: regions tick on their own threads. */
    FOLIA("Folia")
}

/**
 * The calls whose API differs between Spigot and Paper. Shared code goes through this (mostly via
 * the extension functions in PlatformText.kt) and never calls Paper-only API directly: the main
 * source set compiles against spigot-api, so such a call does not compile. The Paper
 * implementation lives in the `paper` source set and is loaded by [ServerPlatform] by name.
 */
interface PlatformBridge {
    val kind: PlatformKind

    fun sendMessage(sender: CommandSender, message: Component)
    fun sendActionBar(player: Player, message: Component)
    fun displayName(meta: ItemMeta): Component?
    fun displayName(meta: ItemMeta, name: Component?)
    fun lore(meta: ItemMeta): List<Component>?
    fun lore(meta: ItemMeta, lines: List<Component>?)
    fun createInventory(holder: InventoryHolder?, size: Int, title: Component): Inventory
    fun kick(player: Player, reason: Component)

    /** Whether [itemToBytes] and [itemFromBytes] work here (Paper's byte item format). */
    val supportsItemBytes: Boolean

    /**
     * Writes [item] with Paper's `ItemStack.serializeAsBytes`: the item's components plus the data
     * version, so a newer server upgrades it when it reads it back.
     * @throws UnsupportedOperationException where [supportsItemBytes] is false
     */
    fun itemToBytes(item: ItemStack): ByteArray

    /**
     * Reads an item written by Paper's `ItemStack.serializeAsBytes`.
     * @throws UnsupportedOperationException where [supportsItemBytes] is false
     */
    fun itemFromBytes(bytes: ByteArray): ItemStack

    /**
     * A known offline player by name from the server's in-memory cache, without a web lookup or a
     * disk read; null when the server has no such cache entry (always on Spigot, which has none).
     */
    fun cachedOfflinePlayer(name: String): OfflinePlayer?

    /** The Minecraft version, e.g. "1.21.4" or "26.3". */
    fun minecraftVersion(): String

    /**
     * Teleports [entity]. Asynchronous where the server supports it (required across regions on
     * Folia); completes with whether it happened.
     */
    fun teleport(entity: Entity, location: Location): CompletableFuture<Boolean>

    /**
     * Where [player] respawns (bed, anchor or a set spawn point), without loading its chunk where
     * the server can tell (Paper: the stored point itself); null when they have none.
     */
    fun respawnLocation(player: Player): Location?

    /**
     * The language [player]'s client is set to, as Minecraft names it ("en_us", "de_de"), lower
     * case. On the player's thread.
     */
    fun locale(player: Player): String

    /** What does not work, or works with less, on this platform; logged at startup. */
    fun limitations(): List<String>
}

/**
 * Finds out which platform the server is and hands out its [PlatformBridge].
 *
 * Paper is recognised by its Adventure-native senders (CommandSender is an Adventure Audience),
 * Folia by its regionised server class. The Paper bridge is loaded by class name only then, so
 * Spigot never loads a class that refers to Paper-only API.
 */
object ServerPlatform {

    const val PAPER_BRIDGE_CLASS = "sh.pcx.ashlar.inventories.internal.platform.paper.PaperBridge"
    private const val FOLIA_CLASS = "io.papermc.paper.threadedregions.RegionizedServer"
    private const val AUDIENCE_CLASS = "net.kyori.adventure.audience.Audience"

    @Volatile
    private var override: PlatformBridge? = null

    private val detected: PlatformBridge by lazy { load(detectKind()) }

    /** The bridge for this server. */
    val bridge: PlatformBridge
        get() = override ?: detected

    val kind: PlatformKind
        get() = bridge.kind

    /** Logs the platform and, as warnings, what does not work on it. */
    fun logStartup() {
        val bridge = bridge
        Logging.info("Running on ${bridge.kind.displayName}")
        bridge.limitations().forEach { Logging.warning("${bridge.kind.displayName}: $it") }
    }

    /** Replaces the detected bridge (tests); null restores detection. */
    fun override(bridge: PlatformBridge?) {
        override = bridge
    }

    /** Which platform the classes on [loader] describe. */
    fun detectKind(loader: ClassLoader = ServerPlatform::class.java.classLoader): PlatformKind {
        val paperApi = try {
            Class.forName(AUDIENCE_CLASS, false, loader).isAssignableFrom(CommandSender::class.java)
        } catch (_: ClassNotFoundException) {
            false
        } catch (_: LinkageError) {
            false
        }
        return kindOf(paperApi, classExists(FOLIA_CLASS, loader))
    }

    /**
     * Senders that are Adventure audiences mean Paper's API; Folia's regionised server on top of
     * that means Folia. Without Paper's API it is Spigot, whatever else is there.
     */
    fun kindOf(sendersAreAudiences: Boolean, regionisedServer: Boolean): PlatformKind = when {
        !sendersAreAudiences -> PlatformKind.SPIGOT
        regionisedServer -> PlatformKind.FOLIA
        else -> PlatformKind.PAPER
    }

    /** The bridge for [kind]; the Spigot one when the Paper classes cannot be loaded. */
    fun load(kind: PlatformKind, loader: ClassLoader = ServerPlatform::class.java.classLoader): PlatformBridge {
        if (kind == PlatformKind.SPIGOT) return SpigotBridge
        return try {
            Class.forName(PAPER_BRIDGE_CLASS, true, loader)
                .getConstructor(PlatformKind::class.java)
                .newInstance(kind) as PlatformBridge
        } catch (e: ReflectiveOperationException) {
            Logging.warning("Could not load the Paper platform classes (${e.message}); using the Spigot ones")
            SpigotBridge
        } catch (e: LinkageError) {
            Logging.warning("Could not load the Paper platform classes (${e.message}); using the Spigot ones")
            SpigotBridge
        }
    }

    private fun classExists(name: String, loader: ClassLoader): Boolean = try {
        Class.forName(name, false, loader)
        true
    } catch (_: ClassNotFoundException) {
        false
    } catch (_: LinkageError) {
        false
    }
}
