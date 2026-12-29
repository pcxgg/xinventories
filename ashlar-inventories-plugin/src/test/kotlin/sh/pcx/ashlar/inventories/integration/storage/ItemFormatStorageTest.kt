package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.YamlStorage
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.logging.Logger

/** Records in both item formats in real YAML and SQLite storage, and what Spigot does with them. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Item formats in storage")
class ItemFormatStorageTest {

    @TempDir
    lateinit var tempDir: Path

    private val uuid = UUID.fromString("0f0f0f0f-1111-2222-3333-444444444444")
    private val opened = mutableListOf<Storage>()

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ItemFormatStorageTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    @AfterEach
    fun reset() = runBlocking {
        ServerPlatform.override(null)
        ItemCodec.writeFormat = ItemFormat.BUKKIT
        opened.forEach { it.shutdown() }
        opened.clear()
    }

    private suspend fun storage(type: StorageType, folder: File): Storage {
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
        }
        return when (type) {
            StorageType.YAML -> YamlStorage(plugin)
            StorageType.SQLITE -> SqliteStorage(plugin, "data/inventories.db")
            else -> error("not covered")
        }.also {
            it.initialize()
            opened.add(it)
        }
    }

    private fun data(group: String, item: Material) = PlayerData(uuid, "Tester", group, GameMode.SURVIVAL).apply {
        mainInventory[0] = ItemStack(item, 5)
        offhand = ItemStack(Material.SHIELD)
    }

    /** The stored form of [group]'s record: the YAML file, or the SQLite row's item columns. */
    private fun raw(type: StorageType, folder: File, group: String): ByteArray = when (type) {
        StorageType.YAML -> File(folder, "data/players/$uuid/${group}_SURVIVAL.yml").readBytes()
        else -> DriverManager.getConnection("jdbc:sqlite:${File(folder, "data/inventories.db").absolutePath}").use { conn ->
            conn.prepareStatement(
                "SELECT item_format, main_inventory, offhand FROM xinventories_player_data WHERE group_name = ?"
            ).use { stmt ->
                stmt.setString(1, group)
                stmt.executeQuery().use { rs ->
                    rs.next()
                    "${rs.getString(1)}|${rs.getString(2)}|${rs.getString(3)}".toByteArray()
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("records of both formats live side by side and each loads")
    fun mixedFormats(type: StorageType) = runBlocking {
        val folder = File(tempDir.toFile(), "mixed-$type")
        val storage = storage(type, folder)

        storage.savePlayerData(data("old", Material.STONE))
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        storage.savePlayerData(data("new", Material.DIAMOND))

        assertTrue(String(raw(type, folder, "new")).contains("paper-bytes"))
        assertTrue(String(raw(type, folder, "new")).contains(ItemCodec.BYTES_PREFIX))
        assertTrue(String(raw(type, folder, "old")).contains("bukkit"))

        val old = storage.loadPlayerData(uuid, "old", GameMode.SURVIVAL)!!
        val new = storage.loadPlayerData(uuid, "new", GameMode.SURVIVAL)!!
        assertEquals(ItemFormat.BUKKIT, old.storedItemFormat)
        assertEquals(ItemFormat.PAPER_BYTES, new.storedItemFormat)
        assertEquals(Material.STONE, old.mainInventory[0]?.type)
        assertEquals(Material.DIAMOND, new.mainInventory[0]?.type)
        assertEquals(5, new.mainInventory[0]?.amount)
        assertEquals(Material.SHIELD, new.offhand?.type)
        assertEquals(2, storage.loadAllPlayerData(uuid).size)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("on Spigot a byte-format record fails to load and is left exactly as it was")
    fun spigotLeavesBytesUntouched(type: StorageType) = runBlocking {
        val folder = File(tempDir.toFile(), "spigot-$type")
        val storage = storage(type, folder)
        storage.savePlayerData(data("old", Material.STONE))
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        storage.savePlayerData(data("new", Material.DIAMOND))
        val before = raw(type, folder, "new")

        ServerPlatform.override(SpigotBridge)
        ItemCodec.writeFormat = ItemCodec.effectiveFormat(ItemFormat.PAPER_BYTES)

        val result = storage.loadPlayerDataResult(uuid, "new", GameMode.SURVIVAL)
        assertTrue(result is LoadResult.Failed, "got $result")
        val cause = generateSequence((result as LoadResult.Failed).error) { it.cause }.joinToString(" / ") { it.message.orEmpty() }
        assertTrue(cause.contains("byte item format"), cause)
        assertEquals(Material.STONE, storage.loadPlayerData(uuid, "old", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
        assertEquals(ItemFormat.BUKKIT, ItemCodec.writeFormat)
        assertArrayEquals(before, raw(type, folder, "new"))

        ServerPlatform.override(null)
        assertEquals(Material.DIAMOND, storage.loadPlayerData(uuid, "new", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
    }
}
