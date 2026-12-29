package sh.pcx.ashlar.inventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema

@DisplayName("SQL schema and table prefix")
class SqlSchemaTest {

    @ParameterizedTest
    @EnumSource(SqlDialect::class)
    @DisplayName("the default prefix keeps the table names of earlier releases")
    fun defaultNamesUnchanged(dialect: SqlDialect) {
        val schema = SqlSchema(dialect)

        assertEquals("xinventories_player_data", schema.playerData)
        assertEquals("xinventories_versions", schema.versions)
        assertEquals("xinventories_deaths", schema.deaths)
        assertEquals("xinventories_temp_groups", schema.tempGroups)
        assertEquals("idx_uuid", schema.index("idx_uuid"))
    }

    @Test
    @DisplayName("a custom prefix applies to every table, index and query")
    fun customPrefix() {
        val schema = SqlSchema(SqlDialect.SQLITE, "Lobby_")

        assertEquals("lobby_player_data", schema.playerData, "lower-cased for PostgreSQL")
        val ddl = schema.createStatements().joinToString("\n")
        assertFalse(ddl.contains("xinventories_"), ddl)
        assertTrue(ddl.contains("CREATE INDEX IF NOT EXISTS lobby_idx_uuid ON lobby_player_data"), ddl)
        assertTrue(schema.upsertPlayerData.startsWith("INSERT INTO lobby_player_data"))
        assertTrue(schema.selectPlayerData.contains("FROM lobby_player_data"))
    }

    @Test
    @DisplayName("an empty prefix is allowed")
    fun emptyPrefix() {
        assertEquals("player_data", SqlSchema(SqlDialect.MYSQL, "").playerData)
    }

    @ParameterizedTest
    @ValueSource(strings = ["xinv-", "a b", "x;DROP TABLE y;--", "äöü_", "0123456789012345678901234567890123"])
    @DisplayName("a prefix that is not a plain identifier is rejected")
    fun invalidPrefix(prefix: String) {
        assertThrows<IllegalArgumentException> { SqlSchema.validatePrefix(prefix) }
    }

    @Test
    @DisplayName("each dialect writes its own upsert")
    fun upserts() {
        val mysql = SqlSchema(SqlDialect.MYSQL).upsertPlayerData
        val postgres = SqlSchema(SqlDialect.POSTGRESQL).upsertPlayerData
        val sqlite = SqlSchema(SqlDialect.SQLITE).upsertPlayerData

        assertTrue(mysql.contains("ON DUPLICATE KEY UPDATE player_name = VALUES(player_name)"), mysql)
        assertTrue(postgres.contains("ON CONFLICT(uuid, group_name, gamemode) DO UPDATE SET player_name = excluded.player_name"))
        assertEquals(postgres, sqlite)
        assertFalse(mysql.contains("uuid = VALUES(uuid)"), "the key is never updated")
        val columns = SqlSchema(SqlDialect.SQLITE).playerDataColumns.size
        assertEquals(columns, sqlite.substringAfter("VALUES (").substringBefore(")").count { it == '?' })
    }

    @Test
    @DisplayName("PostgreSQL gets its own types and separate index statements")
    fun postgresDdl() {
        val ddl = SqlSchema(SqlDialect.POSTGRESQL).createStatements()

        assertTrue(ddl[0].contains("id BIGSERIAL PRIMARY KEY"), ddl[0])
        assertTrue(ddl[0].contains("is_flying BOOLEAN NOT NULL DEFAULT FALSE"), ddl[0])
        assertTrue(ddl[0].contains("health DOUBLE PRECISION"), ddl[0])
        assertFalse(ddl.any { it.contains("MEDIUMTEXT") || it.contains("ENGINE=") || it.contains(" INDEX idx") && it.startsWith("CREATE TABLE") })
        assertTrue(ddl.any { it == "CREATE INDEX IF NOT EXISTS idx_uuid ON xinventories_player_data (uuid)" })
    }

    @Test
    @DisplayName("MySQL declares its indexes inside CREATE TABLE")
    fun mysqlDdl() {
        val ddl = SqlSchema(SqlDialect.MYSQL).createStatements()

        assertEquals(4, ddl.size, "four tables, no separate index statements")
        assertTrue(ddl[0].contains("UNIQUE KEY unique_player_group (uuid, group_name, gamemode)"))
        assertTrue(ddl.all { it.endsWith("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci") })
    }
}
