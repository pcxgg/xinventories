package sh.pcx.xinventories.internal.util

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.inventory.ItemStack
import org.bukkit.util.io.BukkitObjectInputStream
import org.bukkit.util.io.BukkitObjectOutputStream
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Serializes and deserializes ItemStack data for storage.
 */
object InventorySerializer {

    /**
     * Serializes an ItemStack array to a Base64 string.
     */
    fun serializeItemStacks(items: Array<ItemStack?>): String {
        return try {
            ByteArrayOutputStream().use { outputStream ->
                BukkitObjectOutputStream(outputStream).use { dataOutput ->
                    dataOutput.writeInt(items.size)
                    for (item in items) {
                        dataOutput.writeObject(item)
                    }
                }
                Base64Coder.encodeLines(outputStream.toByteArray())
            }
        } catch (e: Exception) {
            Logging.error("Failed to serialize items", e)
            ""
        }
    }

    /**
     * Deserializes an ItemStack array from a Base64 string.
     */
    fun deserializeItemStacks(data: String): Array<ItemStack?> {
        if (data.isBlank()) return emptyArray()

        return try {
            val bytes = Base64Coder.decodeLines(data)
            ByteArrayInputStream(bytes).use { inputStream ->
                BukkitObjectInputStream(inputStream).use { dataInput ->
                    val size = dataInput.readInt()
                    var failures = 0
                    val result = Array<ItemStack?>(size) { index ->
                        try {
                            dataInput.readObject() as? ItemStack
                        } catch (e: Exception) {
                            // A single bad item (e.g. an unknown type from a newer version) must not
                            // wipe the entire inventory. Note: a failed readObject can desync the
                            // Bukkit object stream, so trailing items may also be lost - but we keep
                            // everything read so far instead of returning nothing.
                            failures++
                            Logging.error("Failed to deserialize item at index $index (slot dropped)", e)
                            null
                        }
                    }
                    if (failures > 0) {
                        Logging.warning("Dropped $failures of $size item(s) during inventory deserialization")
                    }
                    result
                }
            }
        } catch (e: Exception) {
            Logging.error("Failed to deserialize items", e)
            emptyArray()
        }
    }

    /**
     * Serializes a single ItemStack to a Base64 string.
     *
     * @param strict rethrow instead of returning "". A storage save must use this: an empty string
     *   reads back as "no item", so a swallowed failure would overwrite the stored item with nothing.
     * @param format [ItemFormat.PAPER_BYTES] writes the byte format (one slot, slot 0)
     */
    fun serializeItemStack(item: ItemStack?, strict: Boolean = false, format: ItemFormat = ItemFormat.BUKKIT): String {
        if (item == null) return ""
        if (format == ItemFormat.PAPER_BYTES) return bytesOrFail(strict) { ItemCodec.encode(mapOf(0 to item)) }

        return try {
            ByteArrayOutputStream().use { outputStream ->
                BukkitObjectOutputStream(outputStream).use { dataOutput ->
                    dataOutput.writeObject(item)
                }
                Base64Coder.encodeLines(outputStream.toByteArray())
            }
        } catch (e: Exception) {
            if (strict) throw IllegalStateException("Failed to serialize item ${item.type}", e)
            Logging.error("Failed to serialize item", e)
            ""
        }
    }

    /**
     * Deserializes a single ItemStack from a Base64 string.
     *
     * @param strict rethrow instead of returning null (see [deserializeInventoryMap]).
     */
    fun deserializeItemStack(data: String, strict: Boolean = false): ItemStack? {
        if (data.isBlank()) return null

        return try {
            if (ItemCodec.isBytes(data)) {
                var unreadable: Exception? = null
                val item = ItemCodec.decode(data) { unreadable = it }[0]
                unreadable?.let { throw it }
                return item
            }
            val bytes = Base64Coder.decodeLines(data)
            ByteArrayInputStream(bytes).use { inputStream ->
                BukkitObjectInputStream(inputStream).use { dataInput ->
                    dataInput.readObject() as? ItemStack
                }
            }
        } catch (e: Exception) {
            if (strict && e is ItemFormatUnavailableException) throw e
            if (strict) throw IllegalStateException("Failed to deserialize item", e)
            Logging.error("Failed to deserialize item", e)
            null
        }
    }

    /**
     * Serializes an inventory map to a Base64 string.
     *
     * @param strict rethrow instead of returning "" (see [serializeItemStack]).
     */
    fun serializeInventoryMap(
        items: Map<Int, ItemStack>,
        strict: Boolean = false,
        format: ItemFormat = ItemFormat.BUKKIT
    ): String {
        if (items.isEmpty()) return ""
        if (format == ItemFormat.PAPER_BYTES) return bytesOrFail(strict) { ItemCodec.encode(items) }

        return try {
            ByteArrayOutputStream().use { outputStream ->
                BukkitObjectOutputStream(outputStream).use { dataOutput ->
                    dataOutput.writeInt(items.size)
                    for ((slot, item) in items) {
                        dataOutput.writeInt(slot)
                        dataOutput.writeObject(item)
                    }
                }
                Base64Coder.encodeLines(outputStream.toByteArray())
            }
        } catch (e: Exception) {
            if (strict) throw IllegalStateException("Failed to serialize inventory", e)
            Logging.error("Failed to serialize inventory map", e)
            ""
        }
    }

    /**
     * Deserializes an inventory map from a Base64 string.
     *
     * One unreadable entry does not drop the rest: it is skipped and reported to [onUnreadable]
     * (or logged). A value that cannot be read at all (not Base64, no header) yields an empty map,
     * or an exception when [strict]. A storage load must be strict: "could not read the inventory"
     * and "the inventory is empty" are different answers, and only the second may be acted on.
     */
    fun deserializeInventoryMap(
        data: String,
        strict: Boolean = false,
        onUnreadable: ((Exception) -> Unit)? = null
    ): Map<Int, ItemStack> {
        if (data.isBlank()) return emptyMap()

        return try {
            if (ItemCodec.isBytes(data)) {
                return ItemCodec.decode(data) { e -> onUnreadable?.invoke(e) }
            }
            val bytes = Base64Coder.decodeLines(data)
            ByteArrayInputStream(bytes).use { inputStream ->
                BukkitObjectInputStream(inputStream).use { dataInput ->
                    val size = dataInput.readInt()
                    val items = mutableMapOf<Int, ItemStack>()
                    var failures = 0
                    repeat(size) { index ->
                        // Per-entry recovery: one undeserializable entry must not drop the whole map.
                        try {
                            val slot = dataInput.readInt()
                            when (val value = dataInput.readObject()) {
                                is ItemStack -> items[slot] = value
                                null -> {}
                                // A desynchronised stream after an earlier failure yields other objects.
                                else -> throw IllegalStateException("entry #$index is a ${value::class.java.name}, not an item")
                            }
                        } catch (e: Exception) {
                            failures++
                            Logging.error("Failed to deserialize inventory-map entry #$index (dropped)", e)
                            onUnreadable?.invoke(e)
                        }
                    }
                    if (failures > 0) {
                        Logging.warning("Dropped $failures of $size inventory-map entr(ies) during deserialization")
                    }
                    items
                }
            }
        } catch (e: Exception) {
            if (strict && e is ItemFormatUnavailableException) throw e
            if (strict) throw IllegalStateException("Failed to deserialize inventory", e)
            Logging.error("Failed to deserialize inventory map", e)
            emptyMap()
        }
    }

    /** [encode] in the byte format; a failure is rethrown when [strict], else logged and "". */
    private inline fun bytesOrFail(strict: Boolean, encode: () -> String): String = try {
        encode()
    } catch (e: Exception) {
        if (strict) throw IllegalStateException("Failed to serialize items in the byte format", e)
        Logging.error("Failed to serialize items in the byte format", e)
        ""
    }

    /**
     * Converts an ItemStack to a map for YAML serialization.
     */
    fun itemStackToMap(item: ItemStack?): Map<String, Any>? {
        return item?.serialize()
    }

    /**
     * Converts a map back to an ItemStack.
     * Handles MemorySection objects that may be present when reading from YAML.
     */
    fun mapToItemStack(map: Map<String, Any>?): ItemStack? {
        if (map == null) return null
        val cleanedMap = convertToPlainMap(map)
        return ItemStack.deserialize(cleanedMap)
    }

    /**
     * Recursively converts a map containing ConfigurationSection objects to plain Maps.
     * This is needed because YAML configuration returns MemorySection objects for nested data.
     */
    @Suppress("UNCHECKED_CAST")
    private fun convertToPlainMap(map: Map<String, Any>): Map<String, Any> {
        return map.mapValues { (_, value) ->
            when (value) {
                is ConfigurationSection -> convertToPlainMap(value.getValues(false))
                is Map<*, *> -> convertToPlainMap(value as Map<String, Any>)
                else -> value
            }
        }
    }

    /**
     * Serializes inventory contents to a map for YAML storage.
     */
    fun inventoryToYamlMap(items: Map<Int, ItemStack>): Map<String, Map<String, Any>> {
        return items.mapKeys { it.key.toString() }
            .mapValues { it.value.serialize() }
    }

    /**
     * Deserializes inventory contents from a YAML map.
     * Handles both plain Maps and ConfigurationSection objects.
     *
     * Each slot is read on its own: an item that cannot be deserialized (unknown material, bad
     * meta) is skipped and reported to [onUnreadable] instead of emptying the whole section.
     */
    @Suppress("UNCHECKED_CAST")
    fun yamlMapToInventory(
        map: Map<String, Any>?,
        onUnreadable: ((Exception) -> Unit)? = null
    ): Map<Int, ItemStack> {
        if (map == null) return emptyMap()

        val items = mutableMapOf<Int, ItemStack>()
        for ((key, value) in map) {
            val slot = key.toIntOrNull() ?: continue
            try {
                val itemMap = when (value) {
                    is ConfigurationSection -> convertToPlainMap(value.getValues(false))
                    is Map<*, *> -> convertToPlainMap(value as Map<String, Any>)
                    else -> throw IllegalArgumentException("slot $slot is not an item (${value::class.simpleName})")
                }
                val item = ItemStack.deserialize(itemMap)
                // An item type the server does not know can come back as air instead of failing.
                if (item.type.isAir && !itemMap["type"].isAirName() && !itemMap["id"].isAirName()) {
                    throw IllegalArgumentException("slot $slot holds an unknown item (${itemMap["id"] ?: itemMap["type"]})")
                }
                items[slot] = item
            } catch (e: Exception) {
                Logging.error("Failed to deserialize the item in slot $slot (slot dropped)", e)
                onUnreadable?.invoke(e)
            }
        }
        return items
    }

    private fun Any?.isAirName(): Boolean =
        this is String && substringAfter(':').uppercase().let { it == "AIR" || it == "CAVE_AIR" || it == "VOID_AIR" }
}
