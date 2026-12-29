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
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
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
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.YamlStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

/**
 * Groups with `separate-gamemode-inventories: false` against real YAML and SQLite storage.
 *
 * Before 1.3.0 such a group was saved under the player's gamemode and loaded from the combined
 * slot, so nothing saved was ever found again. These tests drive the real [StorageService] and the
 * real backends in a temp directory: one slot for saves and loads, and a fallback that finds the
 * data older versions wrote.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Combined (non gamemode-separated) storage slot")
class CombinedSlotStorageTest {

    @TempDir
    lateinit var tempDir: Path

    private val uuid = UUID.fromString("0a0a0a0a-1111-2222-3333-444444444444")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val services = mutableListOf<StorageService>()

    private val groups = mapOf(
        "creative" to Group("creative", settings = GroupSettings(separateGameModeInventories = false)),
        "creative_plots" to Group("creative_plots", settings = GroupSettings(separateGameModeInventories = false)),
        "survival" to Group("survival", settings = GroupSettings(separateGameModeInventories = true))
    )

    @BeforeAll
    fun setUpServer() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("CombinedSlotStorageTest"), debug = false)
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

    private fun plugin(folder: File, type: StorageType, globalSeparation: Boolean = true): MockedPlugin {
        val config = MainConfig(
            storage = StorageConfig(type = type, sqlite = SqliteConfig(file = "data/inventories.db")),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            // Synchronous saves: every save is on disk when savePlayerData returns.
            features = FeaturesConfig(asyncSaving = false, separateGamemodeInventories = globalSeparation)
        )
        return mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
            every { configManager.mainConfig } returns config
            every { serviceManager.groupService.getGroup(any()) } answers { groups[firstArg<String>()] }
            every { serviceManager.syncService } returns null
        }
    }

    /** A fresh StorageService (empty cache) over [folder], as after a server restart. */
    private suspend fun service(folder: File, type: StorageType, globalSeparation: Boolean = true): StorageService =
        StorageService(plugin(folder, type, globalSeparation), scope).also {
            it.initialize()
            services.add(it)
        }

    /** The bare backend, used to write data the way 1.2.1 did (always under the gamemode). */
    private suspend fun rawStorage(folder: File, type: StorageType): Storage {
        val plugin = plugin(folder, type)
        return when (type) {
            StorageType.YAML -> YamlStorage(plugin)
            StorageType.SQLITE -> SqliteStorage(plugin, "data/inventories.db")
            else -> error("not covered")
        }.also { it.initialize() }
    }

    private fun data(group: String, gameMode: GameMode, item: Material, savedAt: Long = 1_700_000_000_000L) =
        PlayerData(uuid, "Tester", group, gameMode).apply {
            mainInventory[0] = ItemStack(item, 3)
            timestamp = Instant.ofEpochMilli(savedAt)
        }

    private fun playerFiles(folder: File): List<String> =
        File(folder, "data/players/$uuid").list()?.sorted() ?: emptyList()

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("data saved in one gamemode is loaded in another, after a restart")
    fun roundTripAcrossGameModes(type: StorageType) = runBlocking {
        val folder = dataFolder("roundtrip-$type")

        assertTrue(service(folder, type).savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIAMOND)))
        services.removeAt(0).shutdown()

        val loaded = service(folder, type).loadPlayerData(uuid, "creative", GameMode.CREATIVE)

        assertNotNull(loaded, "the inventory saved in SURVIVAL must be found when loading in CREATIVE")
        assertEquals(Material.DIAMOND, loaded!!.mainInventory[0]?.type)
        assertTrue(loaded.combined)
        assertEquals(GameMode.SURVIVAL, loaded.gameMode, "the gamemode the data was captured in is kept")
        if (type == StorageType.YAML) {
            assertEquals(listOf("creative_DEFAULT.yml"), playerFiles(folder))
        }
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("save and load use the same cache entry within one session")
    fun oneCacheKey(type: StorageType) = runBlocking {
        val service = service(dataFolder("cache-$type"), type)

        service.savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIAMOND))
        service.savePlayerData(data("creative", GameMode.CREATIVE, Material.EMERALD))

        assertEquals(1, service.cache.getAllForPlayer(uuid).size, "one group, one slot, one cache entry")
        for (gameMode in GameMode.entries) {
            assertEquals(
                Material.EMERALD,
                service.loadPlayerData(uuid, "creative", gameMode)?.mainInventory?.get(0)?.type,
                "loading in $gameMode"
            )
        }
        assertEquals(1, service.storage.getEntryCount())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("gamemode-separated groups still keep one entry per gamemode")
    fun separatedGroupsUnchanged(type: StorageType) = runBlocking {
        val folder = dataFolder("separated-$type")
        val service = service(folder, type)

        service.savePlayerData(data("survival", GameMode.SURVIVAL, Material.DIAMOND))
        service.savePlayerData(data("survival", GameMode.CREATIVE, Material.EMERALD))
        services.removeAt(0).shutdown()
        val reloaded = service(folder, type)

        assertEquals(Material.DIAMOND, reloaded.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
        assertEquals(Material.EMERALD, reloaded.loadPlayerData(uuid, "survival", GameMode.CREATIVE)?.mainInventory?.get(0)?.type)
        assertNull(reloaded.loadPlayerData(uuid, "survival", GameMode.ADVENTURE))
        assertEquals(2, reloaded.storage.getEntryCount())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("data written per gamemode by 1.2.1 is found: the most recently saved entry wins")
    fun legacyFallbackPicksMostRecent(type: StorageType) = runBlocking {
        val folder = dataFolder("legacy-$type")
        rawStorage(folder, type).apply {
            savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIRT, savedAt = 1_000))
            savePlayerData(data("creative", GameMode.CREATIVE, Material.DIAMOND, savedAt = 3_000))
            savePlayerData(data("creative", GameMode.ADVENTURE, Material.STONE, savedAt = 2_000))
            shutdown()
        }

        val service = service(folder, type)
        val loaded = service.loadPlayerData(uuid, "creative", GameMode.SURVIVAL)

        assertNotNull(loaded, "1.2.1 data must not be invisible")
        assertEquals(Material.DIAMOND, loaded!!.mainInventory[0]?.type, "most recently saved entry")
        assertTrue(loaded.combined)

        // The next save writes the combined slot, which then takes precedence over the old entries.
        loaded.mainInventory[0] = ItemStack(Material.EMERALD, 1)
        loaded.timestamp = Instant.ofEpochMilli(4_000)
        assertTrue(service.savePlayerData(loaded))
        services.removeAt(0).shutdown()

        val again = service(folder, type)
        assertEquals(Material.EMERALD, again.loadPlayerData(uuid, "creative", GameMode.ADVENTURE)?.mainInventory?.get(0)?.type)
        assertEquals(4, again.storage.getEntryCount(), "the per-gamemode entries are left in place")
    }

    /** Log lines [block] wrote through [Logging], at any level. */
    private suspend fun logged(block: suspend () -> Unit): List<String> {
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val handler = object : java.util.logging.Handler() {
            override fun publish(record: java.util.logging.LogRecord) { lines += record.message }
            override fun flush() {}
            override fun close() {}
        }
        val logger = Logger.getLogger("CombinedSlotStorageTest")
        logger.addHandler(handler)
        try {
            block()
        } finally {
            logger.removeHandler(handler)
        }
        return lines.toList()
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("the newest record of a gamemode-separated group is found without claiming the group keeps one inventory")
    fun newestOfSeparatedGroupIsNotTheLegacyFallback(type: StorageType) = runBlocking {
        val folder = dataFolder("newest-$type")
        val service = service(folder, type)
        service.savePlayerData(data("survival", GameMode.SURVIVAL, Material.DIRT, savedAt = 1_000))
        service.savePlayerData(data("survival", GameMode.CREATIVE, Material.DIAMOND, savedAt = 3_000))
        services.removeAt(0).shutdown()
        val restarted = service(folder, type)

        var newest: PlayerData? = null
        val lines = logged { newest = restarted.loadPlayerData(uuid, "survival", null) }

        assertEquals(Material.DIAMOND, newest?.mainInventory?.get(0)?.type, "the record saved last")
        assertEquals(GameMode.CREATIVE, newest!!.gameMode)
        assertFalse(newest!!.combined, "it stays the CREATIVE slot's record; it is not to be saved as a combined one")
        assertTrue(lines.none { "keeps one inventory for all gamemodes" in it }, lines.toString())
        assertEquals(2, restarted.storage.getEntryCount())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("the old per-gamemode data of a group that keeps one inventory is still reported as such")
    fun legacyFallbackStillLogged(type: StorageType) = runBlocking {
        val folder = dataFolder("legacy-log-$type")
        rawStorage(folder, type).apply {
            savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIRT, savedAt = 1_000))
            shutdown()
        }
        val lines = logged { service(folder, type).loadPlayerData(uuid, "creative", GameMode.CREATIVE) }
        assertTrue(lines.any { "Group 'creative' keeps one inventory for all gamemodes" in it }, lines.toString())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("legacy entries saved at the same instant resolve to SURVIVAL first")
    fun legacyFallbackTieBreak(type: StorageType) = runBlocking {
        val folder = dataFolder("legacy-tie-$type")
        rawStorage(folder, type).apply {
            savePlayerData(data("creative", GameMode.CREATIVE, Material.DIAMOND, savedAt = 1_000))
            savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIRT, savedAt = 1_000))
            savePlayerData(data("creative", GameMode.SPECTATOR, Material.STONE, savedAt = 1_000))
            shutdown()
        }

        val loaded = service(folder, type).loadPlayerData(uuid, "creative", GameMode.CREATIVE)

        assertEquals(Material.DIRT, loaded?.mainInventory?.get(0)?.type)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("turning the global switch off makes every group use its combined slot")
    fun globalSwitchOff(type: StorageType) = runBlocking {
        val folder = dataFolder("global-off-$type")
        val service = service(folder, type, globalSeparation = false)

        service.savePlayerData(data("survival", GameMode.SURVIVAL, Material.DIAMOND))

        assertEquals(false, service.isGameModeSeparated("survival"))
        assertEquals(Material.DIAMOND, service.loadPlayerData(uuid, "survival", GameMode.CREATIVE)?.mainInventory?.get(0)?.type)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("deleting a group's data removes the combined slot and legacy entries, and nothing of a group with a longer name")
    fun deleteIsExact(type: StorageType) = runBlocking {
        val folder = dataFolder("delete-$type")
        rawStorage(folder, type).apply {
            savePlayerData(data("creative", GameMode.SURVIVAL, Material.DIRT))
            shutdown()
        }
        val service = service(folder, type)
        service.savePlayerData(data("creative", GameMode.CREATIVE, Material.DIAMOND))
        service.savePlayerData(data("creative_plots", GameMode.CREATIVE, Material.EMERALD))

        assertTrue(service.deletePlayerData(uuid, "creative", GameMode.CREATIVE))

        assertNull(service.loadPlayerData(uuid, "creative", GameMode.SURVIVAL))
        assertFalse(service.storage.hasPlayerData(uuid, "creative", null))
        assertEquals(
            Material.EMERALD,
            service.storage.loadPlayerData(uuid, "creative_plots", null)?.mainInventory?.get(0)?.type,
            "creative_plots must survive deleting creative"
        )
    }

    @Test
    @DisplayName("a SQLite database created by 1.2.1 gains the actual_gamemode column and keeps its rows")
    fun sqliteSchemaMigration() = runBlocking {
        val folder = dataFolder("sqlite-migration")
        val dbFile = File(folder, "data/inventories.db").apply { parentFile.mkdirs() }
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                // The 1.2.1 schema: no actual_gamemode column.
                stmt.execute(SCHEMA_1_2_1)
                stmt.execute(
                    "INSERT INTO xinventories_player_data (uuid, player_name, group_name, gamemode, timestamp) " +
                        "VALUES ('$uuid', 'Tester', 'creative', 'CREATIVE', 5000)"
                )
            }
        }

        val service = service(folder, StorageType.SQLITE)
        val loaded = service.loadPlayerData(uuid, "creative", GameMode.SURVIVAL)

        assertNotNull(loaded)
        assertEquals(GameMode.CREATIVE, loaded!!.gameMode)
        assertTrue(service.savePlayerData(loaded), "saving must work against the migrated schema")
        assertEquals(2, service.storage.getEntryCount())
    }

    private companion object {
        /** The player data table as 1.2.1 created it in SQLite. */
        val SCHEMA_1_2_1 = """
            CREATE TABLE IF NOT EXISTS xinventories_player_data (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL,
                player_name TEXT NOT NULL,
                group_name TEXT NOT NULL,
                gamemode TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                health REAL NOT NULL DEFAULT 20.0,
                max_health REAL NOT NULL DEFAULT 20.0,
                food_level INTEGER NOT NULL DEFAULT 20,
                saturation REAL NOT NULL DEFAULT 5.0,
                exhaustion REAL NOT NULL DEFAULT 0.0,
                experience REAL NOT NULL DEFAULT 0.0,
                level INTEGER NOT NULL DEFAULT 0,
                total_experience INTEGER NOT NULL DEFAULT 0,
                main_inventory TEXT,
                armor_inventory TEXT,
                offhand TEXT,
                ender_chest TEXT,
                potion_effects TEXT,
                balances TEXT,
                version INTEGER NOT NULL DEFAULT 0,
                statistics TEXT,
                advancements TEXT,
                recipes TEXT,
                is_flying INTEGER NOT NULL DEFAULT 0,
                allow_flight INTEGER NOT NULL DEFAULT 0,
                display_name TEXT,
                fall_distance REAL NOT NULL DEFAULT 0.0,
                fire_ticks INTEGER NOT NULL DEFAULT 0,
                maximum_air INTEGER NOT NULL DEFAULT 300,
                remaining_air INTEGER NOT NULL DEFAULT 300,
                UNIQUE(uuid, group_name, gamemode)
            )
        """.trimIndent()
    }
}
