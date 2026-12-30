package sh.pcx.ashlar.inventories.integration.storage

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
import org.bukkit.util.io.BukkitObjectOutputStream
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.logging.Logger

/**
 * Unreadable stored data against real YAML and SQLite storage in a temp directory.
 *
 * A record that exists but cannot be read must come back as [LoadResult.Failed], never as "no
 * data" (which the switch logic answers with an empty inventory that the next save writes over the
 * record). A single unreadable item must not take the rest of its section with it, and the raw
 * record is copied aside before a save can drop that item for good.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Unreadable stored data")
class UnreadableDataStorageTest {

    @TempDir
    lateinit var tempDir: Path

    private val uuid = UUID.fromString("0b0b0b0b-1111-2222-3333-444444444444")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val services = mutableListOf<StorageService>()

    private val groups = mapOf(
        "survival" to Group("survival", settings = GroupSettings(separateGameModeInventories = true))
    )

    @BeforeAll
    fun setUpServer() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("UnreadableDataStorageTest"), debug = false)
    }

    @AfterAll
    fun tearDownServer() {
        scope.cancel()
        MockBukkit.unmock()
    }

    @AfterEach
    fun shutdownServices() = runBlocking {
        services.forEach { it.shutdown() }
        services.clear()
    }

    private fun dataFolder(name: String) = File(tempDir.toFile(), name).apply { mkdirs() }

    private suspend fun service(folder: File, type: StorageType): StorageService {
        val config = MainConfig(
            storage = StorageConfig(type = type, sqlite = SqliteConfig(file = "data/inventories.db")),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false)
        )
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
            every { configManager.mainConfig } returns config
            every { serviceManager.groupService.getGroup(any()) } answers { groups[firstArg<String>()] }
            every { serviceManager.syncService } returns null
        }
        return StorageService(plugin, scope).also {
            it.initialize()
            services.add(it)
        }
    }

    private fun data(vararg items: Pair<Int, Material>) =
        PlayerData(uuid, "Tester", "survival", GameMode.SURVIVAL).apply {
            items.forEach { (slot, material) -> mainInventory[slot] = ItemStack(material, 2) }
        }

    private fun yamlFile(folder: File) = File(folder, "data/players/$uuid/survival_SURVIVAL.yml")

    private fun quarantined(folder: File): List<File> =
        File(folder, "data/quarantine/$uuid").listFiles()?.toList() ?: emptyList()

    private fun sqlite(folder: File, sql: String, vararg args: String) {
        DriverManager.getConnection("jdbc:sqlite:${File(folder, "data/inventories.db").absolutePath}").use { conn ->
            conn.prepareStatement(sql).use { stmt ->
                args.forEachIndexed { i, arg -> stmt.setString(i + 1, arg) }
                stmt.executeUpdate()
            }
        }
    }

    /** Replaces the stored main inventory with something that is not an inventory at all. */
    private fun corruptMainInventory(folder: File, type: StorageType) {
        when (type) {
            StorageType.YAML -> yamlFile(folder).writeText(
                yamlFile(folder).readText().replace(Regex("(?m)^  main:$"), "  main: 5\n  replaced-main:")
            )
            else -> sqlite(
                folder,
                "UPDATE xinventories_player_data SET main_inventory = ? WHERE uuid = ? AND gamemode = 'SURVIVAL'",
                "this is not base64 %%%", uuid.toString()
            )
        }
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a missing entry is Missing")
    fun missingIsMissing(type: StorageType): Unit = runBlocking {
        val service = service(dataFolder("missing-$type"), type)

        assertEquals(LoadResult.Missing, service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL))
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a corrupt inventory is Failed, not empty, and the record is left alone and copied aside")
    fun corruptRecordFails(type: StorageType): Unit = runBlocking {
        val folder = dataFolder("corrupt-$type")
        assertTrue(service(folder, type).savePlayerData(data(0 to Material.DIAMOND)))
        services.removeAt(0).shutdown()
        corruptMainInventory(folder, type)
        val before = if (type == StorageType.YAML) yamlFile(folder).readText() else null

        val service = service(folder, type)
        val result = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertInstanceOf(LoadResult.Failed::class.java, result)
        assertNull(service.loadPlayerData(uuid, "survival", GameMode.SURVIVAL), "the nullable API reports no data")
        assertThrows(UnreadableRecordException::class.java) {
            runBlocking { service.loadPlayerDataForUpdate(uuid, "survival", GameMode.SURVIVAL) }
        }
        val copy = (result as LoadResult.Failed).quarantinedTo
        assertNotNull(copy, "the corrupt record is copied to the quarantine folder")
        assertTrue(copy!!.exists())
        assertEquals(listOf(copy), quarantined(folder))
        if (type == StorageType.YAML) {
            assertEquals(before, yamlFile(folder).readText(), "the record itself is untouched")
        } else {
            assertTrue(copy.readText().contains("this is not base64"), "the quarantined row holds the raw column")
        }
        assertFalse(service.cache.contains(uuid, "survival", GameMode.SURVIVAL), "a failed load is not cached")
    }

    @Test
    @DisplayName("a YAML file that does not parse is Failed, not empty")
    fun unparsableYamlFails(): Unit = runBlocking {
        val folder = dataFolder("unparsable")
        service(folder, StorageType.YAML).savePlayerData(data(0 to Material.DIAMOND))
        services.removeAt(0).shutdown()
        // A write cut off mid-line.
        val text = yamlFile(folder).readText()
        yamlFile(folder).writeText(text.substring(0, text.indexOf("inventory:")) + "inventory:\n  main:\n    '0': {id: \"minecraft:dia")

        val result = service(folder, StorageType.YAML).loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertInstanceOf(LoadResult.Failed::class.java, result)
    }

    @Test
    @DisplayName("an empty YAML file is Failed, not empty")
    fun emptyYamlFails(): Unit = runBlocking {
        val folder = dataFolder("empty-file")
        yamlFile(folder).apply { parentFile.mkdirs() }.writeText("")

        val result = service(folder, StorageType.YAML).loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertInstanceOf(LoadResult.Failed::class.java, result)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("one unreadable item is left out, the rest of the section is kept, the raw record is copied")
    fun oneUnreadableItem(type: StorageType): Unit = runBlocking {
        val folder = dataFolder("one-item-$type")
        service(folder, type).savePlayerData(data(0 to Material.DIAMOND, 1 to Material.EMERALD))
        services.removeAt(0).shutdown()
        when (type) {
            StorageType.YAML -> yamlFile(folder).writeText(
                yamlFile(folder).readText().replace("minecraft:emerald", "minecraft:not_a_real_item")
            )
            else -> {
                // Slot 0 a diamond, slot 1 something that is not an item.
                val bytes = ByteArrayOutputStream().also { out ->
                    BukkitObjectOutputStream(out).use {
                        it.writeInt(2)
                        it.writeInt(0); it.writeObject(ItemStack(Material.DIAMOND, 2))
                        it.writeInt(1); it.writeObject("not an item")
                    }
                }.toByteArray()
                sqlite(
                    folder,
                    "UPDATE xinventories_player_data SET main_inventory = ? WHERE uuid = ?",
                    Base64Coder.encodeLines(bytes), uuid.toString()
                )
            }
        }

        val result = service(folder, type).loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertInstanceOf(LoadResult.Found::class.java, result)
        val found = result as LoadResult.Found
        assertEquals(1, found.data.unreadableItems)
        assertEquals(Material.DIAMOND, found.data.mainInventory[0]?.type, "the readable item is kept")
        assertNull(found.data.mainInventory[1])
        assertNotNull(found.quarantinedTo)
        assertTrue(found.quarantinedTo!!.exists())
        if (type == StorageType.YAML) {
            assertTrue(found.quarantinedTo!!.readText().contains("minecraft:not_a_real_item"))
        }
    }

    @Test
    @DisplayName("reading all records first (a backup, a search) does not hide the unreadable item from the load after it")
    fun readingAllDoesNotCacheAPart(): Unit = runBlocking {
        val folder = dataFolder("all-then-one")
        service(folder, StorageType.YAML).savePlayerData(data(0 to Material.DIAMOND, 1 to Material.EMERALD))
        services.removeAt(0).shutdown()
        yamlFile(folder).writeText(yamlFile(folder).readText().replace("minecraft:emerald", "minecraft:not_a_real_item"))

        val storage = service(folder, StorageType.YAML)
        assertEquals(1, storage.loadAllPlayerDataResult(uuid).data.values.single().unreadableItems)
        val found = storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) as LoadResult.Found
        assertNotNull(found.quarantinedTo, "the original record is copied before anything can be saved over it")

        val onSpigot = service(folder, StorageType.YAML)
        ServerPlatform.override(SpigotBridge)
        try {
            onSpigot.loadAllPlayerDataResult(uuid)
            assertInstanceOf(LoadResult.Failed::class.java, onSpigot.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL))
        } finally {
            ServerPlatform.override(null)
        }
    }

    @Test
    @DisplayName("on Spigot a record with items it cannot read (Paper wrote them) is left untouched, not emptied")
    fun paperItemsOnSpigot(): Unit = runBlocking {
        val folder = dataFolder("paper-items-on-spigot")
        service(folder, StorageType.YAML).savePlayerData(data(0 to Material.DIAMOND, 1 to Material.EMERALD))
        services.removeAt(0).shutdown()
        yamlFile(folder).writeText(yamlFile(folder).readText().replace("minecraft:emerald", "minecraft:not_a_real_item"))
        val before = yamlFile(folder).readText()
        ServerPlatform.override(SpigotBridge)
        try {
            assertInstanceOf(LoadResult.Failed::class.java, service(folder, StorageType.YAML).loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL))
        } finally {
            ServerPlatform.override(null)
        }
        assertEquals(before, yamlFile(folder).readText())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("loading all records names a corrupt record instead of skipping it")
    fun loadAllReportsCorruptRecords(type: StorageType): Unit = runBlocking {
        val folder = dataFolder("load-all-$type")
        val first = service(folder, type)
        assertTrue(first.savePlayerData(data(0 to Material.DIAMOND)))
        assertTrue(
            first.savePlayerData(
                PlayerData(uuid, "Tester", "survival", GameMode.CREATIVE).apply { mainInventory[0] = ItemStack(Material.STONE) }
            )
        )
        services.removeAt(0).shutdown()
        corruptMainInventory(folder, type)

        val result = service(folder, type).storage.loadAllPlayerDataResult(uuid)

        assertEquals(1, result.failures.size, "the corrupt SURVIVAL record is reported: ${result.failures}")
        assertEquals(listOf(GameMode.CREATIVE), result.data.values.map { it.gameMode }, "the readable record is read")
    }

    @Test
    @DisplayName("a YAML file that does not parse is reported by load-all")
    fun loadAllReportsUnparsableYaml(): Unit = runBlocking {
        val folder = dataFolder("load-all-unparsable")
        service(folder, StorageType.YAML).savePlayerData(data(0 to Material.DIAMOND))
        services.removeAt(0).shutdown()
        yamlFile(folder).writeText("inventory:\n  main:\n    '0': {id: \"minecraft:dia")

        val result = service(folder, StorageType.YAML).loadAllPlayerDataResult(uuid)

        assertTrue(result.data.isEmpty())
        assertEquals(setOf("survival_SURVIVAL.yml"), result.failures.keys)
    }

    @Test
    @DisplayName("unreadable items with no quarantine copy fail the whole load")
    fun unreadableItemsWithoutQuarantineFail(): Unit = runBlocking {
        val folder = dataFolder("no-quarantine")
        service(folder, StorageType.YAML).savePlayerData(data(0 to Material.DIAMOND, 1 to Material.EMERALD))
        services.removeAt(0).shutdown()
        yamlFile(folder).writeText(yamlFile(folder).readText().replace("minecraft:emerald", "minecraft:not_a_real_item"))
        // A plain file where the quarantine folder should be: the copy cannot be written.
        File(folder, "data/quarantine").writeText("in the way")
        val before = yamlFile(folder).readText()

        val service = service(folder, StorageType.YAML)
        val result = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertInstanceOf(LoadResult.Failed::class.java, result)
        assertFalse(service.cache.contains(uuid, "survival", GameMode.SURVIVAL), "a failed load is not cached")
        assertEquals(before, yamlFile(folder).readText(), "the record itself is untouched")
    }

    @Test
    @DisplayName("YAML saves leave no temporary file behind and replace the previous file whole")
    fun yamlSaveIsAtomic(): Unit = runBlocking {
        val folder = dataFolder("atomic")
        val service = service(folder, StorageType.YAML)

        assertTrue(service.savePlayerData(data(0 to Material.DIAMOND)))
        assertTrue(service.savePlayerData(data(0 to Material.EMERALD)))

        assertEquals(listOf("survival_SURVIVAL.yml"), yamlFile(folder).parentFile.list()?.sorted())
        services.removeAt(0).shutdown()
        assertEquals(
            Material.EMERALD,
            service(folder, StorageType.YAML).loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type
        )
    }
}
