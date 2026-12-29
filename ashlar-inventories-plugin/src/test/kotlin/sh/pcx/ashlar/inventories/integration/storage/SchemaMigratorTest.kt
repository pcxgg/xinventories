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
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.storage.SchemaMigration
import sh.pcx.ashlar.inventories.internal.storage.SchemaMigrator
import sh.pcx.ashlar.inventories.internal.storage.SchemaTooNewException
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.logging.Logger

/** The numbered schema migrations, against real SQLite databases. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("SQL schema version and migrations")
class SchemaMigratorTest {

    private val sql = SqlSchema(SqlDialect.SQLITE)

    @BeforeAll
    fun setUp() {
        Logging.init(Logger.getLogger("SchemaMigratorTest"), debug = false)
        Class.forName("org.sqlite.JDBC")
    }

    private fun connect(dir: Path): Connection =
        DriverManager.getConnection("jdbc:sqlite:${dir.resolve("test.db").toAbsolutePath()}")

    private fun Connection.columns(table: String): Set<String> = createStatement().use { stmt ->
        stmt.executeQuery("SELECT * FROM $table WHERE 1 = 0").use { rs ->
            (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
        }
    }

    private fun Connection.tableExists(table: String): Boolean =
        metaData.getTables(null, null, table, null).use { it.next() }

    private fun Connection.recordedVersions(): List<Int> = createStatement().use { stmt ->
        stmt.executeQuery("SELECT version FROM ${sql.schemaVersion} ORDER BY version").use { rs ->
            buildList { while (rs.next()) add(rs.getInt(1)) }
        }
    }

    @Test
    fun `a new database gets every step and records each`(@TempDir dir: Path) {
        connect(dir).use { conn ->
            val migrator = SchemaMigrator(sql)
            assertEquals(migrator.latest, migrator.migrate(conn))

            assertEquals((1..migrator.latest).toList(), conn.recordedVersions())
            assertTrue(conn.columns(sql.playerData).containsAll(sql.playerDataColumns.map { it.name }))
            assertTrue(conn.tableExists(sql.versions))
        }
    }

    @Test
    fun `a database from before schema_version is brought up to date`(@TempDir dir: Path) {
        connect(dir).use { conn ->
            // The 1.0 layout: no format columns, no extra state.
            conn.createStatement().use {
                it.execute(
                    "CREATE TABLE ${sql.playerData} (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, " +
                        "player_name TEXT NOT NULL, group_name TEXT NOT NULL, gamemode TEXT NOT NULL, " +
                        "timestamp INTEGER NOT NULL, UNIQUE(uuid, group_name, gamemode))"
                )
                it.execute(
                    "INSERT INTO ${sql.playerData} (uuid, player_name, group_name, gamemode, timestamp) " +
                        "VALUES ('u', 'Old', 'survival', 'SURVIVAL', 1)"
                )
            }

            val migrator = SchemaMigrator(sql)
            assertEquals(0, migrator.currentVersion(conn))
            migrator.migrate(conn)

            assertTrue(conn.columns(sql.playerData).containsAll(listOf("item_format", "format_version", "extra")))
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT player_name, item_format FROM ${sql.playerData}").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("Old", rs.getString(1))
                    assertEquals("bukkit", rs.getString(2))
                }
            }
            assertEquals(migrator.latest, migrator.currentVersion(conn))
        }
    }

    @Test
    fun `steps already run are not run again, and the steps are re-runnable`(@TempDir dir: Path) {
        var runs = 0
        val counting = SchemaMigrator.MIGRATIONS + SchemaMigration(SchemaMigrator.MIGRATIONS.size + 1, "count") { _, _ -> runs++ }
        connect(dir).use { conn ->
            SchemaMigrator(sql, counting).migrate(conn)
            SchemaMigrator(sql, counting).migrate(conn)
            assertEquals(1, runs)

            // A crash after the steps but before they were recorded: everything runs again.
            conn.createStatement().use { it.execute("DELETE FROM ${sql.schemaVersion}") }
            SchemaMigrator(sql, counting).migrate(conn)
            assertEquals(2, runs)
            assertEquals((1..counting.size).toList(), conn.recordedVersions())
        }
    }

    @Test
    fun `a step that fails because another server applied and recorded it first counts as applied`(@TempDir dir: Path) {
        // Two servers on one empty database: the other server ran step 2 and recorded it while this
        // one was running it, so this one's copy fails (the column or index exists by now).
        val steps = listOf(
            SchemaMigration(1, "create tables and indexes", SchemaMigrator.MIGRATIONS[0].apply),
            SchemaMigration(2, "raced") { conn, schema ->
                conn.createStatement().use {
                    it.execute("INSERT INTO ${schema.schemaVersion} (version, description, applied_at) VALUES (2, 'other server', 0)")
                }
                throw java.sql.SQLException("duplicate column name")
            },
            SchemaMigration(3, "after it") { _, _ -> }
        )
        connect(dir).use { conn ->
            assertEquals(3, SchemaMigrator(sql, steps).migrate(conn))
            assertEquals(listOf(1, 2, 3), conn.recordedVersions())
        }
    }

    @Test
    fun `a step that fails on its own is still an error`(@TempDir dir: Path) {
        val steps = listOf(
            SchemaMigration(1, "create tables and indexes", SchemaMigrator.MIGRATIONS[0].apply),
            SchemaMigration(2, "broken") { _, _ -> throw java.sql.SQLException("boom") }
        )
        connect(dir).use { conn ->
            assertThrows<java.sql.SQLException> { SchemaMigrator(sql, steps).migrate(conn) }
            assertEquals(listOf(1), conn.recordedVersions())
        }
    }

    @Test
    fun `migrations must be numbered in order`() {
        assertThrows<IllegalArgumentException> {
            SchemaMigrator(sql, listOf(SchemaMigration(2, "two") { _, _ -> }))
        }
    }

    @Test
    fun `a newer schema is refused and the storage does not start`(@TempDir dir: Path) {
        connect(dir).use { conn ->
            conn.createStatement().use {
                it.execute(
                    "CREATE TABLE ${sql.schemaVersion} (version INTEGER NOT NULL PRIMARY KEY, " +
                        "description VARCHAR(255) NOT NULL, applied_at BIGINT NOT NULL)"
                )
                it.execute("INSERT INTO ${sql.schemaVersion} VALUES (99, 'from the future', 0)")
            }
        }

        val folder = dir.toFile()
        val plugin = mockk<MockedPlugin>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns folder
        val storage = SqliteStorage(plugin, "test.db")

        val error = assertThrows<SchemaTooNewException> { runBlocking { storage.initialize() } }
        assertEquals(99, error.found)
        assertEquals(SchemaMigrator(sql).latest, error.supported)

        connect(dir).use { conn -> assertFalse(conn.tableExists(sql.playerData), "nothing was changed") }
        runBlocking { storage.shutdown() }
        File(folder, "test.db").delete()
    }
}
