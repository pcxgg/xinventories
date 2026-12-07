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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.config.CacheConfig
import sh.pcx.xinventories.internal.config.ConfigManager
import sh.pcx.xinventories.internal.config.FeaturesConfig
import sh.pcx.xinventories.internal.config.MainConfig
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.service.StorageService
import sh.pcx.xinventories.internal.storage.LoadResult
import sh.pcx.xinventories.internal.storage.Storage
import sh.pcx.xinventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Saves not written to storage yet must not be lost: not when the cache evicts, not when the
 * cache is cleared, not while storage is down.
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
        coEvery { storage.loadPlayerDataResult(any(), any(), any()) } returns LoadResult.Missing
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    private fun service(): StorageService = StorageService(plugin, scope).also {
        runBlocking { it.initialize(storage) }
    }

    private fun data(uuid: UUID, group: String = "survival") =
        PlayerData(uuid, "Player", group, GameMode.SURVIVAL)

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

        storageUp = true
        assertEquals(players.size, service.flushDirtyEntries())
        assertEquals(players.toSet(), written.keys.map { it.first }.toSet())
        assertEquals(0, service.cache.getDirtyCount())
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
