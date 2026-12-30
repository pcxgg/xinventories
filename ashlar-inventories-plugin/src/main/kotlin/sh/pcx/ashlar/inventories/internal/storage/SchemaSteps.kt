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
            step(1, "create tables and indexes", schema) { conn ->
                conn.createStatement().use { stmt -> schema.createStatements().forEach { stmt.execute(it) } }
            },
            step(2, "add the player data columns added since 1.0", schema) { conn -> addMissingPlayerDataColumns(conn, schema) },
            step(3, "widen player_name to $PLAYER_NAME_LENGTH characters (MySQL, MariaDB)", schema) { conn ->
                if (schema.dialect == SqlDialect.MYSQL) widenPlayerName(conn, schema)
            }
        )
    )

    private fun step(version: Int, description: String, schema: SqlSchema, body: (Connection) -> Unit) =
        Migrations.Step(version, description) { conn, _, _ ->
            Logging.debug { "Schema step $version: $description" }
            allowNoDescription(conn, schema)
            body(conn)
        }

    /**
     * 1.3 wrote a description beside each version, in a column that must be filled; Mortar records
     * the number and the time only. Needed only where 1.3 was stopped in the middle of its steps.
     */
    private fun allowNoDescription(conn: Connection, schema: SqlSchema) {
        val table = schema.schemaVersion
        if ("description" !in columnsOf(conn, table)) return
        conn.createStatement().use { stmt ->
            when (schema.dialect) {
                SqlDialect.MYSQL -> stmt.execute("ALTER TABLE $table MODIFY COLUMN description VARCHAR(255) NULL")
                SqlDialect.POSTGRESQL -> stmt.execute("ALTER TABLE $table ALTER COLUMN description DROP NOT NULL")
                SqlDialect.SQLITE -> {
                    // SQLite cannot change a column. The step runs in one transaction.
                    stmt.execute("DROP TABLE IF EXISTS ${table}_new")
                    stmt.execute(
                        "CREATE TABLE ${table}_new (version INTEGER NOT NULL PRIMARY KEY, description VARCHAR(255), " +
                            "applied_at BIGINT NOT NULL)"
                    )
                    stmt.execute("INSERT INTO ${table}_new SELECT version, description, applied_at FROM $table")
                    stmt.execute("DROP TABLE $table")
                    stmt.execute("ALTER TABLE ${table}_new RENAME TO $table")
                }
            }
        }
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
