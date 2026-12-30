package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.storage.SchemaSteps
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.mortar.storage.SchemaTooNewException
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.logging.Logger

/** The schema steps on SQLite files as each release left them, opened through the storage. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("SQL schema steps")
class SchemaStepsTest {

    private val sql = SqlSchema(SqlDialect.SQLITE)

    @BeforeAll
    fun setUp() {
        Logging.init(Logger.getLogger("SchemaStepsTest"), debug = false)
        Class.forName("org.sqlite.JDBC")
    }

    private fun <T> file(dir: Path, block: (Connection) -> T): T =
        DriverManager.getConnection("jdbc:sqlite:${dir.resolve("test.db").toAbsolutePath()}").use(block)

    private fun Connection.run(vararg statements: String) = createStatement().use { stmt -> statements.forEach { stmt.execute(it) } }

    private fun Connection.columns(table: String): Set<String> = createStatement().use { stmt ->
        stmt.executeQuery("SELECT * FROM $table WHERE 1 = 0").use { rs ->
            (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
        }
    }

    private fun Connection.recorded(): List<Int> = createStatement().use { stmt ->
        stmt.executeQuery("SELECT version FROM ${sql.schemaVersion} ORDER BY version").use { rs ->
            buildList { while (rs.next()) add(rs.getInt(1)) }
        }
    }

    private fun open(dir: Path) {
        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dir.toFile()
        val storage = SqliteStorage(plugin, "test.db")
        runBlocking {
            storage.initialize()
            storage.shutdown()
        }
    }

    private val versionTableOf13 = "CREATE TABLE ${sql.schemaVersion} (version INTEGER NOT NULL PRIMARY KEY, " +
        "description VARCHAR(255) NOT NULL, applied_at BIGINT NOT NULL)"

    private val playerTableOf10 = "CREATE TABLE ${sql.playerData} (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, " +
        "player_name TEXT NOT NULL, group_name TEXT NOT NULL, gamemode TEXT NOT NULL, timestamp INTEGER NOT NULL, " +
        "UNIQUE(uuid, group_name, gamemode))"

    private val playerOf10 = "INSERT INTO ${sql.playerData} (uuid, player_name, group_name, gamemode, timestamp) " +
        "VALUES ('u', 'Old', 'survival', 'SURVIVAL', 1)"

    private fun Connection.assertUpToDate(rowKept: Boolean) {
        assertEquals(listOf(1, 2, 3), recorded())
        assertTrue(columns(sql.playerData).containsAll(sql.playerDataColumns.map { it.name }))
        assertTrue(columns(sql.versions).isNotEmpty())
        if (!rowKept) return
        createStatement().use { stmt ->
            stmt.executeQuery("SELECT player_name, item_format FROM ${sql.playerData}").use { rs ->
                assertTrue(rs.next())
                assertEquals("Old" to "bukkit", rs.getString(1) to rs.getString(2))
            }
        }
    }

    @Test
    fun `a new database gets every step`(@TempDir dir: Path) {
        open(dir)
        file(dir) { it.assertUpToDate(rowKept = false) }
        open(dir)
        file(dir) { it.assertUpToDate(rowKept = false) }
    }

    @Test
    fun `a database from before schema_version is brought up to date`(@TempDir dir: Path) {
        file(dir) { it.run(playerTableOf10, playerOf10) }
        open(dir)
        file(dir) { it.assertUpToDate(rowKept = true) }
    }

    @Test
    fun `1_3's own version table is left as it is`(@TempDir dir: Path) {
        file(dir) { conn ->
            conn.run(versionTableOf13)
            conn.run(*sql.createStatements().toTypedArray())
            (1..3).forEach { conn.run("INSERT INTO ${sql.schemaVersion} VALUES ($it, 'step $it', $it)") }
        }
        val before = file(dir) { conn -> conn.definition(sql.schemaVersion) }
        open(dir)
        file(dir) { conn ->
            assertEquals(before, conn.definition(sql.schemaVersion))
            conn.assertUpToDate(rowKept = false)
        }
    }

    private fun Connection.descriptions(): List<String> = createStatement().use { stmt ->
        stmt.executeQuery("SELECT description FROM ${sql.schemaVersion} ORDER BY version").use { rs ->
            buildList { while (rs.next()) add(rs.getString(1)) }
        }
    }

    private fun Connection.definition(table: String): String = prepareStatement("SELECT sql FROM sqlite_master WHERE name = ?").use { stmt ->
        stmt.setString(1, table)
        stmt.executeQuery().use { rs -> rs.next(); rs.getString(1) }
    }

    @Test
    fun `a 1_3 upgrade that was cut short is finished`(@TempDir dir: Path) {
        for (done in 0..2) {
            val folder = dir.resolve("at$done").also { it.toFile().mkdirs() }
            file(folder) { conn ->
                conn.run(playerTableOf10, playerOf10, versionTableOf13)
                (1..done).forEach { conn.run("INSERT INTO ${sql.schemaVersion} VALUES ($it, 'step $it', $it)") }
                if (done >= 1) conn.run(*sql.createStatements().drop(1).toTypedArray())
            }
            open(folder)
            file(folder) { conn ->
                // As 1.3 would have gone on: its table keeps its column, filled for every step.
                assertEquals((1..3).map { it <= done }, conn.descriptions().map { it.startsWith("step ") })
                assertTrue(conn.descriptions().all { it.isNotEmpty() })
                if (done < 2) conn.assertUpToDate(rowKept = true) else assertEquals(listOf(1, 2, 3), conn.recorded())
            }
        }
    }

    @Test
    fun `a newer schema is refused and nothing is changed`(@TempDir dir: Path) {
        file(dir) { it.run(versionTableOf13, "INSERT INTO ${sql.schemaVersion} VALUES (99, 'from the future', 0)") }
        val error = assertThrows<Exception> { open(dir) }
        val tooNew = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<SchemaTooNewException>().first()
        assertEquals(99, tooNew.found())
        assertEquals(SchemaSteps.of(sql).latest(), tooNew.supported())
        assertTrue("Nothing was changed" in error.message.orEmpty(), error.message)
        file(dir) { conn ->
            assertFalse(conn.metaData.getTables(null, null, sql.playerData, null).use { it.next() })
        }
    }
}
