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
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.ServiceManager
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

/**
 * Balances survive a restart. `/ashinv balance set` for a player who is offline (or online) used to
 * change the balance in memory only: nothing ever wrote the changed balances (the write and the
 * shutdown that would have called it were never called), so they were gone after a restart.
 *
 * Real StorageService (YAML and SQLite) and EconomyService over a temporary folder; a "restart" is
 * the plugin's shutdown (ServiceManager.shutdown) and new services over the same folder.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Economy balances persist across a restart")
class EconomyPersistenceTest {

    @TempDir
    lateinit var tempDir: Path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val offline = UUID.fromString("2b2b2b2b-1111-2222-3333-444444444444")
    private val group = "survival"

    /** Writes [EconomyService] scheduled (instead of after a delay), run when the test says. */
    private val scheduled = mutableListOf<suspend () -> Unit>()

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("EconomyPersistenceTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        scope.cancel()
        MockBukkit.unmock()
    }

    @AfterEach
    fun clear() = scheduled.clear()

    private inner class Server(val plugin: MockedPlugin, val storage: StorageService, val economy: EconomyService) {
        /**
         * Stops as the plugin's disable does: the ServiceManager's shutdown, holding only the
         * services this test runs (the others are not started, which it logs and goes past).
         */
        suspend fun stop() {
            val manager = ServiceManager(plugin, scope)
            fun set(name: String, value: Any?) {
                ServiceManager::class.java.getDeclaredField(name).apply { isAccessible = true }.set(manager, value)
            }
            set("storageService", storage)
            set("economyService", economy)
            set("initialized", true)
            manager.shutdown()
        }
    }

    private suspend fun start(type: StorageType, folder: File): Server {
        val config = MainConfig(
            storage = StorageConfig(type = type, sqlite = SqliteConfig(file = "data/inventories.db")),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false)
        )
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
            every { configManager.mainConfig } returns config
            every { serviceManager.syncService } returns null
        }
        val storage = StorageService(plugin, scope).also { it.initialize() }
        val survival = mockk<Group> { every { name } returns group }
        val groups = mockk<GroupService> {
            every { getAllGroups() } returns listOf(survival)
            // Not a configured group: a balance of its own, whatever the group settings say.
            every { getGroup(any()) } returns null
        }
        val economy = EconomyService(
            plugin, storage, groups, { null },
            inBackground = { block -> runBlocking { block() } },
            saveSoon = { block -> scheduled += block }
        )
        economy.initialize()
        return Server(plugin, storage, economy)
    }

    private fun folder(name: String) = File(tempDir.toFile(), name).apply { mkdirs() }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a balance set for an offline player is there after a restart")
    fun offlineBalanceSurvivesRestart(type: StorageType) = runBlocking {
        val folder = folder("restart-$type")
        val first = start(type, folder)
        first.economy.setBalance(offline, group, 1250.5)
        first.stop()

        val second = start(type, folder)
        assertEquals(1250.5, second.economy.getBalanceAsync(offline, group))
        second.stop()
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a change is written soon after it is made, not only at shutdown")
    fun changeIsWrittenSoon(type: StorageType) = runBlocking {
        val folder = folder("soon-$type")
        val first = start(type, folder)
        first.economy.setBalance(offline, group, 420.0)
        first.economy.setBalance(offline, group, 980.0)
        assertEquals(1, scheduled.size, "one write for the changes made meanwhile")
        scheduled.removeAt(0).invoke()
        // Storage stops without the economy's shutdown, as after a crash once the write ran.
        first.storage.shutdown()

        val second = start(type, folder)
        assertEquals(980.0, second.economy.getBalanceAsync(offline, group))
        second.stop()
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a balance set for a player with stored inventories keeps their inventory record")
    fun keepsTheRecord(type: StorageType) = runBlocking {
        val folder = folder("record-$type")
        val first = start(type, folder)
        first.storage.savePlayerData(PlayerData(offline, "Alex", group, GameMode.SURVIVAL).apply { level = 30 })
        first.economy.setBalance(offline, group, 3400.0)
        first.stop()

        val second = start(type, folder)
        assertEquals(3400.0, second.economy.getBalanceAsync(offline, group))
        assertEquals(30, second.storage.loadPlayerData(offline, group, null)?.level)
        second.stop()
    }
}
