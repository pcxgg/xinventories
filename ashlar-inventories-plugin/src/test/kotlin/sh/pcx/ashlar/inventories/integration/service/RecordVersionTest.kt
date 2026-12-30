package sh.pcx.ashlar.inventories.integration.service

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.bukkit.GameMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.cache.PlayerDataCache
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.NetworkSyncConfig
import sh.pcx.ashlar.inventories.internal.config.TransferLockSyncConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.ConditionalSaveResult
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.StaleRecordException
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * Record versions (a real per-slot sequence) and the stale-read check a network handoff uses.
 * Storage is an in-memory map; the cache is the real one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("Record versions and stale reads")
class RecordVersionTest {

    private val uuid = UUID.fromString("00000000-0000-0000-0000-0000000000f3")
    private val stored = ConcurrentHashMap<String, PlayerData>()
    private lateinit var storage: Storage
    private lateinit var plugin: MockedPlugin
    private var now = 1_000L

    private fun key(group: String, mode: GameMode?) = "${group}_${mode?.name ?: "DEFAULT"}"

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("RecordVersionTest"))
        stored.clear()
        storage = mockk(relaxed = true)
        coEvery { storage.loadPlayerDataResult(any(), any(), any()) } answers {
            stored[key(secondArg(), thirdArg())]?.let { LoadResult.Found(copyOf(it)) } ?: LoadResult.Missing
        }
        coEvery { storage.savePlayerData(any()) } answers {
            val data = firstArg<PlayerData>()
            stored[key(data.group, data.storageGameMode)] = copyOf(data)
            true
        }
        coEvery { storage.savePlayerDataIfNewer(any()) } answers {
            val data = firstArg<PlayerData>()
            val there = stored[key(data.group, data.storageGameMode)]
            if (there != null && there.version >= data.version) {
                ConditionalSaveResult.NotNewer(there.version)
            } else {
                stored[key(data.group, data.storageGameMode)] = copyOf(data)
                ConditionalSaveResult.Written
            }
        }
        plugin = mockk(relaxed = true)
        every { plugin.serviceManager.groupService.getGroup(any()) } returns null
        every { plugin.configManager.mainConfig } returns MainConfig(
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false),
            sync = NetworkSyncConfig(transferLock = TransferLockSyncConfig(timeoutSeconds = 1))
        )
    }

    private fun copyOf(data: PlayerData) = PlayerData(data.uuid, data.playerName, data.group, data.gameMode).also {
        it.version = data.version
        it.level = data.level
        it.combined = data.combined
    }

    private fun data(level: Int = 0, version: Long = 0) =
        PlayerData(uuid, "Tester", "survival", GameMode.SURVIVAL).also { it.level = level; it.version = version }

    private fun TestScope.service(): StorageService {
        val service = StorageService(plugin, this)
        StorageService::class.java.getDeclaredField("storage").apply { isAccessible = true }.set(service, storage)
        StorageService::class.java.getDeclaredField("cache").apply { isAccessible = true }
            .set(service, PlayerDataCache(plugin.configManager.mainConfig.cache))
        StorageService::class.java.getDeclaredField("initialized").apply { isAccessible = true }.set(service, true)
        service.clock = { now }
        return service
    }

    @Test
    @DisplayName("saves of a slot count up from the version that was loaded")
    fun savesCountUp() = runTest {
        stored[key("survival", GameMode.SURVIVAL)] = data(version = 5_000)
        val service = service()

        val loaded = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL).dataOrNull!!
        assertEquals(5_000, loaded.version)

        // A fresh capture starts at version 0; it still goes above what was loaded.
        val first = data(level = 1)
        service.savePlayerData(first)
        assertEquals(5_001, first.version)
        val second = data(level = 2)
        service.savePlayerData(second)
        assertEquals(5_002, second.version)
        assertEquals(mapOf("survival_SURVIVAL" to 5_002L), service.savedVersions(uuid))
    }

    @Test
    @DisplayName("a slot never seen here is saved with the clock as its version")
    fun unseenSlotUsesClock() = runTest {
        stored[key("survival", GameMode.SURVIVAL)] = data(version = 1)
        now = 1_700_000_000_000L
        val service = service()

        val first = data()
        service.savePlayerData(first)
        assertEquals(now, first.version)
    }

    @Test
    @DisplayName("forgetPlayer drops the saved and known versions")
    fun forgetPlayer() = runTest {
        val service = service()
        service.savePlayerData(data())
        service.forgetPlayer(uuid)
        assertTrue(service.savedVersions(uuid).isEmpty())
    }

    @Test
    @DisplayName("an older record than the handoff expects is read again until the new one shows up")
    fun staleReadIsRetried() = runTest {
        stored[key("survival", GameMode.SURVIVAL)] = data(level = 1, version = 5)
        val service = service()
        service.expectVersions(uuid, mapOf("survival_SURVIVAL" to 10L))
        var reads = 0
        coEvery { storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) } answers {
            reads++
            if (reads >= 3) stored[key("survival", GameMode.SURVIVAL)] = data(level = 2, version = 10)
            LoadResult.Found(copyOf(stored.getValue(key("survival", GameMode.SURVIVAL))))
        }

        val result = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertEquals(10, result.dataOrNull?.version)
        assertEquals(2, result.dataOrNull?.level)
        assertEquals(3, reads)
    }

    @Test
    @DisplayName("an older copy in this server's cache is dropped and storage read")
    fun staleCacheIsDropped() = runTest {
        val service = service()
        service.cache.put(data(level = 1, version = 5))
        stored[key("survival", GameMode.SURVIVAL)] = data(level = 2, version = 10)
        service.expectVersions(uuid, mapOf("survival_SURVIVAL" to 10L))

        val result = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertEquals(2, result.dataOrNull?.level)
    }

    @Test
    @DisplayName("a record that stays older fails the load instead of returning old data")
    fun staleForeverFails() = runTest {
        stored[key("survival", GameMode.SURVIVAL)] = data(version = 5)
        val service = service()
        service.expectVersions(uuid, mapOf("survival_SURVIVAL" to 10L))

        val result = service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)

        assertTrue(result is LoadResult.Failed && result.error is StaleRecordException, "$result")
        // 1 s timeout / 250 ms between reads
        coVerify(exactly = 4) { storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) }
    }

    @Test
    @DisplayName("a missing record the handoff wrote counts as stale; deleting the group clears that")
    fun missingIsStaleUntilDeleted() = runTest {
        val service = service()
        service.expectVersions(uuid, mapOf("survival_SURVIVAL" to 10L))
        assertTrue(service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) is LoadResult.Failed)

        service.deletePlayerData(uuid, "survival", GameMode.SURVIVAL)
        assertEquals(LoadResult.Missing, service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL))
    }

    @Test
    @DisplayName("expectations for other slots do not slow a load down")
    fun otherSlotsUnaffected() = runTest {
        stored[key("survival", GameMode.SURVIVAL)] = data(version = 5)
        val service = service()
        service.expectVersions(uuid, mapOf("creative_SURVIVAL" to 10L, "survival_CREATIVE" to 10L))

        assertEquals(5, service.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL).dataOrNull?.version)
        coVerify(exactly = 1) { storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) }
    }

    @Test
    @DisplayName("a save for a player another server serves never replaces a newer record")
    fun savesForSomebodyElsesPlayer() = runTest {
        val service = service()
        service.holdsPlayer = { false }
        stored[key("survival", GameMode.SURVIVAL)] = data(level = 9, version = 5_000)

        assertTrue(service.savePlayerDataImmediate(data(level = 1)), "settled: storage has a newer one")
        assertEquals(9, stored.getValue(key("survival", GameMode.SURVIVAL)).level)

        // Nobody has written since: it is not lost.
        stored[key("survival", GameMode.SURVIVAL)] = data(level = 9, version = 30)
        service.savePlayerDataImmediate(data(level = 1))
        assertEquals(1, stored.getValue(key("survival", GameMode.SURVIVAL)).level)
    }
}
