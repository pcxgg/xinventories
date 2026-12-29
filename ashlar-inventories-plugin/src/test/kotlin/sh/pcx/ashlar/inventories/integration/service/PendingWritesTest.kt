package sh.pcx.ashlar.inventories.integration.service

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.AllPlayerDataResult
import sh.pcx.ashlar.inventories.internal.storage.ConditionalSaveResult
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Saves not written to storage yet must not be lost: not when the cache evicts, not when the
 * cache is cleared, not while storage is down, not when the server stops or crashes meanwhile
 * (pending-writes.bin).
 */
@DisplayName("Pending writes")
class PendingWritesTest {

    private lateinit var scope: CoroutineScope
    private lateinit var plugin: MockedPlugin
    private lateinit var storage: Storage
    private lateinit var configManager: ConfigManager

    /** Whether the storage backend is reachable. */
    @Volatile
    private var storageUp = true

    /** What reached storage, by uuid and group. */
    private val written = ConcurrentHashMap<Pair<UUID, String>, PlayerData>()

    private val cacheCap = 10

    @TempDir
    lateinit var folder: File

    private val journalFile get() = File(folder, PendingJournal.FILE_NAME)

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("PendingWritesTest"), false)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        plugin = mockk(relaxed = true)
        configManager = mockk(relaxed = true)
        every { plugin.configManager } returns configManager
        every { configManager.mainConfig } returns MainConfig(
            cache = CacheConfig(enabled = true, maxSize = cacheCap, ttlMinutes = 30, writeBehindSeconds = 3600),
            features = FeaturesConfig(asyncSaving = true)
        )
        every { plugin.serviceManager.groupService.getGroup(any()) } returns null
        every { plugin.serviceManager.syncService } returns null

        storage = mockk(relaxed = true)
        coEvery { storage.savePlayerDataBatch(any()) } answers {
            val batch = firstArg<List<PlayerData>>()
            if (!storageUp) 0 else {
                batch.forEach { written[it.uuid to it.group] = it }
                batch.size
            }
        }
        coEvery { storage.savePlayerData(any()) } answers {
            val data = firstArg<PlayerData>()
            if (!storageUp) false else true.also { written[data.uuid to data.group] = data }
        }
        // Replayed journal saves are written only over an older stored version; nothing is stored here.
        coEvery { storage.savePlayerDataIfNewer(any()) } answers {
            val data = firstArg<PlayerData>()
            if (!storageUp) throw IllegalStateException("storage is down")
            written[data.uuid to data.group] = data
            ConditionalSaveResult.Written
        }
        coEvery { storage.loadPlayerDataResult(any(), any(), any()) } returns LoadResult.Missing
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    private fun service(): StorageService = StorageService(plugin, scope).also {
        runBlocking { it.initialize(storage, journalFile) }
    }

    private fun data(uuid: UUID, group: String = "survival") =
        PlayerData(uuid, "Player", group, GameMode.SURVIVAL).apply { level = 30; health = 7.5 }

    private fun journalled(): List<PlayerData> = PendingJournal(journalFile).load().records

    private fun asideFiles(): List<File> =
        folder.listFiles { f -> f.name.startsWith("${PendingJournal.FILE_NAME}.unreadable-") }!!.toList()

    @Test
    fun `saves made during a storage outage survive the cache filling past its cap`() = runBlocking {
        val service = service()
        storageUp = false

        val players = (1..5 * cacheCap).map { UUID.randomUUID() }
        val saved = players.associateWith { data(it) }
        saved.values.forEach { service.savePlayerData(it) }

        // The write-behind flush fails while storage is down.
        assertEquals(0, service.flushDirtyEntries())
        // Make the cache apply its size cap now rather than whenever its maintenance runs.
        service.cache.cleanUp()
        assertTrue(service.getCacheStats().size <= cacheCap, "the cache evicted down to its cap")

        // Nothing waiting is gone: every save is still pending and is what a load returns.
        assertEquals(players.size, service.cache.getDirtyCount())
        players.forEach { assertSame(saved[it], service.loadPlayerData(it, "survival", GameMode.SURVIVAL)) }
        // And every one of them is on disk, should the server stop now.
        assertEquals(players.toSet(), journalled().map { it.uuid }.toSet())

        storageUp = true
        assertEquals(players.size, service.flushDirtyEntries())
        assertEquals(players.toSet(), written.keys.map { it.first }.toSet())
        assertEquals(0, service.cache.getDirtyCount())
        // Storage took them all: the journal is gone.
        assertFalse(journalFile.exists())
        assertFalse(service.hasJournalledSaves())
    }

    /** A pending save of a new player, made while storage refuses writes but is still connected. */
    private suspend fun pendingSave(service: StorageService): PlayerData {
        storageUp = false
        val pending = data(UUID.randomUUID())
        service.savePlayerData(pending)
        assertTrue(service.isAvailable)
        return pending
    }

    /**
     * Has storage stop answering as soon as the caller waits: queued on the caller's thread, this
     * runs when a load waits for its read. A read that comes back empty has storage checked; the
     * health check fails (the backend is down) and protected mode starts.
     */
    private fun CoroutineScope.loseStorageAtTheNextWait(service: StorageService): Job {
        // Stubbed here, not in the job: MockK runs a nested event loop that would run queued work early.
        coEvery { storage.isHealthy() } returns false
        coEvery { storage.getAllPlayerUUIDs() } returns emptySet()
        return launch { runCatching { service.getAllPlayerUUIDs() } }
    }

    @Test
    fun `a load of a slot answers a save not written yet when storage is lost while it runs`() = runBlocking {
        val service = service()
        val pending = pendingSave(service)

        val losing = loseStorageAtTheNextWait(service)
        assertSame(pending, service.loadPlayerData(pending.uuid, "survival", GameMode.SURVIVAL))
        losing.join()

        assertFalse(service.isAvailable)
        assertSame(pending, service.loadPlayerData(pending.uuid, "survival", GameMode.SURVIVAL))
    }

    @Test
    fun `a load of the newest slot answers a save not written yet when storage is lost while it runs`() = runBlocking {
        val service = service()
        val pending = pendingSave(service)

        // "Whichever slot of the group was saved last" asks storage too, and storage is lost meanwhile.
        loseStorageAtTheNextWait(service)
        assertSame(pending, service.loadPlayerData(pending.uuid, "survival", null))
        assertFalse(service.isAvailable, "storage was lost during the load")
    }

    @Test
    fun `a load answers a save not written yet before it asks storage`() = runBlocking {
        val service = service()
        storageUp = false
        val player = UUID.randomUUID()
        val pending = data(player)
        service.savePlayerData(pending)
        service.cache.cleanUp()

        assertSame(pending, service.loadPlayerData(player, "survival", GameMode.SURVIVAL))
        io.mockk.coVerify(exactly = 0) { storage.loadPlayerDataResult(any(), any(), any()) }
    }

    @Test
    fun `loading every record of a player includes saves not written yet with caching off`() = runBlocking {
        every { configManager.mainConfig } returns MainConfig(
            cache = CacheConfig(enabled = false),
            features = FeaturesConfig(asyncSaving = true)
        )
        val service = service()
        // Storage answers, but refuses this write (so it is not lost, and stays connected).
        coEvery { storage.isHealthy() } returns true
        storageUp = false
        val player = UUID.randomUUID()
        val pending = data(player)
        val older = data(player).apply { level = 1 }
        coEvery { storage.loadAllPlayerDataResult(player) } returns
            AllPlayerDataResult(mapOf("survival_SURVIVAL" to older))

        assertFalse(service.savePlayerData(pending))
        assertEquals(1, service.cache.getDirtyCount())

        val all = service.loadAllPlayerData(player)
        assertSame(pending, all.values.single())
    }

    @Test
    fun `an immediate save storage refuses is kept, journalled and written later`() = runBlocking {
        val service = service()
        storageUp = false
        val player = UUID.randomUUID()
        val save = data(player)

        assertFalse(service.savePlayerDataImmediate(save))

        assertSame(save, service.cache.getDirtyEntries().single())
        assertEquals(listOf(player), journalled().map { it.uuid })
        assertSame(save, service.loadPlayerData(player, "survival", GameMode.SURVIVAL))

        storageUp = true
        assertEquals(1, service.flushDirtyEntries())
        assertSame(save, written[player to "survival"])
        assertFalse(journalFile.exists())
    }

    @Test
    fun `a batch save storage refuses is kept, journalled and written later`() = runBlocking {
        val service = service()
        storageUp = false
        val players = (1..3).map { UUID.randomUUID() }

        assertEquals(0, service.savePlayerDataBatch(players.map { data(it) }))

        assertEquals(players.toSet(), service.cache.getDirtyEntries().map { it.uuid }.toSet())
        assertEquals(players.toSet(), journalled().map { it.uuid }.toSet())

        storageUp = true
        assertEquals(3, service.flushDirtyEntries())
        assertEquals(players.toSet(), written.keys.map { it.first }.toSet())
        assertFalse(journalFile.exists())
    }

    @Test
    fun `a batch save storage takes is written at once and not left pending`() = runBlocking {
        val service = service()
        val players = (1..3).map { UUID.randomUUID() }

        assertEquals(3, service.savePlayerDataBatch(players.map { data(it) }))

        assertEquals(players.toSet(), written.keys.map { it.first }.toSet())
        assertEquals(0, service.cache.getDirtyCount())
        assertFalse(journalFile.exists())
    }

    @Test
    fun `a save made during an outage is added to the journal, not rewritten into a new file`() = runBlocking {
        val service = service()
        storageUp = false
        val early = UUID.randomUUID()
        service.savePlayerData(data(early))
        service.flushDirtyEntries() // refused: the journal starts
        val identity = Files.readAttributes(journalFile.toPath(), BasicFileAttributes::class.java).fileKey()

        val late = (1..3).map { UUID.randomUUID() }
        late.forEach { service.savePlayerData(data(it)) }

        assertEquals((late + early).toSet(), journalled().map { it.uuid }.toSet())
        assumeTrue(identity != null, "the file system reports no file identity")
        assertEquals(
            identity,
            Files.readAttributes(journalFile.toPath(), BasicFileAttributes::class.java).fileKey(),
            "the saves were appended to the same file"
        )
    }

    @Test
    fun `no journal is written while storage takes every save`() = runBlocking {
        val service = service()
        service.savePlayerData(data(UUID.randomUUID()))
        service.flushDirtyEntries()

        assertFalse(journalFile.exists())
    }

    @Test
    fun `saves a failed final flush could not write are written at the next start`() = runBlocking {
        val first = service()
        storageUp = false
        val players = (1..3).map { UUID.randomUUID() }
        players.forEach { first.savePlayerData(data(it)) }

        first.shutdown()
        assertTrue(journalFile.exists())

        storageUp = true
        val second = service()

        assertEquals(players.toSet(), written.keys.map { it.first }.toSet())
        written.values.forEach {
            assertEquals(30, it.level)
            assertEquals(7.5, it.health)
        }
        assertFalse(journalFile.exists())
        assertEquals(0, second.cache.getDirtyCount())
    }

    @Test
    fun `a crash during a storage outage loses no save, including ones made after the first failed write`() = runBlocking {
        val first = service()
        storageUp = false
        val early = UUID.randomUUID()
        first.savePlayerData(data(early))
        first.flushDirtyEntries() // refused: the journal starts
        val late = UUID.randomUUID()
        first.savePlayerData(data(late)) // made while storage is still down
        // The server dies here: no shutdown, no flush.

        val second = service() // storage is still down after the restart
        assertEquals(setOf(early, late), second.cache.getDirtyEntries().map { it.uuid }.toSet())
        assertNotNull(second.loadPlayerData(late, "survival", GameMode.SURVIVAL))
        assertTrue(second.hasJournalledSaves())

        storageUp = true
        second.flushDirtyEntries()
        assertEquals(setOf(early, late), written.keys.map { it.first }.toSet())
        assertFalse(journalFile.exists())
    }

    @Test
    fun `a journal that is not a journal is set aside and reported, and the plugin starts`() = runBlocking {
        journalFile.writeText("this is not a journal")

        val service = service()

        assertEquals(0, service.cache.getDirtyCount())
        assertFalse(journalFile.exists())
        assertEquals("this is not a journal", asideFiles().single().readText())
    }

    @Test
    fun `a truncated journal replays the saves it holds completely and is set aside`() = runBlocking {
        val kept = data(UUID.randomUUID())
        val lost = data(UUID.randomUUID())
        PendingJournal(journalFile).save(listOf(kept, lost))
        val bytes = journalFile.readBytes()
        journalFile.writeBytes(bytes.copyOf(bytes.size - 10))
        storageUp = false

        val service = service()

        assertEquals(listOf(kept.uuid), service.cache.getDirtyEntries().map { it.uuid })
        assertEquals(1, asideFiles().size)
        // The replayed save is journalled again in a fresh file, since storage is down.
        service.flushDirtyEntries()
        assertEquals(listOf(kept.uuid), journalled().map { it.uuid })
    }

    @Test
    fun `the journal keeps the combined slot of a record`() {
        val combined = data(UUID.randomUUID()).apply { this.combined = true }
        PendingJournal(journalFile).save(listOf(combined))

        val read = journalled().single()

        assertTrue(read.combined)
        assertEquals(null, read.storageGameMode)
    }

    @Test
    fun `clearing or invalidating the cache keeps saves not written yet`() = runBlocking {
        val service = service()
        storageUp = false
        val player = UUID.randomUUID()
        val pending = data(player)
        service.savePlayerData(pending)

        service.clearCache()
        service.invalidateCache(player)
        service.invalidateCache(player, "survival", GameMode.SURVIVAL)
        service.invalidateCacheForGroup(player, "survival")

        assertSame(pending, service.loadPlayerData(player, "survival", GameMode.SURVIVAL))
        storageUp = true
        assertEquals(1, service.flushDirtyEntries())
        assertSame(pending, written[player to "survival"])
    }

    @Test
    fun `deleting a player's data drops their saves not written yet`() = runBlocking {
        val service = service()
        storageUp = false
        val player = UUID.randomUUID()
        service.savePlayerData(data(player))

        service.deletePlayerData(player, "survival", GameMode.SURVIVAL)

        assertEquals(0, service.cache.getDirtyCount())
    }

    @Test
    fun `a load that raced a save never replaces the save`() = runBlocking {
        val service = service()
        storageUp = false
        val player = UUID.randomUUID()
        val pending = data(player)
        service.savePlayerData(pending)

        // An older copy read from storage is put in the cache as written.
        val older = data(player).apply { version = pending.version - 1 }
        service.cache.put(older)

        assertSame(pending, service.loadPlayerData(player, "survival", GameMode.SURVIVAL))
        assertEquals(1, service.cache.getDirtyCount())
    }
}
