package sh.pcx.ashlar.inventories.unit.model

import org.bukkit.GameMode
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.attribute.AttributeModifier
import org.bukkit.persistence.PersistentDataType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.compat.AttributeCompat
import sh.pcx.ashlar.inventories.internal.model.ExtraPlayerState
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.util.logging.Logger

@DisplayName("Extra player state kept per group")
class ExtraPlayerStateTest {

    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock

    private val all = GroupSettings(
        saveAbsorption = true,
        saveHeldSlot = true,
        saveFreezeTicks = true,
        saveAttributes = true,
        savePersistentData = true
    )

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("ExtraPlayerStateTest"), debug = false)
        player = server.addPlayer()
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    private fun capture(settings: GroupSettings): PlayerData =
        PlayerData.fromPlayer(player, "g").also { it.loadFromPlayerExtended(player, settings) }

    /** Through YAML text, as the SQL backends store it (the YAML backend nests the same map). */
    private fun roundTrip(data: PlayerData): Map<String, Any> =
        PlayerDataSerializer.extraFromString(PlayerDataSerializer.extraToString(data.extra))

    @Test
    @DisplayName("absorption, held slot and freeze ticks are captured and restored")
    fun simpleState() {
        player.absorptionAmount = 4.0
        player.inventory.heldItemSlot = 6
        player.freezeTicks = 80
        val data = capture(all)

        player.absorptionAmount = 0.0
        player.inventory.heldItemSlot = 0
        player.freezeTicks = 0
        data.applyToPlayer(player, all)

        assertEquals(4.0, player.absorptionAmount)
        assertEquals(6, player.inventory.heldItemSlot)
        assertEquals(80, player.freezeTicks)
    }

    @Test
    @DisplayName("nothing is captured or applied while the settings are off")
    fun offByDefault() {
        player.inventory.heldItemSlot = 6
        val data = capture(GroupSettings())
        assertTrue(data.extra.isEmpty())

        data.extra[ExtraPlayerState.HELD_SLOT] = 2
        data.applyToPlayer(player, GroupSettings())
        assertEquals(6, player.inventory.heldItemSlot)
    }

    @Test
    @DisplayName("a record without the key leaves that part of the player alone")
    fun recordFromBeforeTheSetting() {
        player.freezeTicks = 40
        PlayerData.empty(player.uniqueId, player.name, "g", GameMode.SURVIVAL).applyToPlayer(player, all)
        assertEquals(40, player.freezeTicks)
    }

    @Test
    @DisplayName("persistent data: allowed namespaces are swapped, others stay on the player")
    fun persistentDataFilter() {
        val settings = all.copy(persistentDataAllow = listOf("kept", "nested"), persistentDataDeny = listOf("nested"))
        val pdc = player.persistentDataContainer
        val kept = NamespacedKey("kept", "coins")
        val bytes = NamespacedKey("kept", "blob")
        val ints = NamespacedKey("kept", "ints")
        val longs = NamespacedKey("kept", "big")
        val inner = NamespacedKey("kept", "inner")
        val other = NamespacedKey("other", "flag")
        val denied = NamespacedKey("nested", "x")
        pdc.set(kept, PersistentDataType.INTEGER, 5)
        pdc.set(bytes, PersistentDataType.BYTE_ARRAY, byteArrayOf(1, 2, 3))
        pdc.set(ints, PersistentDataType.INTEGER_ARRAY, intArrayOf(7, 8))
        pdc.set(longs, PersistentDataType.LONG, 1L shl 40)
        pdc.set(inner, PersistentDataType.TAG_CONTAINER, pdc.adapterContext.newPersistentDataContainer().apply {
            set(NamespacedKey("any", "name"), PersistentDataType.STRING, "hello")
        })
        pdc.set(other, PersistentDataType.STRING, "group-independent")
        pdc.set(denied, PersistentDataType.STRING, "denied")
        val data = capture(settings)
        val stored = PlayerData.empty(player.uniqueId, player.name, "g", GameMode.SURVIVAL)
        stored.extra.putAll(roundTrip(data))

        // In another group the player picked up different data under the kept namespace.
        pdc.remove(bytes)
        pdc.set(kept, PersistentDataType.INTEGER, 99)
        pdc.set(NamespacedKey("kept", "elsewhere"), PersistentDataType.STRING, "from the other group")
        pdc.set(other, PersistentDataType.STRING, "changed elsewhere")
        stored.applyToPlayer(player, settings)

        assertEquals(5, pdc.get(kept, PersistentDataType.INTEGER))
        assertArrayEquals(byteArrayOf(1, 2, 3), pdc.get(bytes, PersistentDataType.BYTE_ARRAY))
        assertArrayEquals(intArrayOf(7, 8), pdc.get(ints, PersistentDataType.INTEGER_ARRAY))
        assertEquals(1L shl 40, pdc.get(longs, PersistentDataType.LONG))
        assertEquals("hello", pdc.get(inner, PersistentDataType.TAG_CONTAINER)?.get(NamespacedKey("any", "name"), PersistentDataType.STRING))
        assertFalse(pdc.has(NamespacedKey("kept", "elsewhere")), "a kept key the record does not have is removed")
        assertEquals("changed elsewhere", pdc.get(other, PersistentDataType.STRING), "other namespaces are not touched")
        assertEquals("denied", pdc.get(denied, PersistentDataType.STRING), "denied namespaces are not touched")
    }

    @Test
    @DisplayName("entering a group with no record clears the kept persistent data and freeze ticks")
    fun resetForFreshGroup() {
        val settings = all.copy(persistentDataAllow = listOf("kept"))
        player.persistentDataContainer.set(NamespacedKey("kept", "a"), PersistentDataType.STRING, "x")
        player.persistentDataContainer.set(NamespacedKey("other", "a"), PersistentDataType.STRING, "y")
        player.freezeTicks = 30

        ExtraPlayerState.reset(player, settings)

        assertFalse(player.persistentDataContainer.has(NamespacedKey("kept", "a")))
        assertTrue(player.persistentDataContainer.has(NamespacedKey("other", "a")))
        assertEquals(0, player.freezeTicks)
    }

    @Test
    @DisplayName("attributes: base values and plugin modifiers are restored, Minecraft's own are not saved")
    fun attributes() {
        val maxHealth = AttributeCompat.getMaxHealth(player)!!
        maxHealth.baseValue = 30.0
        val pluginKey = NamespacedKey("someplugin", "bonus")
        maxHealth.addModifier(AttributeModifier(pluginKey, 4.0, AttributeModifier.Operation.ADD_NUMBER))
        maxHealth.addModifier(AttributeModifier(NamespacedKey.minecraft("effect.health_boost"), 2.0, AttributeModifier.Operation.ADD_NUMBER))
        val data = capture(all)
        val healthKey = Registry.ATTRIBUTE.getKey(AttributeCompat.MAX_HEALTH).toString()
        @Suppress("UNCHECKED_CAST")
        val entry = (data.extra[ExtraPlayerState.ATTRIBUTES] as Map<String, Map<String, Any>>)[healthKey]!!
        assertEquals(30.0, entry["base"])
        assertEquals(1, (entry["modifiers"] as List<*>).size, "only the plugin's modifier is kept")

        val stored = PlayerData.empty(player.uniqueId, player.name, "g", GameMode.SURVIVAL)
        stored.extra.putAll(roundTrip(data))
        maxHealth.baseValue = 20.0
        maxHealth.modifiers.filter { it.key == pluginKey }.forEach { maxHealth.removeModifier(it) }
        maxHealth.addModifier(AttributeModifier(NamespacedKey("someplugin", "other"), 1.0, AttributeModifier.Operation.ADD_NUMBER))
        // saveHealth restores the max health base from the record's own field; leave it to attributes here.
        stored.applyToPlayer(player, all.copy(saveHealth = false))

        assertEquals(30.0, maxHealth.baseValue)
        val keys = maxHealth.modifiers.map { it.key }.toSet()
        assertTrue(pluginKey in keys, "the stored plugin modifier is back")
        assertFalse(NamespacedKey("someplugin", "other") in keys, "a plugin modifier from the other group is removed")
        assertTrue(NamespacedKey.minecraft("effect.health_boost") in keys, "Minecraft's own modifiers are left alone")
    }

    @Test
    @DisplayName("an attribute key from before 1.21.2 (generic. prefix) still finds its attribute")
    fun oldAttributeKey() {
        val healthKey = Registry.ATTRIBUTE.getKey(AttributeCompat.MAX_HEALTH)!!
        val oldKey = "minecraft:generic.${healthKey.key}"
        val stored = PlayerData.empty(player.uniqueId, player.name, "g", GameMode.SURVIVAL)
        stored.extra[ExtraPlayerState.ATTRIBUTES] = mapOf(oldKey to mapOf("base" to 26.0, "modifiers" to emptyList<Any>()))
        stored.applyToPlayer(player, all.copy(saveHealth = false))
        assertEquals(26.0, AttributeCompat.getMaxHealth(player)!!.baseValue)
        assertNull(stored.extra["missing"])
    }
}
