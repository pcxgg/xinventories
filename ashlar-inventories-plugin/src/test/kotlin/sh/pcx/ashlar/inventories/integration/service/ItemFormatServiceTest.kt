package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.service.ItemFormatService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.logging.Logger

/** Converting stored records between item formats, against real YAML and SQLite storage. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Item format conversion")
class ItemFormatServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val services = mutableListOf<StorageService>()
    private val players = (1..3).map { UUID.fromString("1a1a1a1a-1111-2222-3333-44444444444$it") }

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ItemFormatServiceTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        scope.cancel()
        MockBukkit.unmock()
    }

    @AfterEach
    fun reset() = runBlocking {
        ServerPlatform.override(null)
        ItemCodec.writeFormat = ItemFormat.BUKKIT
        services.forEach { it.shutdown() }
        services.clear()
    }

    private class Setup(val folder: File, val storage: StorageService, val formats: ItemFormatService)

    private suspend fun setup(
        type: StorageType,
        name: String,
        configured: ItemFormat = ItemFormat.PAPER_BYTES,
        migrateOnStart: Boolean = true
    ): Setup {
        val folder = File(tempDir.toFile(), name).apply { mkdirs() }
        val config = MainConfig(
            storage = StorageConfig(
                type = type,
                sqlite = SqliteConfig(file = "data/inventories.db"),
                itemFormat = configured,
                migrateItemFormat = migrateOnStart
            ),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false)
        )
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
            every { configManager.mainConfig } returns config
            every { serviceManager.syncService } returns null
        }
        val storage = StorageService(plugin, scope).also {
            it.initialize()
            services.add(it)
        }
        return Setup(folder, storage, ItemFormatService(plugin, storage))
    }

    private fun data(uuid: UUID, group: String = "survival", item: Material = Material.DIAMOND) =
        PlayerData(uuid, "P", group, GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(item, 7)
            offhand = ItemStack(Material.SHIELD)
        }

    /** Three records written by an older release (bukkit format). */
    private suspend fun seed(setup: Setup) {
        ItemCodec.writeFormat = ItemFormat.BUKKIT
        players.forEach { setup.storage.storage.savePlayerData(data(it)) }
    }

    private fun backups(folder: File): List<File> =
        File(folder, "backups").listFiles()?.filter { it.name.startsWith("item-format-") }.orEmpty()

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("migrate copies the records, then rewrites each in the target format")
    fun migrate(type: StorageType) = runBlocking {
        val setup = setup(type, "migrate-$type")
        seed(setup)

        val report = setup.formats.migrate(ItemFormat.PAPER_BYTES)

        assertEquals(3, report.total)
        assertEquals(3, report.converted)
        assertEquals(0, report.leftAsTheyAre)
        assertNotNull(report.backup)
        assertTrue(File(report.backup!!).exists(), report.backup)
        players.forEach { uuid ->
            val loaded = setup.storage.storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!
            assertEquals(ItemFormat.PAPER_BYTES, loaded.storedItemFormat)
            assertEquals(7, loaded.mainInventory[0]?.amount)
            assertEquals(Material.SHIELD, loaded.offhand?.type)
        }
        val verify = setup.formats.verify()
        assertEquals(mapOf(ItemFormat.PAPER_BYTES to 3), verify.byFormat)

        // And back: nothing is lost either way.
        val back = setup.formats.migrate(ItemFormat.BUKKIT, backup = false)
        assertEquals(3, back.converted)
        assertNull(back.backup)
        assertEquals(mapOf(ItemFormat.BUKKIT to 3), setup.formats.verify().byFormat)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("the backup holds the records as they were")
    fun backupContents(type: StorageType) = runBlocking {
        val setup = setup(type, "backup-$type")
        seed(setup)

        val where = File(setup.formats.migrate(ItemFormat.PAPER_BYTES).backup!!)

        when (type) {
            StorageType.YAML -> {
                val files = where.walkTopDown().filter { it.isFile }.toList()
                assertEquals(3, files.size)
                assertTrue(files.all { it.readText().contains("item-format: bukkit") })
            }
            else -> DriverManager.getConnection("jdbc:sqlite:${where.absolutePath}").use { conn ->
                conn.createStatement().executeQuery("SELECT item_format, COUNT(*) FROM xinventories_player_data GROUP BY item_format").use {
                    assertTrue(it.next())
                    assertEquals("bukkit", it.getString(1))
                    assertEquals(3, it.getInt(2))
                    assertFalse(it.next())
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a record saved after it was read is not overwritten by the conversion")
    fun concurrentSave(type: StorageType) = runBlocking {
        val setup = setup(type, "concurrent-$type")
        seed(setup)
        val storage = setup.storage.storage
        val read = storage.loadPlayerData(players[0], "survival", GameMode.SURVIVAL)!!

        // A save that came in after the read: StorageService counts the version up on every save.
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        storage.savePlayerData(data(players[0], item = Material.EMERALD).apply { version = read.version + 1 })

        assertFalse(storage.rewriteItemFormat(read, ItemFormat.PAPER_BYTES))
        assertEquals(Material.EMERALD, storage.loadPlayerData(players[0], "survival", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
        val untouched = storage.loadPlayerData(players[1], "survival", GameMode.SURVIVAL)!!
        assertTrue(storage.rewriteItemFormat(untouched, ItemFormat.PAPER_BYTES))
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("at startup: nothing to do for bukkit, one conversion after the setting changed")
    fun startup(type: StorageType) = runBlocking {
        val keep = setup(type, "startup-keep-$type", configured = ItemFormat.BUKKIT)
        seed(keep)
        keep.formats.migrateOnStartup()
        assertEquals(ItemFormat.BUKKIT, keep.formats.lastMigratedFormat())
        assertTrue(backups(keep.folder).isEmpty(), "no copy when nothing changes")

        val change = setup(type, "startup-change-$type", configured = ItemFormat.PAPER_BYTES)
        seed(change)
        change.formats.migrateOnStartup()
        assertEquals(ItemFormat.PAPER_BYTES, change.formats.lastMigratedFormat())
        assertEquals(1, backups(change.folder).size)
        assertEquals(mapOf(ItemFormat.PAPER_BYTES to 3), change.formats.verify().byFormat)

        change.formats.migrateOnStartup()
        assertEquals(1, backups(change.folder).size, "one-off: not again at the next start")
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("migrate-item-format: false leaves the stored records alone")
    fun startupDisabled(type: StorageType) = runBlocking {
        val setup = setup(type, "startup-off-$type", migrateOnStart = false)
        seed(setup)

        setup.formats.migrateOnStartup()

        assertNull(setup.formats.lastMigratedFormat())
        assertEquals(mapOf(ItemFormat.BUKKIT to 3), setup.formats.verify().byFormat)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("on Spigot: bukkit is written, nothing is converted, byte-format records are reported unreadable")
    fun spigot(type: StorageType) = runBlocking {
        val setup = setup(type, "spigot-$type")
        seed(setup)
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        setup.storage.storage.savePlayerData(data(players[0]))

        ServerPlatform.override(SpigotBridge)

        assertEquals(ItemFormat.BUKKIT, setup.formats.applyConfig())
        assertEquals(ItemFormat.BUKKIT, ItemCodec.writeFormat)
        assertThrows<IllegalStateException> { setup.formats.migrate(ItemFormat.PAPER_BYTES) }
        setup.formats.migrateOnStartup()
        assertNull(setup.formats.lastMigratedFormat())

        val verify = setup.formats.verify()
        assertEquals(3, verify.total)
        assertEquals(1, verify.unreadable)
        assertEquals(mapOf(ItemFormat.BUKKIT to 2), verify.byFormat)

        val report = setup.formats.migrate(ItemFormat.BUKKIT, backup = false)
        assertEquals(1, report.unreadable, "left as it is, to be converted on Paper")
        assertEquals(2, report.alreadyInFormat)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("applyConfig sets the write format")
    fun applyConfig(type: StorageType) = runBlocking {
        val setup = setup(type, "apply-$type")

        assertEquals(ItemFormat.PAPER_BYTES, setup.formats.applyConfig())
        assertEquals(ItemFormat.PAPER_BYTES, ItemCodec.writeFormat)
    }
}
