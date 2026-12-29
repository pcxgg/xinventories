package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.SyncService
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.DataServiceContract
import sh.pcx.ashlar.inventories.testsupport.blocking
import sh.pcx.ashlar.inventories.testkit.RecordingLog
import java.nio.file.Path
import java.util.UUID
import java.util.function.IntConsumer
import java.util.logging.Logger

/**
 * The kit's data service contract on [StorageService], for its one kind of write: a player's
 * inventory record. Its storage thread is a coroutine scope on a test scheduler: [round] runs what
 * is due now, [advance] moves the virtual clock. The SQLite storage behind it answers at once
 * ([blocking]), so a round completes within the call.
 */
@DisplayName("Data service contract (StorageService, inventory records)")
class DataServiceContractTest : DataServiceContract<StorageService, Storage>() {

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val started = mutableSetOf<StorageService>()
    private val announcers = mutableMapOf<StorageService, MutableList<IntConsumer>>()

    @AfterEach
    fun cancelScope() = scope.cancel()

    private fun uuid(n: Int) = UUID(0xC0FFEEL, n.toLong())

    private fun pluginFor(folder: Path, syncService: SyncService? = null): MockedPlugin {
        val dataFolder = folder.toFile()
        return mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns dataFolder
            val configManager = mockk<ConfigManager>(relaxed = true)
            every { this@mockk.configManager } returns configManager
            // Write-behind off: each save is written by the next round, and a refused one is retried.
            every { configManager.mainConfig } returns MainConfig(
                cache = CacheConfig(enabled = true, maxSize = 1000, ttlMinutes = 30, writeBehindSeconds = 0),
                features = FeaturesConfig(asyncSaving = true)
            )
            every { serviceManager.groupService.getGroup(any()) } returns null
            every { serviceManager.syncService } returns syncService
        }
    }

    override fun change(service: StorageService, n: Int) {
        runBlocking { service.savePlayerData(PlayerData(uuid(n), "Player$n", GROUP, GameMode.SURVIVAL).apply { level = n }) }
    }

    override fun cached(service: StorageService, n: Int): Boolean =
        service.cache.getAllForPlayer(uuid(n)).values.any { it.group == GROUP && it.level == n }

    override fun stored(storage: Storage, n: Int): Int =
        runBlocking { storage.loadAllPlayerData(uuid(n)) }.values.count { it.group == GROUP && it.level == n }

    /** Every written record is announced to the other servers (network sync). */
    override fun announces(): Boolean = true

    override fun onSaved(service: StorageService, saved: IntConsumer) {
        announcers.getOrPut(service) { mutableListOf() } += saved
    }

    override fun storageType(): Class<Storage> = Storage::class.java

    override fun neverFail(): Set<String> = setOf("shutdown")

    override fun newStorage(): Storage = blocking(SqliteStorage(pluginFor(folder), "data/contract.db"))

    override fun initStorage(storage: Storage) = runBlocking { storage.initialize() }

    override fun closeStorage(storage: Storage) = runBlocking { storage.shutdown() }

    override fun newService(storage: Storage, log: RecordingLog): StorageService {
        Logging.init(Logger.getLogger("DataServiceContract-${System.identityHashCode(log)}").apply {
            useParentHandlers = false
            addHandler(log)
        }, debug = false)
        val listeners = mutableListOf<IntConsumer>()
        val sync = mockk<SyncService>(relaxed = true) {
            every { isEnabled } returns true
            every { broadcastUpdate(any(), any(), any()) } answers {
                val n = firstArg<UUID>().leastSignificantBits.toInt()
                listeners.forEach { it.accept(n) }
            }
        }
        return StorageService(pluginFor(folder, sync), scope).also { service ->
            service.retryIntervalMillis = RETRY_MILLIS
            announcers[service] = listeners
            pendingStorage[service] = storage
        }
    }

    private val pendingStorage = mutableMapOf<StorageService, Storage>()

    override fun startService(service: StorageService) {
        runBlocking { service.initialize(pendingStorage.getValue(service), journalFile().toFile()) }
        started += service
    }

    override fun closeService(service: StorageService) {
        runBlocking { service.shutdown() }
    }

    override fun pendingWrites(service: StorageService): Int = service.cache.getDirtyCount()

    /** Storage took the last write: no save is waiting in the journal for it. */
    override fun healthy(service: StorageService): Boolean = !service.hasJournalledSaves()

    override fun loaded(service: StorageService): Boolean = service in started

    override fun maintenance(service: StorageService) = scheduler.runCurrent()

    override fun round() = scheduler.runCurrent()

    override fun advance(millis: Long) = scheduler.advanceTimeBy(millis)

    override fun journalFile(): Path = folder.resolve(PendingJournal.FILE_NAME)

    override fun keptAtStop(n: Int): String = "WARN Storage did not take $n save(s)"

    override fun readBack(): String = "Replaying"

    override fun journalUnreadable(): String = "ERROR ${PendingJournal.FILE_NAME} could not be read"

    private companion object {
        const val GROUP = "contract"
        const val RETRY_MILLIS = 10_000L
    }
}
