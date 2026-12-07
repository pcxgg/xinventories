package sh.pcx.xinventories.integration.service

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.xinventories.internal.service.PendingJournal
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.config.CacheConfig
import sh.pcx.xinventories.internal.config.ConfigManager
import sh.pcx.xinventories.internal.config.FeaturesConfig
import sh.pcx.xinventories.internal.config.MainConfig
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.service.StorageService
import sh.pcx.xinventories.internal.storage.ConditionalSaveResult
import sh.pcx.xinventories.internal.storage.LoadResult
import sh.pcx.xinventories.internal.storage.Storage
import sh.pcx.xinventories.internal.util.Logging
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
    private lateinit var plugin: XInventories
    private lateinit var storage: Storage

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
        val configManager = mockk<ConfigManager>(relaxed = true)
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
