package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.TemporaryGroupAssignment
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.storage.ConditionalSaveResult
import sh.pcx.ashlar.inventories.internal.storage.PooledSqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Path
import java.sql.Connection
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Properties
import java.util.UUID
import java.util.logging.Logger

/**
 * The MySQL, MariaDB and PostgreSQL backends against real database servers.
 *
 * Skipped unless a server is named in the environment, as `host:port`:
 * `XINV_TEST_MYSQL`, `XINV_TEST_MARIADB`, `XINV_TEST_POSTGRESQL`. Each needs a database
 * `xinv_test` that user `xinv` (password `xinv`) may create tables in; override with
 * `XINV_TEST_<SERVER>_DATABASE`, `_USER`, `_PASSWORD`. MySQL may point at a MariaDB server: it
 * then exercises MySQL's driver (Connector/J, on the test class path as Spigot and Paper ship it)
 * and dialect. The MariaDB and PostgreSQL drivers are loaded the way the plugin loads them, in a
 * class loader of their own (from the jars in `jdbcDrivers.jars`).
 *
 * Every test uses fresh tables under a random prefix and drops them afterwards, `schema_version`
 * included.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Database server storage (MySQL, MariaDB, PostgreSQL)")
class ServerStorageTest {

    @TempDir
    lateinit var tempDir: Path

    private val uuid = UUID.fromString("0c0c0c0c-1111-2222-3333-444444444444")
    private val other = UUID.fromString("0d0d0d0d-1111-2222-3333-444444444444")
    private val opened = mutableListOf<PooledSqlStorage>()

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ServerStorageTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    @AfterEach
    fun dropTables() = runBlocking {
        opened.forEach { storage ->
            runCatching {
                connect(storage.server).use { conn ->
                    conn.createStatement().use { stmt ->
                        storage.schema.tables.forEach { stmt.execute("DROP TABLE IF EXISTS $it") }
                    }
                }
            }
            storage.shutdown()
        }
        opened.clear()
    }

    private fun env(server: SqlServer, suffix: String = ""): String? = System.getenv("XINV_TEST_${server.name}$suffix")

    private fun settings(server: SqlServer): SqlServerConfig {
        val address = env(server)
        assumeTrue(!address.isNullOrBlank(), "XINV_TEST_${server.name} is not set: no ${server.displayName} server to test against")
        return SqlServerConfig(
            host = address!!.substringBefore(':'),
            port = address.substringAfter(':').toInt(),
            database = env(server, "_DATABASE") ?: "xinv_test",
            username = env(server, "_USER") ?: "xinv",
            password = env(server, "_PASSWORD") ?: "xinv",
            pool = PoolConfig(maximumPoolSize = 3, minimumIdle = 1, connectionTimeout = 10_000)
        )
    }

    /** The driver jar loaded as the plugin loads it; null for MySQL, whose driver the server ships. */
    private val driverLoaders = mutableMapOf<SqlServer, ClassLoader?>()

    private fun driverLoader(server: SqlServer): ClassLoader? = driverLoaders.getOrPut(server) {
        val dependency = server.driver ?: return@getOrPut null
        val jar = System.getProperty("jdbcDrivers.jars").orEmpty().split(File.pathSeparator)
            .map(::File).first { it.name == dependency.fileName }
        URLClassLoader(arrayOf(jar.toURI().toURL()), javaClass.classLoader)
    }

    private fun connect(server: SqlServer): Connection {
        val config = settings(server)
        val driver = Class.forName(server.driverClass, true, driverLoader(server) ?: javaClass.classLoader)
            .getDeclaredConstructor().newInstance() as java.sql.Driver
        val props = Properties().apply {
            setProperty("user", config.username)
            setProperty("password", config.password)
        }
        return driver.connect(server.jdbcUrl(config), props)
    }

    private fun plugin(): XInventories = mockk(relaxed = true) {
        every { this@mockk.plugin } returns this@mockk
        every { this@mockk.dataFolder } returns tempDir.toFile()
    }

    private suspend fun storage(server: SqlServer, prefix: String = randomPrefix()): PooledSqlStorage =
        PooledSqlStorage(plugin(), server, settings(server), prefix, driverLoader(server)).also {
            opened.add(it)
            it.initialize()
        }

    private fun randomPrefix() = "t" + UUID.randomUUID().toString().replace("-", "").take(10) + "_"

    private fun fullData(
        id: UUID = uuid,
        group: String = "survival",
        gameMode: GameMode = GameMode.SURVIVAL
    ) = PlayerData(id, "Bedrock_Player_With_A_Long_Name", group, gameMode).apply {
        health = 15.5
        maxHealth = 24.0
        foodLevel = 18
        saturation = 4.5f
        exhaustion = 1.25f
        experience = 0.75f
        level = 25
        totalExperience = 1250
        timestamp = Instant.ofEpochMilli(1_700_000_000_000L)
        mainInventory[0] = ItemStack(Material.STONE, 3)
        mainInventory[35] = ItemStack(Material.TORCH, 64)
        armorInventory[3] = ItemStack(Material.EMERALD)
        offhand = ItemStack(Material.STICK)
        enderChest[26] = ItemStack(Material.NETHERITE_INGOT, 8)
        potionEffects.add(PotionEffect(PotionEffectType.SPEED, 600, 1, false, true, true))
        balances["survival"] = 12.5
        isFlying = true
        allowFlight = true
        displayName = "Display"
        fallDistance = 2.5f
        fireTicks = 40
        maximumAir = 280
        remainingAir = 100
        version = 7
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("a full record survives a save and a load")
    fun roundTrip(server: SqlServer) = runBlocking {
        val storage = storage(server)
        assertTrue(storage.savePlayerData(fullData()))

        val loaded = storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)

        assertNotNull(loaded)
        loaded!!
        assertEquals("Bedrock_Player_With_A_Long_Name", loaded.playerName)
        assertEquals(15.5, loaded.health)
        assertEquals(24.0, loaded.maxHealth)
        assertEquals(18, loaded.foodLevel)
        assertEquals(4.5f, loaded.saturation)
        assertEquals(1.25f, loaded.exhaustion)
        assertEquals(25, loaded.level)
        assertEquals(Material.TORCH, loaded.mainInventory[35]?.type)
        assertEquals(64, loaded.mainInventory[35]?.amount)
        assertEquals(Material.EMERALD, loaded.armorInventory[3]?.type)
        assertEquals(Material.STICK, loaded.offhand?.type)
        assertEquals(8, loaded.enderChest[26]?.amount)
        assertEquals(PotionEffectType.SPEED, loaded.potionEffects.single().type)
        assertEquals(12.5, loaded.balances["survival"])
        assertTrue(loaded.isFlying)
        assertTrue(loaded.allowFlight)
        assertEquals("Display", loaded.displayName)
        assertEquals(40, loaded.fireTicks)
        assertEquals(100, loaded.remainingAir)
        assertEquals(7L, loaded.version)
        assertEquals(1_700_000_000_000L, loaded.timestamp.toEpochMilli())
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("a record in Paper's byte item format, with extra state, round-trips")
    fun byteFormat(server: SqlServer) = runBlocking {
        val storage = storage(server)
        val source = fullData().apply { extra["last-location"] = mapOf("world" to "world", "x" to 1.5) }
        ItemCodec.writeFormat = ItemFormat.PAPER_BYTES
        try {
            assertTrue(storage.savePlayerData(source))
        } finally {
            ItemCodec.writeFormat = ItemFormat.BUKKIT
        }

        val loaded = storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!

        assertEquals(ItemFormat.PAPER_BYTES, loaded.storedItemFormat)
        assertEquals(PlayerDataSerializer.RECORD_FORMAT_VERSION, loaded.formatVersion)
        assertEquals(64, loaded.mainInventory[35]?.amount)
        assertEquals(Material.STICK, loaded.offhand?.type)
        assertEquals(source.extra, loaded.extra)
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("item format conversion: the table is copied, and a row is rewritten only if unchanged")
    fun backupAndRewrite(server: SqlServer) = runBlocking {
        val storage = storage(server)
        storage.savePlayerData(fullData())
        storage.savePlayerData(fullData(id = other))

        val backup = storage.backupPlayerData().removePrefix("table ")
        try {
            connect(server).use { conn ->
                conn.createStatement().executeQuery("SELECT COUNT(*) FROM $backup").use { rs ->
                    rs.next()
                    assertEquals(2, rs.getInt(1))
                }
            }

            val read = storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!
            assertTrue(storage.rewriteItemFormat(read, ItemFormat.PAPER_BYTES))
            val converted = storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!
            assertEquals(ItemFormat.PAPER_BYTES, converted.storedItemFormat)
            assertEquals(64, converted.mainInventory[35]?.amount)
            assertEquals(25, converted.level, "nothing but the items changes")

            val stale = storage.loadPlayerData(other, "survival", GameMode.SURVIVAL)!!
            storage.savePlayerData(fullData(id = other).apply { version = stale.version + 1; level = 99 })
            assertFalse(storage.rewriteItemFormat(stale, ItemFormat.PAPER_BYTES))
            assertEquals(99, storage.loadPlayerData(other, "survival", GameMode.SURVIVAL)?.level)
        } finally {
            connect(server).use { conn -> conn.createStatement().use { it.execute("DROP TABLE IF EXISTS $backup") } }
        }
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("saving again updates the row; slots, groups and players are kept apart")
    fun upsertAndQueries(server: SqlServer) = runBlocking {
        val storage = storage(server)
        storage.savePlayerData(fullData())
        storage.savePlayerData(fullData().apply { level = 30 })
        storage.savePlayerData(fullData(gameMode = GameMode.CREATIVE))
        storage.savePlayerData(fullData(group = "creative").apply { combined = true })
        storage.savePlayerData(fullData(id = other))

        assertEquals(30, storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.level)
        assertEquals(4, storage.getEntryCount())
        assertEquals(setOf(uuid, other), storage.getAllPlayerUUIDs())
        assertEquals(setOf("survival", "creative"), storage.getPlayerGroups(uuid))
        assertTrue(storage.hasPlayerData(uuid, "creative", null))
        assertNotNull(storage.loadPlayerData(uuid, "creative", null), "the combined slot")
        assertEquals(3, storage.loadAllPlayerData(uuid).size)

        assertTrue(storage.deletePlayerData(uuid, "survival", GameMode.CREATIVE))
        assertNull(storage.loadPlayerData(uuid, "survival", GameMode.CREATIVE))
        assertEquals(2, storage.deleteAllPlayerData(uuid))
        assertEquals(setOf(other), storage.getAllPlayerUUIDs())
        assertTrue(storage.isHealthy())
        assertTrue(storage.getStorageSize() > 0, "storage size of ${server.displayName}")
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("a conditional save never replaces a newer row another handle wrote")
    fun conditionalSave(server: SqlServer) = runBlocking {
        val prefix = randomPrefix()
        val serverA = storage(server, prefix)
        val serverB = storage(server, prefix)
        assertTrue(serverB.savePlayerData(fullData().apply { version = 200; level = 50 }))

        assertEquals(
            ConditionalSaveResult.NotNewer(200),
            serverA.savePlayerDataIfNewer(fullData().apply { version = 100; level = 10 })
        )
        assertEquals(
            ConditionalSaveResult.NotNewer(200),
            serverA.savePlayerDataIfNewer(fullData().apply { version = 200; level = 11 })
        )
        assertEquals(50, serverB.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.level)

        assertEquals(
            ConditionalSaveResult.Written,
            serverA.savePlayerDataIfNewer(fullData().apply { version = 300; level = 70 })
        )
        val stored = serverB.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!
        assertEquals(70, stored.level)
        assertEquals(300, stored.version)
        assertEquals(ConditionalSaveResult.Written, serverA.savePlayerDataIfNewer(fullData(id = other)))
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("a batch is written in one transaction")
    fun batch(server: SqlServer) = runBlocking {
        val storage = storage(server)
        val batch = (1..20).map { fullData(id = UUID.randomUUID()) }

        assertEquals(20, storage.savePlayerDataBatch(batch))
        assertEquals(20, storage.getEntryCount())
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("versions, death records and temporary groups")
    fun otherTables(server: SqlServer) = runBlocking {
        val storage = storage(server)
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)

        val version = InventoryVersion.fromStorage(
            UUID.randomUUID().toString(), uuid, "survival", GameMode.SURVIVAL, now, VersionTrigger.MANUAL,
            fullData(), mapOf("reason" to "test")
        )
        assertTrue(storage.saveVersion(version))
        assertEquals(Material.TORCH, storage.loadVersion(version.id)?.data?.mainInventory?.get(35)?.type)
        assertEquals(1, storage.loadVersions(uuid, "survival", 10).size)
        assertEquals("test", storage.loadVersions(uuid, null, 10).single().metadata["reason"])

        val death = DeathRecord.fromStorage(
            UUID.randomUUID().toString(), uuid, now, "world", 1.0, 64.0, -3.5,
            "LAVA", null, null, "survival", GameMode.SURVIVAL, fullData()
        )
        assertTrue(storage.saveDeathRecord(death))
        assertEquals(-3.5, storage.loadDeathRecord(death.id)?.z)
        assertEquals(1, storage.loadDeathRecords(uuid, 5).size)
        assertEquals(1, storage.pruneDeathRecords(now.plusSeconds(1)))

        val assignment = TemporaryGroupAssignment(uuid, "event", "survival", now.plusSeconds(60), "admin", now, "why")
        assertTrue(storage.saveTempGroupAssignment(assignment))
        assertTrue(storage.saveTempGroupAssignment(assignment.copy(temporaryGroup = "event2")))
        assertEquals("event2", storage.loadTempGroupAssignment(uuid)?.temporaryGroup)
        assertEquals(1, storage.loadAllTempGroupAssignments().size)
        assertTrue(storage.deleteTempGroupAssignment(uuid))
        assertNull(storage.loadTempGroupAssignment(uuid))

        assertTrue(storage.deleteVersion(version.id))
        assertFalse(storage.deleteVersion(version.id))
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class, names = ["MYSQL", "MARIADB"])
    @DisplayName("a table created by 1.2.1 gains the new columns, a wider player_name, and keeps its rows")
    fun migratesOldMysqlSchema(server: SqlServer) = runBlocking {
        val prefix = randomPrefix()
        connect(server).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    "CREATE TABLE ${prefix}player_data (id BIGINT PRIMARY KEY AUTO_INCREMENT, uuid VARCHAR(36) NOT NULL, " +
                        "player_name VARCHAR(16) NOT NULL, group_name VARCHAR(64) NOT NULL, gamemode VARCHAR(16) NOT NULL, " +
                        "timestamp BIGINT NOT NULL, health DOUBLE NOT NULL DEFAULT 20.0, max_health DOUBLE NOT NULL DEFAULT 20.0, " +
                        "food_level INT NOT NULL DEFAULT 20, saturation FLOAT NOT NULL DEFAULT 5.0, " +
                        "exhaustion FLOAT NOT NULL DEFAULT 0.0, experience FLOAT NOT NULL DEFAULT 0.0, level INT NOT NULL DEFAULT 0, " +
                        "total_experience INT NOT NULL DEFAULT 0, main_inventory MEDIUMTEXT, armor_inventory TEXT, offhand TEXT, " +
                        "ender_chest MEDIUMTEXT, potion_effects TEXT, balances TEXT, version BIGINT NOT NULL DEFAULT 0, " +
                        "UNIQUE KEY unique_player_group (uuid, group_name, gamemode))"
                )
                stmt.execute(
                    "INSERT INTO ${prefix}player_data (uuid, player_name, group_name, gamemode, timestamp, level) " +
                        "VALUES ('$uuid', 'Old', 'survival', 'SURVIVAL', 5000, 12)"
                )
            }
        }

        val storage = storage(server, prefix)

        assertEquals(12, storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.level)
        assertTrue(storage.savePlayerData(fullData()), "a 31-character name fits after the migration")
        assertEquals("Bedrock_Player_With_A_Long_Name", storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.playerName)
        assertTrue(storage.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)!!.isFlying)
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("two prefixes in one database are independent; starting again keeps the data")
    fun prefixesAndRestart(server: SqlServer) = runBlocking {
        val prefix = randomPrefix()
        val first = storage(server, prefix)
        val second = storage(server)
        first.savePlayerData(fullData())

        assertEquals(0, second.getEntryCount())
        first.shutdown()
        val again = PooledSqlStorage(plugin(), server, settings(server), prefix, driverLoader(server)).also { it.initialize() }
        try {
            assertEquals(25, again.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.level)
        } finally {
            again.shutdown()
        }
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class)
    @DisplayName("the stored player names are listed for the name index, each with its newest save")
    fun storedNames(server: SqlServer) = runBlocking {
        val storage = storage(server)
        storage.savePlayerData(fullData())
        storage.savePlayerData(fullData(group = "nether").apply { timestamp = Instant.ofEpochMilli(1_700_000_500_000L) })
        storage.savePlayerData(
            PlayerData(other, "Second", "survival", GameMode.SURVIVAL).apply { timestamp = Instant.ofEpochMilli(5_000L) }
        )

        val names = storage.loadPlayerNames().associate { it.name to (it.uuid to it.savedAt) }

        assertEquals(
            mapOf(
                "Bedrock_Player_With_A_Long_Name" to (uuid to 1_700_000_500_000L),
                "Second" to (other to 5_000L)
            ),
            names
        )
    }
}
