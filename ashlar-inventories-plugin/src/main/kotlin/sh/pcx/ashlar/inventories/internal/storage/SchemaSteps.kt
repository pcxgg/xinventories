package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.storage.Migrations
import java.sql.Connection

/**
 * The steps of the SQL schema, for Mortar to run and record in `<prefix>schema_version`. The version
 * and the tables are those of 1.3, so a 1.3 server and this one can share a database.
 *
 * To change the schema, add a step with the next number; never change what an existing step does to
 * a database (it has already run on servers). Every step must be safe to run again.
 */
object SchemaSteps {

    /** Column sizes of player_name before 1.3.0 (MySQL VARCHAR(16)) are widened to this. */
    const val PLAYER_NAME_LENGTH = 64

    /**
     * The steps, oldest first. 1-3 are what every start did before schema_version existed (create if
     * missing, add missing columns, widen player_name), so a database from any earlier release ends
     * up the same as a new one.
     */
    fun of(schema: SqlSchema): Migrations = Migrations(
        listOf(
            step(1, "create tables and indexes") { conn ->
                conn.createStatement().use { stmt -> schema.createStatements().forEach { stmt.execute(it) } }
            },
            step(2, "add the player data columns added since 1.0") { conn -> addMissingPlayerDataColumns(conn, schema) },
            step(3, "widen player_name to $PLAYER_NAME_LENGTH characters (MySQL, MariaDB)") { conn ->
                if (schema.dialect == SqlDialect.MYSQL) widenPlayerName(conn, schema)
            }
        )
    )

    private fun step(version: Int, description: String, body: (Connection) -> Unit) =
        Migrations.Step(version, description) { conn, _, _ ->
            Logging.debug { "Schema step $version: $description" }
            body(conn)
        }

    private fun columnsOf(conn: Connection, table: String): Set<String> = conn.createStatement().use { stmt ->
        stmt.executeQuery("SELECT * FROM $table WHERE 1 = 0").use { rs ->
            (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
        }
    }

    /** Adds each player data column the table lacks, with the column's default for existing rows. */
    fun addMissingPlayerDataColumns(conn: Connection, schema: SqlSchema) {
        val existing = columnsOf(conn, schema.playerData)
        val missing = schema.playerDataColumns.filter { it.name !in existing }
        if (missing.isEmpty()) return
        Logging.info("Running database migration: adding column(s) ${missing.joinToString { it.name }}...")
        conn.createStatement().use { stmt ->
            missing.forEach { stmt.execute(schema.addColumn(schema.playerData, it)) }
        }
    }

    /** Widens player_name from VARCHAR(16) (before 1.3.0), which rejected Floodgate (Bedrock) names. */
    private fun widenPlayerName(conn: Connection, schema: SqlSchema) {
        val size = conn.metaData.getColumns(conn.catalog, null, schema.playerData, "player_name").use { rs ->
            if (rs.next()) rs.getInt("COLUMN_SIZE") else return
        }
        if (size >= PLAYER_NAME_LENGTH) return

        Logging.info("Running database migration: widening player_name to $PLAYER_NAME_LENGTH characters...")
        conn.createStatement().use { stmt ->
            stmt.execute(
                "ALTER TABLE ${schema.playerData} MODIFY COLUMN player_name VARCHAR($PLAYER_NAME_LENGTH) NOT NULL"
            )
        }
    }
}
