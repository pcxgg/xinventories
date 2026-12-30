package sh.pcx.ashlar.inventories.internal.model

import org.bukkit.Keyed
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeInstance
import org.bukkit.attribute.AttributeModifier
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.service.HeldMark
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.Base64

/**
 * Player state kept per group in [PlayerData.extra], each part behind its own group setting:
 * absorption, held hotbar slot, freeze ticks, attributes and persistent data.
 *
 * Capturing writes a key only when its setting is on. Applying a record changes a part only when
 * its setting is on and the record has that key: a record saved before the setting was turned on
 * leaves that part of the player alone. [reset] is for entering a group with no record yet.
 * Everything here runs on the player's thread.
 */
object ExtraPlayerState {

    const val ABSORPTION = "absorption"
    const val HELD_SLOT = "held-slot"
    const val FREEZE_TICKS = "freeze-ticks"
    const val ATTRIBUTES = "attributes"
    const val PERSISTENT_DATA = "persistent-data"

    /** The group's respawn point (save-respawn-point); kept by InventoryService. */
    const val RESPAWN_POINT = "respawn-point"

    /** The player's last location in the group (save-location); kept by InventoryService. */
    const val LOCATION = "location"

    private const val MINECRAFT = "minecraft"
    private const val HOTBAR_SIZE = 9

    /** Whether attribute modifiers carry a key here (1.21+); before that they cannot be told apart. */
    private val keyedModifiers: Boolean by lazy { Keyed::class.java.isAssignableFrom(AttributeModifier::class.java) }

    /** Writes the parts of [player]'s state that [settings] keeps into [extra]. */
    fun capture(player: Player, settings: GroupSettings, extra: MutableMap<String, Any>) {
        if (settings.saveAbsorption) extra[ABSORPTION] = player.absorptionAmount
        if (settings.saveHeldSlot) extra[HELD_SLOT] = player.inventory.heldItemSlot
        if (settings.saveFreezeTicks) extra[FREEZE_TICKS] = player.freezeTicks
        if (settings.saveAttributes) extra[ATTRIBUTES] = captureAttributes(player)
        if (settings.savePersistentData) {
            extra[PERSISTENT_DATA] = encodeContainer(player.persistentDataContainer, filterOf(settings))
        }
    }

    /**
     * Applies the parts of [extra] that [settings] keeps. Attributes go first, so that the health
     * restored afterwards is measured against the restored maximum.
     */
    fun applyAttributes(player: Player, settings: GroupSettings, extra: Map<String, Any>) {
        if (!settings.saveAttributes) return
        val stored = extra[ATTRIBUTES] as? Map<*, *> ?: return
        applyAttributes(player, stored)
    }

    /** Applies the parts of [extra] other than attributes; see [applyAttributes]. */
    fun apply(player: Player, settings: GroupSettings, extra: Map<String, Any>) {
        if (settings.saveAbsorption) {
            (extra[ABSORPTION] as? Number)?.let { amount ->
                runCatching { player.absorptionAmount = amount.toDouble().coerceAtLeast(0.0) }
                    .onFailure { Logging.debug { "Could not restore absorption for ${player.name}: ${it.message}" } }
            }
        }
        if (settings.saveHeldSlot) {
            (extra[HELD_SLOT] as? Number)?.toInt()?.takeIf { it in 0 until HOTBAR_SIZE }?.let {
                player.inventory.heldItemSlot = it
            }
        }
        if (settings.saveFreezeTicks) {
            (extra[FREEZE_TICKS] as? Number)?.let { player.freezeTicks = it.toInt().coerceAtLeast(0) }
        }
        if (settings.savePersistentData) {
            val stored = extra[PERSISTENT_DATA] as? Map<*, *> ?: return
            val filter = filterOf(settings)
            val container = player.persistentDataContainer
            clearContainer(container, filter)
            decodeInto(container, stored, filter)
        }
    }

    /** Resets what [settings] keeps to a fresh state, for a group the player has no record in. */
    fun reset(player: Player, settings: GroupSettings) {
        if (settings.saveAbsorption) runCatching { player.absorptionAmount = 0.0 }
        if (settings.saveFreezeTicks) player.freezeTicks = 0
        // The base values stay: there is no reliable "fresh" value for every attribute of a player.
        if (settings.saveAttributes) removePluginModifiers(player)
        if (settings.savePersistentData) clearContainer(player.persistentDataContainer, filterOf(settings))
    }

    // ---------------------------------------------------------------- attributes

    private fun attributes(): List<Attribute> = Registry.ATTRIBUTE.toList()

    private fun keyOf(attribute: Attribute): String = (attribute as Keyed).key.toString()

    /** Keys of the modifiers the worn and held items give: the server applies and removes those. */
    private fun equipmentModifierKeys(player: Player): Set<NamespacedKey> {
        if (!keyedModifiers) return emptySet()
        val inventory = player.inventory
        val items = inventory.armorContents.toList() + inventory.itemInMainHand + inventory.itemInOffHand
        return items.filterNotNull().filter { !it.type.isAir && it.hasItemMeta() }.flatMap { item: ItemStack ->
            item.itemMeta?.attributeModifiers?.values()?.map { (it as Keyed).key }.orEmpty()
        }.toSet()
    }

    /** A modifier a plugin or command added: keyed outside Minecraft's namespace, not from an item. */
    private fun isPluginModifier(modifier: AttributeModifier, itemKeys: Set<NamespacedKey>): Boolean {
        if (!keyedModifiers) return false
        val key = (modifier as Keyed).key
        return key.namespace != MINECRAFT && key !in itemKeys
    }

    private fun captureAttributes(player: Player): Map<String, Any> {
        val itemKeys = equipmentModifierKeys(player)
        val out = linkedMapOf<String, Any>()
        for (attribute in attributes()) {
            val instance = player.getAttribute(attribute) ?: continue
            val modifiers = instance.modifiers.filter { isPluginModifier(it, itemKeys) }.map { LinkedHashMap(it.serialize()) }
            out[keyOf(attribute)] = linkedMapOf("base" to instance.baseValue, "modifiers" to modifiers)
        }
        return out
    }

    private fun applyAttributes(player: Player, stored: Map<*, *>) {
        removePluginModifiers(player)
        for ((rawKey, rawValue) in stored) {
            val attribute = attributeByKey(rawKey.toString()) ?: continue
            val instance = player.getAttribute(attribute) ?: continue
            val value = rawValue as? Map<*, *> ?: continue
            (value["base"] as? Number)?.let { instance.baseValue = it.toDouble() }
            if (!keyedModifiers) continue // see keyedModifiers: they could never be removed again
            (value["modifiers"] as? List<*>)?.forEach { addModifier(instance, it) }
        }
    }

    private fun addModifier(instance: AttributeInstance, raw: Any?) {
        val map = (raw as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: return
        @Suppress("TooGenericExceptionCaught") // deserialize throws whatever the map's shape provokes
        try {
            instance.addModifier(AttributeModifier.deserialize(map))
        } catch (e: Exception) {
            Logging.debug { "Skipped a stored attribute modifier ($map): ${e.message}" }
        }
    }

    private fun removePluginModifiers(player: Player) {
        if (!keyedModifiers) return
        val itemKeys = equipmentModifierKeys(player)
        for (attribute in attributes()) {
            val instance = player.getAttribute(attribute) ?: continue
            instance.modifiers.filter { isPluginModifier(it, itemKeys) }.forEach { instance.removeModifier(it) }
        }
    }

    /**
     * The attribute stored under [key]. Attribute keys lost their "generic."/"player." prefix in
     * 1.21.2, so a record from the other side of that change is matched without or with it.
     */
    private fun attributeByKey(key: String): Attribute? {
        val parsed = NamespacedKey.fromString(key) ?: return null
        Registry.ATTRIBUTE.get(parsed)?.let { return it }
        val path = parsed.key
        val candidates = if ('.' in path) {
            listOf(path.substringAfter('.'))
        } else {
            listOf("generic.$path", "player.$path")
        }
        return candidates.firstNotNullOfOrNull { Registry.ATTRIBUTE.get(NamespacedKey(parsed.namespace, it)) }
    }

    // ---------------------------------------------------------------- persistent data

    /**
     * About the player on this server and not about a group: swapping them with the inventory would
     * tell the wrong story. The mark of whose inventory they carry, and the library's own keys.
     */
    private val RESERVED = setOf(HeldMark.NAMESPACE, "mortar")

    /** Which keys of the container are kept per group. */
    class NamespaceFilter(
        private val allow: List<String>,
        private val deny: List<String>,
        private val reserved: Set<String> = RESERVED
    ) {
        fun accepts(key: NamespacedKey): Boolean {
            val namespace = key.namespace.lowercase()
            if (namespace in reserved) return false
            return (allow.isEmpty() || namespace in allow) && namespace !in deny
        }
    }

    private fun filterOf(settings: GroupSettings) =
        NamespaceFilter(settings.persistentDataAllow.map { it.lowercase() }, settings.persistentDataDeny.map { it.lowercase() })

    private val acceptAll = NamespaceFilter(emptyList(), emptyList(), reserved = emptySet())

    /** The primitive types that are stored; lists and container arrays are left on the player. */
    private enum class StoredType(val type: PersistentDataType<*, *>) {
        BYTE(PersistentDataType.BYTE),
        SHORT(PersistentDataType.SHORT),
        INTEGER(PersistentDataType.INTEGER),
        LONG(PersistentDataType.LONG),
        FLOAT(PersistentDataType.FLOAT),
        DOUBLE(PersistentDataType.DOUBLE),
        STRING(PersistentDataType.STRING),
        BYTE_ARRAY(PersistentDataType.BYTE_ARRAY),
        INTEGER_ARRAY(PersistentDataType.INTEGER_ARRAY),
        LONG_ARRAY(PersistentDataType.LONG_ARRAY),
        TAG_CONTAINER(PersistentDataType.TAG_CONTAINER);

        companion object {
            fun of(container: PersistentDataContainer, key: NamespacedKey): StoredType? =
                entries.firstOrNull { container.has(key, it.type) }
        }
    }

    private fun encodeContainer(container: PersistentDataContainer, filter: NamespaceFilter): Map<String, Any> {
        val out = linkedMapOf<String, Any>()
        for (key in container.keys) {
            if (!filter.accepts(key)) continue
            val type = StoredType.of(container, key)
            if (type == null) {
                Logging.debug { "Persistent data key $key has a type that is not kept per group; left alone" }
                continue
            }
            val value: Any = when (type) {
                StoredType.BYTE -> container.get(key, PersistentDataType.BYTE)!!.toInt()
                StoredType.SHORT -> container.get(key, PersistentDataType.SHORT)!!.toInt()
                StoredType.INTEGER -> container.get(key, PersistentDataType.INTEGER)!!
                StoredType.LONG -> container.get(key, PersistentDataType.LONG)!!
                StoredType.FLOAT -> container.get(key, PersistentDataType.FLOAT)!!.toDouble()
                StoredType.DOUBLE -> container.get(key, PersistentDataType.DOUBLE)!!
                StoredType.STRING -> container.get(key, PersistentDataType.STRING)!!
                StoredType.BYTE_ARRAY ->
                    Base64.getEncoder().encodeToString(container.get(key, PersistentDataType.BYTE_ARRAY)!!)
                StoredType.INTEGER_ARRAY -> container.get(key, PersistentDataType.INTEGER_ARRAY)!!.toList()
                StoredType.LONG_ARRAY -> container.get(key, PersistentDataType.LONG_ARRAY)!!.toList()
                // Inside a kept key everything is kept, whatever its namespace.
                StoredType.TAG_CONTAINER -> encodeContainer(container.get(key, PersistentDataType.TAG_CONTAINER)!!, acceptAll)
            }
            out[key.toString()] = linkedMapOf("type" to type.name, "value" to value)
        }
        return out
    }

    /** Removes the keys [filter] accepts and that are of a kept type. */
    private fun clearContainer(container: PersistentDataContainer, filter: NamespaceFilter) {
        container.keys.toList()
            .filter { filter.accepts(it) && StoredType.of(container, it) != null }
            .forEach { container.remove(it) }
    }

    private fun decodeInto(container: PersistentDataContainer, stored: Map<*, *>, filter: NamespaceFilter) {
        for ((rawKey, rawEntry) in stored) {
            val key = NamespacedKey.fromString(rawKey.toString()) ?: continue
            if (!filter.accepts(key)) continue
            val entry = rawEntry as? Map<*, *> ?: continue
            val type = runCatching { StoredType.valueOf(entry["type"].toString()) }.getOrNull() ?: continue
            val value = entry["value"] ?: continue
            @Suppress("TooGenericExceptionCaught") // a malformed value must not stop the others
            try {
                set(container, key, type, value)
            } catch (e: Exception) {
                Logging.debug { "Skipped stored persistent data $key: ${e.message}" }
            }
        }
    }

    private fun set(container: PersistentDataContainer, key: NamespacedKey, type: StoredType, value: Any) {
        when (type) {
            StoredType.BYTE -> container.set(key, PersistentDataType.BYTE, (value as Number).toByte())
            StoredType.SHORT -> container.set(key, PersistentDataType.SHORT, (value as Number).toShort())
            StoredType.INTEGER -> container.set(key, PersistentDataType.INTEGER, (value as Number).toInt())
            StoredType.LONG -> container.set(key, PersistentDataType.LONG, (value as Number).toLong())
            StoredType.FLOAT -> container.set(key, PersistentDataType.FLOAT, (value as Number).toFloat())
            StoredType.DOUBLE -> container.set(key, PersistentDataType.DOUBLE, (value as Number).toDouble())
            StoredType.STRING -> container.set(key, PersistentDataType.STRING, value.toString())
            StoredType.BYTE_ARRAY ->
                container.set(key, PersistentDataType.BYTE_ARRAY, Base64.getDecoder().decode(value.toString()))
            StoredType.INTEGER_ARRAY -> container.set(
                key, PersistentDataType.INTEGER_ARRAY, (value as List<*>).map { (it as Number).toInt() }.toIntArray()
            )
            StoredType.LONG_ARRAY -> container.set(
                key, PersistentDataType.LONG_ARRAY, (value as List<*>).map { (it as Number).toLong() }.toLongArray()
            )
            StoredType.TAG_CONTAINER -> {
                val nested = container.adapterContext.newPersistentDataContainer()
                decodeInto(nested, value as Map<*, *>, acceptAll)
                container.set(key, PersistentDataType.TAG_CONTAINER, nested)
            }
        }
    }
}
