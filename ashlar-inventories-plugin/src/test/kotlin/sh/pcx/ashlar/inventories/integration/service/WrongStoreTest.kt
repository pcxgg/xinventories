package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.WrongStore
import sh.pcx.ashlar.inventories.internal.storage.WrongStoreException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

@DisplayName("Starting on a storage that is not the one with the inventories")
class WrongStoreTest {

    @TempDir
    lateinit var folder: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val yaml = StorageConfig(type = StorageType.YAML, sqlite = SqliteConfig(file = "data/inventories.db"))
    private val sqlite = yaml.copy(type = StorageType.SQLITE)
    private var config = yaml
    private val player = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("WrongStoreTest"), debug = false)
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
        MockBukkit.unmock()
    }

    private suspend fun start(with: StorageConfig): StorageService {
        config = with
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder.toFile()
            every { configManager.mainConfig } answers { MainConfig(storage = this@WrongStoreTest.config) }
        }
        return StorageService(plugin, scope).also { it.initialize() }
    }

    private suspend fun StorageService.record() =
        assertTrue(savePlayerDataImmediate(PlayerData(player, "Alex", "survival", GameMode.SURVIVAL)))

    private suspend fun runWithRecords(with: StorageConfig) = start(with).run { record(); shutdown() }

    private suspend fun assertProtected(with: StorageConfig, vararg because: String) {
        val service = start(with)
        assertFalse(service.isAvailable, "protected mode: nothing is loaded or saved")
        because.forEach { assertTrue(it in service.unavailableReason(), service.unavailableReason()) }
        service.shutdown()
    }

    private suspend fun assertWorks(with: StorageConfig, records: Int) {
        val service = start(with)
        assertTrue(service.isAvailable, service.unavailableReason())
        assertEquals(records, service.getEntryCount())
        service.shutdown()
    }

    @Test
    fun `sqlite while the YAML files have the inventories`(): Unit = runBlocking {
        runWithRecords(yaml)
        File(folder.toFile(), "last-run.yml").delete() // as after 1.3, which had none
        assertProtected(sqlite, "data/players", "/ashinv convert yaml sqlite")
        assertWorks(yaml, records = 1)
    }

    @Test
    fun `YAML while the SQLite file has them`(): Unit = runBlocking {
        runWithRecords(sqlite)
        File(folder.toFile(), "last-run.yml").delete()
        assertProtected(yaml, "data/inventories.db", "/ashinv convert sqlite yaml")
        assertWorks(sqlite, records = 1)
    }

    @Test
    fun `another table prefix or file than the last run`(): Unit = runBlocking {
        runWithRecords(sqlite)
        assertProtected(sqlite.copy(tablePrefix = "ashinv_"), "prefix ashinv_", "the last run had them", "prefix xinventories_")
        assertProtected(sqlite.copy(sqlite = SqliteConfig(file = "data/other.db")), "data/other.db", "data/inventories.db")
        assertWorks(sqlite, records = 1)
    }

    @Test
    fun `an emptied or new storage is fine, and one that already holds records too`(): Unit = runBlocking {
        assertWorks(sqlite, records = 0)
        assertWorks(yaml, records = 0)
        runWithRecords(sqlite)
        start(sqlite).run { deleteAllPlayerData(player); shutdown() }
        assertWorks(sqlite, records = 0)
        // Both hold records (converted, the originals kept): either is a choice the owner made.
        File(folder.toFile(), "last-run.yml").delete()
        File(folder.toFile(), "data/inventories.db").delete()
        runWithRecords(yaml)
        val service = start(yaml)
        folder.resolve("data/players").toFile().renameTo(folder.resolve("away").toFile())
        service.shutdown()
        runWithRecords(sqlite.also { File(folder.toFile(), "last-run.yml").delete() })
        folder.resolve("data/players").toFile().deleteRecursively()
        folder.resolve("away").toFile().renameTo(folder.resolve("data/players").toFile())
        assertWorks(sqlite, records = 1)
        assertWorks(yaml, records = 1)
    }

    @Test
    fun `a reload does not move a running server onto an empty storage`(): Unit = runBlocking {
        val service = start(yaml)
        service.record()
        config = sqlite
        assertThrows<WrongStoreException> { runBlocking { service.switchToConfiguredBackend() } }
        assertTrue(service.isAvailable)
        assertEquals(StorageType.YAML, service.connectionStatus().type)
        assertEquals(1, service.getEntryCount())
        service.shutdown()
    }

    @Test
    fun `what is remembered names no user and no password`() {
        val server = SqlServerConfig(host = "db", port = 3307, database = "inv", username = "someone", password = "secret")
        val mysql = StorageConfig(type = StorageType.MYSQL, mysql = server)
        val text = WrongStore.describe(mysql)
        assertEquals("MySQL/MariaDB database inv on db:3307, prefix xinventories_", text)
        assertEquals(text, WrongStore.describe(mysql.copy(type = StorageType.MARIADB)), "the same database through another driver")
    }
}
