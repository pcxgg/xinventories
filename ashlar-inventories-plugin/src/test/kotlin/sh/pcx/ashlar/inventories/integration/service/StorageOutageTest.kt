package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.service.PendingHistory
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.StorageService.Availability
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.OutageStorage
import sh.pcx.ashlar.inventories.testkit.RecordingLog
import sh.pcx.ashlar.inventories.testsupport.blocking
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

/**
 * [StorageService] when storage cannot be reached: it starts anyway (protected mode), keeps saves
 * in the cache and the journal, tries the connection again with backoff on its own scope (a test
 * scheduler here: [round] runs what is due, [advance] moves the virtual clock) and, once storage
 * answers, writes each waiting save once and tells its listeners once.
 */
@DisplayName("StorageService outage (protected mode)")
class StorageOutageTest {

    @TempDir
    lateinit var folder: Path

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val log = RecordingLog()
    private var mainConfig = MainConfig(
        cache = CacheConfig(enabled = true, maxSize = 1000, ttlMinutes = 30, writeBehindSeconds = 0),
        features = FeaturesConfig(asyncSaving = true)
    )
    private lateinit var outage: OutageStorage<Storage>
    private lateinit var checker: Storage
    private val services = mutableListOf<StorageService>()

    private val lost = mutableListOf<String>()
    private val recovered = mutableListOf<Boolean>()

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("StorageOutageTest-${System.nanoTime()}").apply {
            useParentHandlers = false
            addHandler(log)
        }, debug = false)
        outage = OutageStorage.wrap(Storage::class.java, blocking(SqliteStorage(plugin(), DB)), setOf("shutdown"))
        checker = blocking(SqliteStorage(plugin(), DB))
    }

    @AfterEach
    fun tearDown() = runBlocking {
        services.forEach { it.shutdown() }
        checker.shutdown()
        scope.cancel()
    }

    private fun plugin(): MockedPlugin {
        val dataFolder = folder.toFile()
        return mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns dataFolder
            val configManager = mockk<ConfigManager>(relaxed = true)
            every { this@mockk.configManager } returns configManager
            every { configManager.mainConfig } answers { mainConfig }
            every { serviceManager.groupService.getGroup(any()) } returns null
            every { serviceManager.syncService } returns null
        }
    }

    private fun start(): StorageService {
        val service = StorageService(plugin(), scope)
        service.retryIntervalMillis = 1_000_000L
        service.addAvailabilityListener(object : StorageService.AvailabilityListener {
            override fun onLost(reason: String) {
                lost += reason
            }

            override suspend fun onRecovered(firstConnect: Boolean) {
                recovered += firstConnect
            }
        })
        runBlocking { service.initialize(outage.storage(), folder.resolve(PendingJournal.FILE_NAME).toFile()) }
        services += service
        round()
        return service
    }

    private fun round() = scheduler.runCurrent()

    private fun advance(millis: Long) {
        scheduler.advanceTimeBy(millis)
        scheduler.runCurrent()
    }

    private fun uuid(n: Int) = UUID(0xD0D0L, n.toLong())

    private fun save(service: StorageService, n: Int, level: Int = n) = runBlocking {
        service.savePlayerData(PlayerData(uuid(n), "Player$n", GROUP, GameMode.SURVIVAL).apply { this.level = level })
    }

    /** How many records of player [n] at [level] storage holds, read through a storage of its own. */
    private fun stored(n: Int, level: Int = n): Int = runBlocking {
        if (!checker.isHealthy()) checker.initialize()
        checker.loadAllPlayerData(uuid(n)).values.count { it.group == GROUP && it.level == level }
    }

    private fun journal() = folder.resolve(PendingJournal.FILE_NAME).toFile()

    @Test
    fun `a driver message with its own full stop reads as one sentence in the console`() {
        outage.down = true
        outage.downMessage = "Connection refused."
        val service = start()
        assertEquals(Availability.CONNECTING, service.availability)
        assertTrue(log.has("ERROR Could not connect to YAML storage: Connection refused. Ashlar Inventories is"), log.toString())
        assertFalse(log.toString().contains("refused.."), log.toString())
        assertEquals("Connection refused", service.unavailableReason())
    }

    @Test
    fun `storage down at start - the service starts protected and connects once storage answers`() {
        outage.down = true
        val service = start()

        assertEquals(Availability.CONNECTING, service.availability)
        assertFalse(service.isAvailable)
        assertTrue(log.has("ERROR Could not connect to YAML storage"), log.toString())

        save(service, 1)
        round()
        assertEquals(1, service.cache.getDirtyCount(), "kept pending")
        assertTrue(journal().exists(), "and on disk, should the server stop now")
        assertEquals(1, runBlocking { service.loadPlayerData(uuid(1), GROUP, GameMode.SURVIVAL) }?.level, "served from the cache")
        val unknown = runBlocking { service.loadPlayerDataResult(uuid(2), GROUP, GameMode.SURVIVAL) }
        assertInstanceOf(StorageUnavailableException::class.java, (unknown as LoadResult.Failed).error, "unknown, not missing")

        advance(4_000)
        assertEquals(Availability.CONNECTING, service.availability, "the first retry comes after 5 s")
        outage.down = false
        advance(1_000)

        assertTrue(service.isAvailable)
        assertEquals(listOf(true), recovered, "listeners told once, as a first connection")
        assertEquals(1, stored(1), "the waiting save written once")
        assertEquals(0, service.cache.getDirtyCount())
        assertFalse(journal().exists())
        assertTrue(lost.isEmpty())

        advance(120_000)
        assertEquals(listOf(true), recovered, "and never again")
    }

    @Test
    fun `a lost connection is noticed, retried with growing pauses, and recovered once`() {
        val service = start()
        assertTrue(service.isAvailable)
        save(service, 1)
        round()
        assertEquals(1, stored(1))

        outage.down = true
        save(service, 2)
        round()
        assertEquals(Availability.LOST, service.availability, "the refused save and the failed health check")
        assertEquals(1, lost.size)
        assertEquals(1, service.cache.getDirtyCount())

        // Attempts after 5 s, 10 s more and 20 s more.
        advance(5_000)
        assertEquals(1, service.connectionStatus().attempts)
        advance(9_000)
        assertEquals(1, service.connectionStatus().attempts, "the second pause is 10 s")
        advance(1_000)
        assertEquals(2, service.connectionStatus().attempts)
        advance(20_000)
        assertEquals(3, service.connectionStatus().attempts)
        assertEquals(Availability.LOST, service.availability)

        outage.down = false
        advance(40_000)
        assertTrue(service.isAvailable)
        assertEquals(listOf(false), recovered)
        assertEquals(1, stored(2), "the save made meanwhile written once")
        assertEquals(1, stored(1), "the earlier one not written again")
        assertEquals(1, lost.size)
        assertNull(service.connectionStatus().lastError)
    }

    @Test
    fun `a save while the connection is lost waits in the journal and is not lost when the server stops`() {
        val service = start()
        outage.down = true
        save(service, 3)
        round()
        assertEquals(Availability.LOST, service.availability)
        runBlocking { service.shutdown() }
        services -= service
        assertTrue(journal().exists())
        assertEquals(1, lost.size, "stopping is not another loss")

        outage.down = false
        val next = start()
        assertTrue(next.isAvailable)
        assertEquals(1, stored(3))
        assertFalse(journal().exists())
    }

    @Test
    fun `a loss is noticed by the health check without anything being saved or read`() {
        val service = start()
        outage.down = true

        advance(29_000)
        assertEquals(Availability.CONNECTED, service.availability, "checked every 30 s")
        advance(1_000)
        assertEquals(Availability.LOST, service.availability)
        assertEquals(1, lost.size)

        outage.down = false
        advance(5_000)
        assertTrue(service.isAvailable)
        assertEquals(listOf(false), recovered)
    }

    @Test
    fun `a read that fails because storage stopped answering is reported as unavailable, not unreadable`() {
        val service = start()
        outage.down = true

        val result = runBlocking { service.loadPlayerDataResult(uuid(5), GROUP, GameMode.SURVIVAL) }

        assertInstanceOf(StorageUnavailableException::class.java, (result as LoadResult.Failed).error)
        assertEquals(Availability.LOST, service.availability)
        assertEquals(1, lost.size)
    }

    @Test
    fun `a read still waiting when the loss is noticed elsewhere is reported as unavailable, not unreadable`() {
        // Seen on a real server (e2e mysql environment, Paper 26.3): a world change's load waited
        // 30 s for a pool connection after the database went away; the health check found the
        // loss first, and the load's failure then read as an unreadable record ("could not be
        // read ... Staff have been notified") instead of holding the switch until storage is back.
        lateinit var service: StorageService
        val waiting = object : Storage by outage.storage() {
            override suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult {
                outage.down = true
                advance(service.healthCheckMillis)
                return LoadResult.Failed(java.sql.SQLTransientConnectionException("Connection is not available, request timed out after 30000ms"))
            }
        }
        service = StorageService(plugin(), scope)
        service.retryIntervalMillis = 1_000_000L
        runBlocking { service.initialize(waiting, folder.resolve(PendingJournal.FILE_NAME).toFile()) }
        services += service
        round()

        val result = runBlocking { service.loadPlayerDataResult(uuid(7), GROUP, GameMode.SURVIVAL) }

        assertEquals(Availability.LOST, service.availability)
        assertInstanceOf(StorageUnavailableException::class.java, (result as LoadResult.Failed).error)
    }

    @Test
    fun `a read waiting for a database that went away gives up as soon as the loss is found, not after the pool timeout`() {
        // Seen on a real server (e2e mysql environment, Paper 26.3): the first world change after
        // the database went away waited the pool's 30 s connection-timeout before protected mode
        // held it. The read now has storage checked after a moment and gives up when it is lost.
        var readCancelled = false
        val hanging = object : Storage by outage.storage() {
            override suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult {
                outage.down = true
                try {
                    awaitCancellation() // the pool waiting for a connection that never comes
                } finally {
                    readCancelled = true
                }
            }
        }
        val service = StorageService(plugin(), scope)
        service.retryIntervalMillis = 1_000_000L
        service.slowReadProbeMillis = 50L
        runBlocking { service.initialize(hanging, folder.resolve(PendingJournal.FILE_NAME).toFile()) }
        services += service
        round()

        val started = System.nanoTime()
        val result = runBlocking { withTimeout(5_000) { service.loadPlayerDataResult(uuid(8), GROUP, GameMode.SURVIVAL) } }
        val tookMillis = (System.nanoTime() - started) / 1_000_000

        assertTrue(tookMillis < 2_000, "gave up after $tookMillis ms")
        assertEquals(Availability.LOST, service.availability)
        assertInstanceOf(StorageUnavailableException::class.java, (result as LoadResult.Failed).error)
        assertTrue(readCancelled, "the abandoned read is cancelled")
    }

    @Test
    fun `a read that answers is not held by the check for a slow read`() {
        val service = start()
        service.slowReadProbeMillis = 0L
        save(service, 9)
        round()

        val result = runBlocking { service.loadPlayerDataResult(uuid(9), GROUP, GameMode.SURVIVAL) }

        assertEquals(9, (result as LoadResult.Found).data.level)
        assertTrue(service.isAvailable)
    }

    @Test
    fun `the pauses between attempts double from 5 s up to a minute`() {
        val service = StorageService(plugin(), scope)
        assertEquals(
            listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L, 60_000L),
            (0..6).map { service.reconnectDelayMillis(it) }
        )
    }

    @Test
    fun `a reload pointing at a working storage connects at once`() {
        outage.down = true
        val service = start()
        save(service, 4)
        round()
        assertFalse(service.isAvailable)

        mainConfig = mainConfig.copy(storage = StorageConfig(type = StorageType.SQLITE, sqlite = SqliteConfig(file = "data/other.db")))
        val previous = runBlocking { service.switchToConfiguredBackend() }

        assertEquals(StorageType.YAML, previous)
        assertTrue(service.isAvailable)
        assertEquals(StorageType.SQLITE, service.connectionStatus().type)
        assertEquals(listOf(true), recovered)
        assertEquals(0, service.cache.getDirtyCount(), "the waiting save went to the new storage")
        val other = blocking(SqliteStorage(plugin(), "data/other.db"))
        runBlocking {
            other.initialize()
            assertEquals(4, other.loadPlayerData(uuid(4), GROUP, GameMode.SURVIVAL)?.level)
            other.shutdown()
        }

        advance(120_000)
        assertEquals(listOf(true), recovered, "the old retry loop is gone")
    }

    private fun assertUnavailable(what: String, block: suspend () -> Any?) {
        val error = runCatching { runBlocking { block() } }.exceptionOrNull()
        assertInstanceOf(StorageUnavailableException::class.java, error, "$what: unavailable, not an answer")
    }

    @Test
    fun `while storage cannot be reached every reader says so instead of answering no data, and deletes are refused`() {
        outage.down = true
        val service = start()

        assertUnavailable("getAllPlayerUUIDs") { service.getAllPlayerUUIDs() }
        assertUnavailable("getPlayerGroups") { service.getPlayerGroups(uuid(1)) }
        assertUnavailable("hasPlayerData") { service.hasPlayerData(uuid(1), GROUP, GameMode.SURVIVAL) }
        assertUnavailable("loadAllPlayerDataResult") { service.loadAllPlayerDataResult(uuid(1)) }
        assertUnavailable("loadAllPlayerData") { service.loadAllPlayerData(uuid(1)) }
        assertUnavailable("getEntryCount") { service.getEntryCount() }
        assertUnavailable("deletePlayerData") { service.deletePlayerData(uuid(1), GROUP, GameMode.SURVIVAL) }
        assertUnavailable("deleteAllPlayerData") { service.deleteAllPlayerData(uuid(1)) }
        assertUnavailable("requireAvailable") { service.requireAvailable() }

        outage.down = false
        advance(5_000)
        assertTrue(service.isAvailable)
        assertEquals(emptySet<UUID>(), runBlocking { service.getAllPlayerUUIDs() }, "answers once it is back")
    }

    @Test
    fun `a reader that fails because storage stopped answering mid-run reports unavailable and the loss`() {
        val service = start()
        save(service, 1)
        round()
        outage.down = true

        assertUnavailable("getAllPlayerUUIDs") { service.getAllPlayerUUIDs() }
        assertEquals(Availability.LOST, service.availability)
        assertEquals(1, lost.size)
    }

    @Test
    fun `the players and groups listed include saves not written yet`() {
        val service = start()
        save(service, 7)
        // Not written yet: the background write has not run.
        assertTrue(uuid(7) in runBlocking { service.getAllPlayerUUIDs() })
        assertTrue(GROUP in runBlocking { service.getPlayerGroups(uuid(7)) })
    }

    private fun history() = folder.resolve(PendingHistory.FILE_NAME).toFile()

    private fun version(n: Int) = InventoryVersion.create(PlayerData(uuid(n), "Player$n", GROUP, GameMode.SURVIVAL), VersionTrigger.MANUAL)

    private fun death(n: Int) = DeathRecord(
        id = UUID.randomUUID().toString(), playerUuid = uuid(n), timestamp = Instant.now(), world = "world",
        x = 1.0, y = 64.0, z = 2.0, deathCause = "LAVA", killerName = null, killerUuid = null, group = GROUP,
        gameMode = GameMode.SURVIVAL, inventoryData = PlayerData(uuid(n), "Player$n", GROUP, GameMode.SURVIVAL)
    )

    @Test
    fun `versions and death records taken during an outage wait in pending-history and are written once storage answers`() {
        outage.down = true
        val service = start()

        assertEquals(StorageService.HistorySave.PENDING, runBlocking { service.saveVersion(version(8)) })
        assertEquals(StorageService.HistorySave.PENDING, runBlocking { service.saveDeathRecord(death(8)) })
        assertTrue(history().exists(), "on disk, not dropped")
        assertEquals(2, service.pendingHistoryCount())

        outage.down = false
        advance(5_000)
        assertTrue(service.isAvailable)

        runBlocking { if (!checker.isHealthy()) checker.initialize() }
        assertEquals(1, runBlocking { checker.loadVersions(uuid(8), null, 10) }.size)
        assertEquals(1, runBlocking { checker.loadDeathRecords(uuid(8), 10) }.size)
        assertEquals(0, service.pendingHistoryCount())
        assertFalse(history().exists())
        assertEquals(StorageService.HistorySave.WRITTEN, runBlocking { service.saveVersion(version(8)) })
    }

    @Test
    fun `a version or death record waiting for storage is kept across a restart`() {
        val service = start()
        outage.down = true
        assertEquals(StorageService.HistorySave.PENDING, runBlocking { service.saveDeathRecord(death(9)) })
        runBlocking { service.shutdown() }
        services -= service
        assertTrue(history().exists())

        outage.down = false
        val next = start()
        assertTrue(next.isAvailable)
        runBlocking { if (!checker.isHealthy()) checker.initialize() }
        assertEquals(1, runBlocking { checker.loadDeathRecords(uuid(9), 10) }.size)
        assertFalse(history().exists())
    }

    private companion object {
        const val GROUP = "outage"
        const val DB = "data/outage.db"
    }
}
