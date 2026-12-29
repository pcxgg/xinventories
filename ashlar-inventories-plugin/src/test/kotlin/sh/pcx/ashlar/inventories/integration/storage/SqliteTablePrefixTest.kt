package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import java.util.logging.Logger

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("SQLite table prefix")
class SqliteTablePrefixTest {

    @TempDir
    lateinit var tempDir: Path

    private val uuid = UUID.fromString("0b0b0b0b-1111-2222-3333-444444444444")

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("SqliteTablePrefixTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    private fun plugin(folder: File): MockedPlugin = mockk(relaxed = true) {
        every { this@mockk.plugin } returns this@mockk
        every { this@mockk.dataFolder } returns folder
    }

    private fun data(item: Material) = PlayerData(uuid, "Tester", "survival", GameMode.SURVIVAL).apply {
        mainInventory[0] = ItemStack(item)
    }

    @Test
    @DisplayName("two prefixes in one database file keep separate data")
    fun separateTables() = runBlocking {
        val folder = tempDir.toFile()
        val lobby = SqliteStorage(plugin(folder), "shared.db", "lobby_").apply { initialize() }
        val survival = SqliteStorage(plugin(folder), "shared.db", "survival_").apply { initialize() }

        lobby.savePlayerData(data(Material.DIAMOND))
        survival.savePlayerData(data(Material.EMERALD))

        assertEquals(Material.DIAMOND, lobby.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
        assertEquals(Material.EMERALD, survival.loadPlayerData(uuid, "survival", GameMode.SURVIVAL)?.mainInventory?.get(0)?.type)
        lobby.deletePlayerData(uuid, "survival", GameMode.SURVIVAL)
        assertNull(lobby.loadPlayerData(uuid, "survival", GameMode.SURVIVAL))
        assertEquals(1, survival.getEntryCount())
        lobby.shutdown()
        survival.shutdown()

        val tables = DriverManager.getConnection("jdbc:sqlite:${File(folder, "shared.db").absolutePath}").use { conn ->
            conn.createStatement().executeQuery("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { rs ->
                buildList { while (rs.next()) add(rs.getString(1)) }
            }
        }.filter { !it.startsWith("sqlite_") }
        assertEquals(
            listOf(
                "lobby_deaths", "lobby_player_data", "lobby_schema_version", "lobby_temp_groups", "lobby_versions",
                "survival_deaths", "survival_player_data", "survival_schema_version", "survival_temp_groups",
                "survival_versions"
            ),
            tables
        )
        // What test cleanup drops (ServerStorageTest) must be every table a start creates.
        assertEquals(tables, (lobby.schema.tables + survival.schema.tables).sorted())
    }
}
