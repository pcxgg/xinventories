package sh.pcx.ashlar.inventories.unit.import

import io.mockk.every
import io.mockk.mockk
import org.bukkit.GameMode
import org.bukkit.Material
import sh.pcx.ashlar.inventories.internal.config.ImportSourceConfig
import sh.pcx.ashlar.inventories.internal.config.ImportSourcesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import org.bukkit.inventory.ItemStack
import org.bukkit.util.io.BukkitObjectOutputStream
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.import.MpdbImportSource
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.ByteArrayOutputStream
import java.io.File
import java.sql.DriverManager
import java.util.Base64
import java.util.UUID
import java.util.logging.Logger

/**
 * MySQLPlayerDataBridge import against SQLite tables built to MPDB 4.x's layout (no real MPDB data
 * was available). MPDB's own item format is stood in for by a fake decoder: `MATERIAL:count`
 * entries separated by `|`, empty for an empty slot.
 */
@DisplayName("MySQLPlayerDataBridge import")
class MpdbImportSourceTest {

    @TempDir
    lateinit var dir: File

    private val uuid = UUID.fromString("00000000-0000-0000-0000-00000000f4bb")
    private lateinit var plugin: PluginContext
    private lateinit var dbUrl: String
    private var config = MainConfig()

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("MpdbImportSourceTest"))
        dbUrl = "jdbc:sqlite:${File(dir, "mpdb.db").absolutePath}"
        config = MainConfig(importSources = ImportSourcesConfig(mpdb = ImportSourceConfig("MYSQL", SqlServerConfig(host = "db.example"))))
        plugin = mockk(relaxed = true) { every { this@mockk.configManager.mainConfig } answers { config } }
        DriverManager.getConnection(dbUrl).use { conn ->
            conn.createStatement().use {
                it.execute(
                    "CREATE TABLE mpdb_inventory (player_uuid char(36), player_name varchar(16), inventory text, " +
                        "armor text, sync_complete varchar(5), last_seen char(13))"
                )
                it.execute("CREATE TABLE mpdb_enderchest (player_uuid char(36), player_name varchar(16), enderchest text)")
                it.execute(
                    "CREATE TABLE mpdb_experience (player_uuid char(36), player_name varchar(16), exp float, " +
                        "exp_to_level int, total_exp int, exp_lvl int)"
                )
            }
        }
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    private fun insert(sql: String) = DriverManager.getConnection(dbUrl).use { it.createStatement().execute(sql) }

    private fun fake(encoded: String): Array<ItemStack?> = encoded.split("|").map { entry ->
        if (entry.isEmpty()) null else ItemStack(Material.valueOf(entry.substringBefore(':')), entry.substringAfter(':').toInt())
    }.toTypedArray()

    private fun source(decoder: ((String) -> Array<ItemStack?>)? = ::fake) =
        MpdbImportSource(plugin, { DriverManager.getConnection(dbUrl) }, decoder)

    @Test
    @DisplayName("inventory, armor, off-hand, ender chest and experience are read from the three tables")
    fun importsPlayer() {
        val inventory = (List(36) { if (it == 0) "DIAMOND:5" else if (it == 8) "STONE:64" else "" } +
            listOf("", "", "", "", "SHIELD:1")).joinToString("|")
        insert("INSERT INTO mpdb_inventory VALUES ('$uuid', 'Bridged', '$inventory', 'IRON_BOOTS:1|||IRON_HELMET:1', 'true', '0')")
        insert("INSERT INTO mpdb_enderchest VALUES ('$uuid', 'Bridged', '|EMERALD:2')")
        insert("INSERT INTO mpdb_experience VALUES ('$uuid', 'Bridged', 0.25, 10, 345, 11)")
        val source = source()

        assertTrue(source.isAvailable)
        assertEquals(listOf(uuid), source.getPlayers())
        val data = source.getPlayerData(uuid, "mpdb", GameMode.CREATIVE)!!

        assertEquals("Bridged", data.playerName)
        assertEquals(GameMode.CREATIVE, data.gameMode)
        assertEquals(setOf(0, 8), data.mainInventory.keys)
        assertEquals(5, data.mainInventory[0]?.amount)
        assertEquals(Material.SHIELD, data.offhand?.type)
        assertEquals(Material.IRON_BOOTS, data.armorInventory[0]?.type)
        assertEquals(Material.IRON_HELMET, data.armorInventory[3]?.type)
        assertEquals(setOf(0, 3), data.armorInventory.keys)
        assertEquals(mapOf(1 to Material.EMERALD), data.enderChest.mapValues { it.value.type })
        assertEquals(11, data.level)
        assertEquals(345, data.totalExperience)
        assertEquals(0.25f, data.experience)
    }

    @Test
    @DisplayName("a player with no ender chest or experience row, and 'none' items, still imports")
    fun missingRows() {
        insert("INSERT INTO mpdb_inventory VALUES ('$uuid', 'Bridged', 'none', '', 'true', '0')")

        val data = source().getPlayerData(uuid, "mpdb", null)!!

        assertTrue(data.mainInventory.isEmpty() && data.enderChest.isEmpty())
        assertEquals(0, data.level)
    }

    @Test
    @DisplayName("items that cannot be decoded fail the player instead of importing them empty")
    fun undecodableFails() {
        insert("INSERT INTO mpdb_inventory VALUES ('$uuid', 'Bridged', 'garbage', '', 'true', '0')")

        assertNull(source { error("not MPDB data") }.getPlayerData(uuid, "mpdb", null))
        assertNull(source().getPlayerData(uuid, "other", null))
    }

    @Test
    @DisplayName("without MPDB installed, Bukkit's object stream format is tried")
    fun bukkitStreamFallback() {
        val bytes = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        BukkitObjectOutputStream(bytes).use { out ->
            out.writeInt(2)
            out.writeObject(ItemStack(Material.GOLD_INGOT, 4))
            out.writeObject(null)
        }
        val decoded = MpdbImportSource.decodeBukkitStream(Base64.getEncoder().encodeToString(bytes.toByteArray()))

        assertEquals(2, decoded.size)
        assertEquals(Material.GOLD_INGOT, decoded[0]?.type)
        assertNull(decoded[1])
    }

    @Test
    @DisplayName("without a configured host the source is unavailable and says why")
    fun unconfigured() {
        config = MainConfig()
        val source = source()

        assertFalse(source.isAvailable)
        assertFalse(source.validate().isValid)
    }
}
