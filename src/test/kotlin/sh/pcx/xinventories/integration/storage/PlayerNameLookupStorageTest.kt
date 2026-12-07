package sh.pcx.xinventories.integration.storage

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
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.storage.SqliteStorage
import sh.pcx.xinventories.internal.storage.Storage
import sh.pcx.xinventories.internal.storage.YamlStorage
import sh.pcx.xinventories.internal.util.Logging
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
        val plugin = mockk<XInventories>(relaxed = true)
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
}
