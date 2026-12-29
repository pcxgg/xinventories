package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.sql.Connection
import java.sql.SQLException

/**
 * One numbered step of the SQL schema. Every step must be safe to run again on a database that
 * already has it (a crash between the step and its row in `schema_version` runs it again, and a
 * database from before 1.3.0 has no `schema_version` at all and gets every step).
 */
class SchemaMigration(
    val version: Int,
    val description: String,
    val apply: (Connection, SqlSchema) -> Unit
)

/** The database was written by a newer Ashlar Inventories, whose schema this one does not know. */
class SchemaTooNewException(val found: Int, val supported: Int, table: String) : IllegalStateException(
    "The database schema is version $found (table $table), newer than this Ashlar Inventories understands " +
        "(up to $supported). It was written by a newer Ashlar Inventories: update the plugin, or restore a " +
        "backup from before the upgrade. Nothing was changed."
)

/**
 * Brings a database to the newest schema: reads the version from `<prefix>schema_version`, refuses
 * a version newer than [migrations] know, and runs the missing steps in order, recording each.
 *
 * To change the schema, add a step with the next number; never change what an existing step does
 * to a database (it has already run on servers).
 */
class SchemaMigrator(
    private val schema: SqlSchema,
    private val migrations: List<SchemaMigration> = MIGRATIONS
) {

    init {
        require(migrations.map { it.version } == (1..migrations.size).toList()) {
            "schema migrations must be numbered 1, 2, 3, ... in order"
        }
    }

    val latest: Int = migrations.size

    private val table = schema.schemaVersion

    /** The schema version recorded in the database; 0 for one without `schema_version`. */
    fun currentVersion(conn: Connection): Int {
        createVersionTable(conn)
        return conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT MAX(version) FROM $table").use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    /**
     * Runs the steps the database has not had yet; returns the version it is at afterwards.
     * @throws SchemaTooNewException when the database is newer than [latest] (nothing is changed)
     */
    fun migrate(conn: Connection): Int {
        val current = currentVersion(conn)
        if (current > latest) throw SchemaTooNewException(current, latest, table)
        val pending = migrations.filter { it.version > current }
        if (pending.isEmpty()) return current
        Logging.info("Updating the database schema from version $current to $latest...")
        for (migration in pending) {
            Logging.debug { "Schema migration ${migration.version}: ${migration.description}" }
            try {
                migration.apply(conn, schema)
                record(conn, migration)
            } catch (e: SQLException) {
                // Two servers starting on one database both run the missing steps. A step the other
                // server finished first can fail here (its column or index exists by now), and its
                // version is then recorded: the step is done either way.
                if (currentVersion(conn) < migration.version) throw e
                Logging.debug { "Schema migration ${migration.version} was applied by another server meanwhile" }
            }
        }
        return latest
    }

    private fun createVersionTable(conn: Connection) {
        conn.createStatement().use { stmt ->
            stmt.execute(
                "CREATE TABLE IF NOT EXISTS $table (version INTEGER NOT NULL PRIMARY KEY, " +
                    "description VARCHAR(255) NOT NULL, applied_at BIGINT NOT NULL)"
            )
        }
    }

    private fun record(conn: Connection, migration: SchemaMigration) {
        try {
            conn.prepareStatement("INSERT INTO $table (version, description, applied_at) VALUES (?, ?, ?)").use { stmt ->
                stmt.setInt(1, migration.version)
                stmt.setString(2, migration.description.take(255))
                stmt.setLong(3, System.currentTimeMillis())
                stmt.executeUpdate()
            }
        } catch (e: SQLException) {
            // Another server sharing the database ran the same (re-runnable) step at the same time.
            if (currentVersion(conn) < migration.version) throw e
        }
    }

    companion object {

        /** Column sizes of player_name before 1.3.0 (MySQL VARCHAR(16)) are widened to this. */
        const val PLAYER_NAME_LENGTH = 64

        /**
         * The steps, oldest first. 1-3 are what every start did before schema_version existed
         * (create if missing, add missing columns, widen player_name), so a database from any
         * earlier release ends up the same as a new one.
         */
        val MIGRATIONS: List<SchemaMigration> = listOf(
            SchemaMigration(1, "create tables and indexes") { conn, schema ->
                conn.createStatement().use { stmt -> schema.createStatements().forEach { stmt.execute(it) } }
            },
            SchemaMigration(2, "add the player data columns added since 1.0") { conn, schema ->
                addMissingPlayerDataColumns(conn, schema)
            },
            SchemaMigration(3, "widen player_name to $PLAYER_NAME_LENGTH characters (MySQL, MariaDB)") { conn, schema ->
                if (schema.dialect == SqlDialect.MYSQL) widenPlayerName(conn, schema)
            }
        )

        /** Adds each player data column the table lacks, with the column's default for existing rows. */
        fun addMissingPlayerDataColumns(conn: Connection, schema: SqlSchema) {
            val existing = conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT * FROM ${schema.playerData} WHERE 1 = 0").use { rs ->
                    (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
                }
            }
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
}
