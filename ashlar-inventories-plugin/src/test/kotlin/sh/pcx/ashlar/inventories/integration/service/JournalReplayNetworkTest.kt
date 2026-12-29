package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.ConditionalSaveResult
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.YamlStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.util.UUID
import java.util.logging.Logger

/**
 * Saves replayed from pending-writes.bin after a restart never replace a record another server of
 * the network saved meanwhile. Two storage handles on one SQLite database stand in for two
 * servers sharing a database.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Journal replay on a network")
class JournalReplayNetworkTest {

    @TempDir
    lateinit var folder: File

    private lateinit var scope: CoroutineScope
    private val opened = mutableListOf<Storage>()
    private val player = UUID.fromString("0a0a0a0a-0000-0000-0000-00000000000a")

    @BeforeAll
    fun setUpServer() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("JournalReplayNetworkTest"), false)
    }

    @AfterAll
    fun tearDownServer() {
        MockBukkit.unmock()
    }

    @BeforeEach
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        folder.listFiles()?.forEach { it.deleteRecursively() }
    }

    @AfterEach
    fun tearDown() = runBlocking {
        scope.cancel()
        opened.forEach { it.shutdown() }
        opened.clear()
    }

    private fun plugin(): MockedPlugin = mockk<MockedPlugin>(relaxed = true).also { plugin ->
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns folder
        val configManager = mockk<ConfigManager>(relaxed = true)
        every { plugin.configManager } returns configManager
        every { configManager.mainConfig } returns MainConfig(
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 3600),
            features = FeaturesConfig(asyncSaving = true)
        )
        every { plugin.serviceManager.groupService.getGroup(any()) } returns null
        every { plugin.serviceManager.syncService } returns null
    }

    /** One server's handle on the shared database (or on the YAML folder). */
    private suspend fun handle(kind: String = "sqlite"): Storage =
        (if (kind == "yaml") YamlStorage(plugin()) else SqliteStorage(plugin(), "network.db"))
            .also { it.initialize(); opened += it }

    private fun record(level: Int, version: Long) =
        PlayerData(player, "Steve", "survival", GameMode.SURVIVAL).apply { this.level = level; this.version = version }

    /** Starts a server whose last run left [journalled] in its journal. */
    private suspend fun restartWithJournal(storage: Storage, vararg journalled: PlayerData): StorageService {
        val journal = File(folder, "server-a-${PendingJournal.FILE_NAME}")
        PendingJournal(journal).save(journalled.toList())
        return StorageService(plugin(), scope).also { it.initialize(storage, journal) }
    }

    @Test
    fun `a journalled save older than what another server saved is skipped`() = runBlocking {
        val serverA = handle()
        val serverB = handle()
        // Server A stopped during an outage with level 10 (version 100) in its journal; server B
        // then saved the player with level 50 (version 200).
        assertTrue(serverB.savePlayerData(record(level = 50, version = 200)))

        val service = restartWithJournal(serverA, record(level = 10, version = 100))

        val stored = serverB.loadPlayerData(player, "survival", GameMode.SURVIVAL)!!
        assertEquals(50, stored.level)
        assertEquals(200, stored.version)
        // Server A dropped its older copy: it loads what server B saved, and the journal is settled.
        assertEquals(50, service.loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
        assertEquals(0, service.cache.getDirtyCount())
        assertFalse(service.hasJournalledSaves())
    }

    @Test
    fun `a journalled save newer than the stored record is written`() = runBlocking {
        val serverA = handle()
        val serverB = handle()
        assertTrue(serverB.savePlayerData(record(level = 50, version = 200)))

        restartWithJournal(serverA, record(level = 70, version = 300))

        val stored = serverB.loadPlayerData(player, "survival", GameMode.SURVIVAL)!!
        assertEquals(70, stored.level)
        assertEquals(300, stored.version)
    }

    @Test
    fun `a journalled save of a slot with no record is written`() = runBlocking {
        val serverA = handle()
        restartWithJournal(serverA, record(level = 5, version = 1))

        assertEquals(5, handle().loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
    }

    @Test
    fun `a save made after the restart is written normally, over a newer stored version too`() = runBlocking {
        val serverA = handle()
        val serverB = handle()
        assertTrue(serverB.savePlayerData(record(level = 50, version = 200)))
        val service = restartWithJournal(serverA, record(level = 10, version = 100))

        // The player plays on server A now: its save goes above what it has seen.
        service.savePlayerData(record(level = 60, version = 0))
        service.flushDirtyEntries()

        assertEquals(60, serverB.loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
    }

    @ParameterizedTest
    @ValueSource(strings = ["sqlite", "yaml"])
    fun `savePlayerDataIfNewer writes only over an older version`(kind: String) = runBlocking {
        val storage = handle(kind)

        assertEquals(ConditionalSaveResult.Written, storage.savePlayerDataIfNewer(record(level = 1, version = 10)))
        assertEquals(ConditionalSaveResult.NotNewer(10), storage.savePlayerDataIfNewer(record(level = 2, version = 10)))
        assertEquals(ConditionalSaveResult.NotNewer(10), storage.savePlayerDataIfNewer(record(level = 3, version = 9)))
        assertEquals(1, storage.loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
        assertEquals(ConditionalSaveResult.Written, storage.savePlayerDataIfNewer(record(level = 4, version = 11)))
        assertEquals(4, storage.loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
    }

    @Test
    fun `the combined slot is compared on its own`() = runBlocking {
        val storage = handle()
        storage.savePlayerData(record(level = 9, version = 500))
        val combined = record(level = 3, version = 100).apply { this.combined = true }

        assertEquals(ConditionalSaveResult.Written, storage.savePlayerDataIfNewer(combined))
        assertEquals(3, storage.loadPlayerData(player, "survival", null)?.level)
        assertEquals(9, storage.loadPlayerData(player, "survival", GameMode.SURVIVAL)?.level)
    }
}
