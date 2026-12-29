package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.YamlStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.StorageService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

/** Storage.findPlayerUuid against real YAML and SQLite storage. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Player lookup by stored name")
class PlayerNameLookupStorageTest {

    @BeforeAll
    fun setUpServer() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("PlayerNameLookupStorageTest"), debug = false)
    }

    @AfterAll
    fun tearDownServer() {
        MockBukkit.unmock()
    }

    private fun storage(kind: String, dir: Path): Storage {
        val folder = dir.resolve("plugin").toFile().apply { mkdirs() }
        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns folder
        return if (kind == "yaml") YamlStorage(plugin) else SqliteStorage(plugin, "xinventories.db")
    }

    private fun record(uuid: UUID, name: String, millis: Long) =
        PlayerData(uuid, name, "survival", GameMode.SURVIVAL).apply { timestamp = Instant.ofEpochMilli(millis) }

    @ParameterizedTest
    @ValueSource(strings = ["yaml", "sqlite"])
    fun `finds a stored name in any case, and nothing for an unknown one`(kind: String, @TempDir dir: Path) = runBlocking {
        val storage = storage(kind, dir)
        storage.initialize()
        try {
            val alice = UUID.randomUUID()
            val bob = UUID.randomUUID()
            storage.savePlayerData(record(alice, "Alice", 1_000))
            storage.savePlayerData(record(bob, ".Bedrock_Bob", 2_000))

            assertEquals(alice, storage.findPlayerUuid("alice"))
            assertEquals(bob, storage.findPlayerUuid(".bedrock_bob"))
            assertNull(storage.findPlayerUuid("Carol"))
        } finally {
            storage.shutdown()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["sqlite"])
    fun `a name used by two players gives the newest record`(kind: String, @TempDir dir: Path) = runBlocking {
        val storage = storage(kind, dir)
        storage.initialize()
        try {
            val old = UUID.randomUUID()
            val current = UUID.randomUUID()
            storage.savePlayerData(record(old, "Name", 1_000))
            storage.savePlayerData(record(current, "Name", 5_000))

            assertEquals(current, storage.findPlayerUuid("Name"))
        } finally {
            storage.shutdown()
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["yaml", "sqlite"])
    fun `every stored name is listed with its player and newest save`(kind: String, @TempDir dir: Path) = runBlocking {
        val storage = storage(kind, dir)
        storage.initialize()
        try {
            val alice = UUID.randomUUID()
            val bob = UUID.randomUUID()
            storage.savePlayerData(record(alice, "Alice", 1_000))
            storage.savePlayerData(record(bob, "Bob", 2_000))

            val names = storage.loadPlayerNames()

            assertEquals(mapOf("Alice" to alice, "Bob" to bob), names.associate { it.name to it.uuid })
        } finally {
            storage.shutdown()
        }
    }

    @Test
    fun `SQL lists each name a player had, with the newest save that carried it`(@TempDir dir: Path) = runBlocking {
        val storage = storage("sqlite", dir)
        storage.initialize()
        try {
            val uuid = UUID.randomUUID()
            storage.savePlayerData(record(uuid, "OldName", 1_000))
            storage.savePlayerData(record(uuid, "NewName", 9_000).apply { group = "creative" })
            storage.savePlayerData(record(uuid, "NewName", 7_000).apply { group = "nether" })

            val names = storage.loadPlayerNames().sortedBy { it.savedAt }

            assertEquals(listOf("OldName" to 1_000L, "NewName" to 9_000L), names.map { it.name to it.savedAt })
        } finally {
            storage.shutdown()
        }
    }

    @Test
    fun `starting storage fills the name index from the stored names`(@TempDir dir: Path) = runBlocking {
        PlayerNameIndex.clear()
        val storage = storage("sqlite", dir)
        storage.initialize()
        val uuid = UUID.randomUUID()
        storage.savePlayerData(record(uuid, "StoredSteve", 1_000))
        storage.shutdown()

        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.configManager.mainConfig } returns MainConfig()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val service = StorageService(plugin, scope)
        try {
            service.initialize(storage("sqlite", dir), null)
            withTimeout(10_000) {
                while (PlayerNameIndex.find("storedsteve") == null) delay(20)
            }
            assertEquals(uuid, PlayerNameIndex.find("StoredSteve"))
        } finally {
            service.shutdown()
            scope.cancel()
            PlayerNameIndex.clear()
        }
    }
}
