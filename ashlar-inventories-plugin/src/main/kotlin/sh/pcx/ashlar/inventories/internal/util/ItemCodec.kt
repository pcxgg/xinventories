package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * How the items of a stored record are written. Every record says which one it uses
 * ([PlayerDataSerializer] writes `item-format` / the `item_format` column), and every stored item
 * value of the byte format starts with [ItemCodec.BYTES_PREFIX], so a reader never has to guess.
 */
enum class ItemFormat(val id: String) {
    /**
     * Bukkit's serialization: item maps in YAML, Java object streams (Base64) in SQL. Readable on
     * every server; the format of every release before 1.3.0.
     */
    BUKKIT("bukkit"),

    /**
     * Paper's `ItemStack.serializeAsBytes` (item components plus data version, upgraded by the
     * server when read after a Minecraft update), gzip-compressed and Base64-encoded. Needs a
     * Paper (or Folia) server to write and to read.
     */
    PAPER_BYTES("paper-bytes");

    companion object {
        /** The format named [id] (`bukkit`, `paper-bytes`, any case), or null. */
        fun fromId(id: String?): ItemFormat? {
            val wanted = id?.trim() ?: return null
            return entries.firstOrNull {
                it.id.equals(wanted, ignoreCase = true) || it.name.equals(wanted, ignoreCase = true)
            }
        }
    }
}

/** A stored value in a format this server cannot read (Paper's byte format on Spigot). */
class ItemFormatUnavailableException(message: String) : IllegalStateException(message)

/**
 * Encodes item slots in Paper's byte format, and holds the format new records are written in.
 *
 * Layout of a value: [BYTES_PREFIX] + Base64(gzip(version: int, count: int, then per slot
 * slot: int, length: int, bytes)). Each item has its own length, so one item that cannot be read
 * is skipped without losing the ones after it.
 */
object ItemCodec {

    /** Starts every value in the byte format; never the start of Base64 or a YAML map. */
    const val BYTES_PREFIX = "xib1:"

    private const val LAYOUT_VERSION = 1

    /** Slots per value at most: a corrupt count must not allocate without bound. */
    private const val MAX_SLOTS = 4096

    /**
     * The format records are written in from now on, set from `storage.item-format` at startup
     * and on reload (see [effectiveFormat]).
     */
    @Volatile
    var writeFormat: ItemFormat = ItemFormat.BUKKIT

    /**
     * The format that will actually be written when [configured] is asked for: the byte format
     * only where the server can write it.
     */
    fun effectiveFormat(configured: ItemFormat): ItemFormat =
        if (configured == ItemFormat.PAPER_BYTES && !ServerPlatform.bridge.supportsItemBytes) {
            ItemFormat.BUKKIT
        } else {
            configured
        }

    fun isBytes(value: String): Boolean = value.startsWith(BYTES_PREFIX)

    /** [items] in the byte format; "" when there are none. Air is not written (an empty slot). */
    fun encode(items: Map<Int, ItemStack>): String {
        val present = items.filterValues { !it.type.isAir && it.amount > 0 }
        if (present.isEmpty()) return ""
        val bridge = ServerPlatform.bridge
        val raw = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(raw)).use { out ->
            out.writeInt(LAYOUT_VERSION)
            out.writeInt(present.size)
            for ((slot, item) in present.toSortedMap()) {
                val bytes = bridge.itemToBytes(item)
                out.writeInt(slot)
                out.writeInt(bytes.size)
                out.write(bytes)
            }
        }
        return BYTES_PREFIX + Base64.getEncoder().encodeToString(raw.toByteArray())
    }

    /**
     * The slots of a byte-format [value]. An item the server cannot read (unknown to this
     * version, broken data) is left out and reported to [onUnreadable].
     *
     * @throws ItemFormatUnavailableException on a server without Paper's API: nothing in the value
     *   can be read there, so it must not be taken for an empty inventory
     * @throws IllegalArgumentException when the value itself is damaged
     */
    fun decode(value: String, onUnreadable: (Exception) -> Unit = {}): Map<Int, ItemStack> {
        require(isBytes(value)) { "not a byte-format item value" }
        val bridge = ServerPlatform.bridge
        if (!bridge.supportsItemBytes) {
            throw ItemFormatUnavailableException(
                "stored in Paper's byte item format, which this server (${bridge.kind.displayName}) cannot read; " +
                    "use a Paper server, or convert the data there with /ashinv itemformat migrate bukkit"
            )
        }
        val compressed = try {
            Base64.getDecoder().decode(value.substring(BYTES_PREFIX.length).trim())
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("damaged byte-format value (not Base64)", e)
        }
        val items = linkedMapOf<Int, ItemStack>()
        try {
            DataInputStream(GZIPInputStream(ByteArrayInputStream(compressed))).use { input ->
                val layout = input.readInt()
                require(layout == LAYOUT_VERSION) { "byte-format layout $layout is newer than this plugin" }
                val count = input.readInt()
                require(count in 0..MAX_SLOTS) { "damaged byte-format value ($count slots)" }
                repeat(count) {
                    val slot = input.readInt()
                    val length = input.readInt()
                    require(length in 1..MAX_ITEM_BYTES) {
                        "damaged byte-format value (item of $length bytes)"
                    }
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    try {
                        items[slot] = bridge.itemFromBytes(bytes)
                    } catch (e: Exception) {
                        Logging.error("Failed to read the item in slot $slot (slot dropped)", e)
                        onUnreadable(e)
                    }
                }
                // Reading to the end makes gzip check its CRC and length trailer.
                require(input.read() == -1) { "damaged byte-format value (data after the last item)" }
            }
        } catch (e: java.io.IOException) {
            throw IllegalArgumentException("damaged byte-format value: ${e.message}", e)
        }
        return items
    }

    /** One item is at most this large (an item with a full shulker box of books is far below). */
    private const val MAX_ITEM_BYTES = 16 * 1024 * 1024
}
