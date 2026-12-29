package sh.pcx.ashlar.inventories.unit.util

import io.mockk.every
import io.mockk.mockk
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.PlatformKind
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.util.InventorySerializer
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.ItemFormatUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.util.Base64
import java.util.UUID
import java.util.logging.Logger

/**
 * Paper's byte item format (MockBukkit implements serializeAsBytes / deserializeBytes, so the
 * real Paper bridge is used unless a test replaces it) and the record format marker.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Byte item format and record format")
class ItemCodecTest {

    private val uuid = UUID.fromString("0e0e0e0e-1111-2222-3333-444444444444")

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ItemCodecTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    @AfterEach
    fun reset() {
        ServerPlatform.override(null)
        ItemCodec.writeFormat = ItemFormat.BUKKIT
    }

    private fun named(material: Material, name: String, amount: Int = 1) =
        ItemStack(material, amount).apply { editMeta { it.setDisplayName(name) } }

    private fun data() = PlayerData(uuid, "Tester", "survival", GameMode.SURVIVAL).apply {
        mainInventory[0] = named(Material.DIAMOND_SWORD, "Blade")
        mainInventory[35] = ItemStack(Material.TORCH, 64)
        armorInventory[3] = ItemStack(Material.DIAMOND_HELMET)
        offhand = ItemStack(Material.SHIELD)
        enderChest[26] = ItemStack(Material.NETHERITE_INGOT, 8)
    }

    @Test
    @DisplayName("slots round-trip, tagged with the prefix; air and empty maps write nothing")
    fun roundTrip() {
        val items = mapOf(0 to named(Material.DIAMOND_SWORD, "Blade"), 8 to ItemStack(Material.TORCH, 64), 9 to ItemStack(Material.AIR))

        val encoded = ItemCodec.encode(items)

        assertTrue(encoded.startsWith(ItemCodec.BYTES_PREFIX))
        val decoded = ItemCodec.decode(encoded)
        assertEquals(setOf(0, 8), decoded.keys)
        assertEquals(items[0], decoded[0])
        assertEquals(64, decoded[8]?.amount)
        assertEquals("", ItemCodec.encode(emptyMap()))
        assertEquals("", ItemCodec.encode(mapOf(1 to ItemStack(Material.AIR))))
    }

    @Test
    @DisplayName("the value is compressed")
    fun compressed() {
        val items = (0 until 36).associateWith { named(Material.WRITTEN_BOOK, "Same long name for every book in the inventory") }
        val raw = items.values.sumOf { ServerPlatform.bridge.itemToBytes(it).size }

        val stored = Base64.getDecoder().decode(ItemCodec.encode(items).removePrefix(ItemCodec.BYTES_PREFIX)).size

        assertTrue(stored < raw / 4, "stored $stored bytes for $raw raw")
    }

    @Test
    @DisplayName("one unreadable item is left out; the others are kept")
    fun oneBadItem() {
        val real = ServerPlatform.bridge
        val bridge = mockk<PlatformBridge> {
            every { kind } returns PlatformKind.PAPER
            every { supportsItemBytes } returns true
            every { itemToBytes(any()) } answers { real.itemToBytes(firstArg()) }
            every { itemFromBytes(any()) } answers {
                val item = real.itemFromBytes(firstArg())
                if (item.type == Material.BEDROCK) throw IllegalArgumentException("unknown item") else item
            }
        }
        ServerPlatform.override(bridge)
        val encoded = ItemCodec.encode(mapOf(0 to ItemStack(Material.STONE), 1 to ItemStack(Material.BEDROCK), 2 to ItemStack(Material.DIRT)))

        var unreadable = 0
        val decoded = ItemCodec.decode(encoded) { unreadable++ }

        assertEquals(1, unreadable)
        assertEquals(setOf(0, 2), decoded.keys)
    }

    @Test
    @DisplayName("a damaged value fails as a whole instead of reading as empty")
    fun damaged() {
        val encoded = ItemCodec.encode(mapOf(0 to ItemStack(Material.STONE), 1 to ItemStack(Material.DIRT)))

        assertThrows<IllegalArgumentException> { ItemCodec.decode(ItemCodec.BYTES_PREFIX + "%%%") }
        assertThrows<IllegalArgumentException> { ItemCodec.decode(encoded.dropLast(12)) }
        assertThrows<IllegalStateException> {
            InventorySerializer.deserializeInventoryMap(encoded.dropLast(12), strict = true)
        }
    }

    @Test
    @DisplayName("on Spigot the byte format is not written, and stored values are not readable")
    fun spigot() {
        val encoded = ItemCodec.encode(mapOf(0 to ItemStack(Material.STONE)))
        ServerPlatform.override(SpigotBridge)

        assertEquals(ItemFormat.BUKKIT, ItemCodec.effectiveFormat(ItemFormat.PAPER_BYTES))
        assertThrows<ItemFormatUnavailableException> { ItemCodec.decode(encoded) }
        assertThrows<ItemFormatUnavailableException> {
            InventorySerializer.deserializeInventoryMap(encoded, strict = true)
        }
    }

    @Test
    @DisplayName("an SQL record in the byte format round-trips and says so")
    fun sqlRecord() {
        val row = PlayerDataSerializer.toSqlMap(data(), ItemFormat.PAPER_BYTES)

        assertEquals("paper-bytes", row["item_format"])
        assertEquals(PlayerDataSerializer.RECORD_FORMAT_VERSION, row["format_version"])
        listOf("main_inventory", "armor_inventory", "offhand", "ender_chest").forEach {
            assertTrue((row[it] as String).startsWith(ItemCodec.BYTES_PREFIX), it)
        }

        val back = PlayerDataSerializer.fromSqlMapStrict(row)
        assertEquals(ItemFormat.PAPER_BYTES, back.storedItemFormat)
        assertEquals("Blade", back.mainInventory[0]?.itemMeta?.displayName)
        assertEquals(64, back.mainInventory[35]?.amount)
        assertEquals(Material.DIAMOND_HELMET, back.armorInventory[3]?.type)
        assertEquals(Material.SHIELD, back.offhand?.type)
        assertEquals(8, back.enderChest[26]?.amount)
        assertEquals(0, back.unreadableItems)
    }

    @Test
    @DisplayName("the configured write format is used when none is given")
    fun writeFormatDefault() {
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        assertEquals("paper-bytes", PlayerDataSerializer.toSqlMap(data())["item_format"])
        ItemCodec.writeFormat = ItemFormat.BUKKIT
        val row = PlayerDataSerializer.toSqlMap(data())
        assertEquals("bukkit", row["item_format"])
        assertTrue(!(row["main_inventory"] as String).startsWith(ItemCodec.BYTES_PREFIX))
    }

    @Test
    @DisplayName("on Spigot an SQL record in the byte format fails to load, even when only the offhand is stored")
    fun sqlRecordOnSpigot() {
        val onlyOffhand = PlayerData(uuid, "Tester", "survival", GameMode.SURVIVAL).apply { offhand = ItemStack(Material.SHIELD) }
        val row = PlayerDataSerializer.toSqlMap(onlyOffhand, ItemFormat.PAPER_BYTES)
        ServerPlatform.override(SpigotBridge)

        assertThrows<ItemFormatUnavailableException> { PlayerDataSerializer.fromSqlMapStrict(row) }
        assertNull(PlayerDataSerializer.fromSqlMap(row))
    }

    @Test
    @DisplayName("a YAML record in the byte format round-trips through a file")
    fun yamlRecord() {
        val yaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(data(), yaml, ItemFormat.PAPER_BYTES)
        val text = yaml.saveToString()

        val back = PlayerDataSerializer.fromYamlStrict(YamlConfiguration().apply { loadFromString(text) })

        assertTrue(text.contains("item-format: paper-bytes"), text)
        assertTrue(text.contains("format-version: ${PlayerDataSerializer.RECORD_FORMAT_VERSION}"), text)
        assertEquals(ItemFormat.PAPER_BYTES, back.storedItemFormat)
        assertEquals("Blade", back.mainInventory[0]?.itemMeta?.displayName)
        assertEquals(Material.SHIELD, back.offhand?.type)
        assertEquals(8, back.enderChest[26]?.amount)
        ServerPlatform.override(SpigotBridge)
        assertThrows<ItemFormatUnavailableException> {
            PlayerDataSerializer.fromYamlStrict(YamlConfiguration().apply { loadFromString(text) })
        }
    }

    @Test
    @DisplayName("records from before 1.3.0 read as format 1 with Bukkit items")
    fun legacyRecords() {
        val yaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(data(), yaml, ItemFormat.BUKKIT)
        yaml.set("format-version", null)
        yaml.set("item-format", null)
        val fromYaml = PlayerDataSerializer.fromYamlStrict(YamlConfiguration().apply { loadFromString(yaml.saveToString()) })

        val row = PlayerDataSerializer.toSqlMap(data(), ItemFormat.BUKKIT) - setOf("format_version", "item_format", "extra")
        val fromSql = PlayerDataSerializer.fromSqlMapStrict(row)

        for (loaded in listOf(fromYaml, fromSql)) {
            assertEquals(1, loaded.formatVersion)
            assertEquals(ItemFormat.BUKKIT, loaded.storedItemFormat)
            assertEquals("Blade", loaded.mainInventory[0]?.itemMeta?.displayName)
        }
    }

    @Test
    @DisplayName("a record in an item format this version does not know is not readable")
    fun unknownItemFormat() {
        val row = PlayerDataSerializer.toSqlMap(data()) + ("item_format" to "future-format")

        val e = assertThrows<IllegalStateException> { PlayerDataSerializer.fromSqlMapStrict(row) }
        assertTrue(e.message!!.contains("future-format"))
    }

    @Test
    @DisplayName("extra state round-trips in YAML and SQL, nested values included")
    fun extra() {
        val source = data().apply {
            extra["last-location"] = mapOf("world" to "world_nether", "x" to 1.5, "y" to 64.0, "yaw" to 90.0)
            extra["flags"] = listOf("a", "b")
            extra["held-slot"] = 4
        }

        val fromSql = PlayerDataSerializer.fromSqlMapStrict(PlayerDataSerializer.toSqlMap(source))
        val yaml = YamlConfiguration().apply { PlayerDataSerializer.toYaml(source, this) }
        val fromFile = PlayerDataSerializer.fromYamlStrict(YamlConfiguration().apply { loadFromString(yaml.saveToString()) })
        val inMemory = PlayerDataSerializer.fromYamlStrict(yaml)

        for (loaded in listOf(fromSql, fromFile, inMemory)) {
            assertEquals(source.extra, loaded.extra)
        }
        assertEquals("", PlayerDataSerializer.toSqlMap(data())["extra"], "nothing stored when empty")
    }
}
