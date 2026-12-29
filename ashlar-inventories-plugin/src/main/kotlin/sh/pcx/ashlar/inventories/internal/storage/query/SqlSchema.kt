package sh.pcx.ashlar.inventories.internal.storage.query

/**
 * The SQL flavours the plugin writes. MariaDB uses the MySQL dialect: its DDL, upsert and type
 * names are the same; only the driver and URL differ.
 */
enum class SqlDialect(val displayName: String) {
    SQLITE("SQLite"),
    MYSQL("MySQL"),
    POSTGRESQL("PostgreSQL")
}

/**
 * One column of a table, with its type and constraints in each dialect. A column missing from an
 * existing table is added with exactly this definition, so every column after the first release
 * needs a DEFAULT (or must be nullable).
 */
class SqlColumn(val name: String, private val sqlite: String, private val mysql: String, private val postgres: String) {
    fun definition(dialect: SqlDialect): String = "$name " + when (dialect) {
        SqlDialect.SQLITE -> sqlite
        SqlDialect.MYSQL -> mysql
        SqlDialect.POSTGRESQL -> postgres
    }
}

/**
 * Table names, DDL and queries for one database: a [dialect] and a table-name [prefix].
 *
 * The prefix is validated ([validatePrefix]) because it is pasted into SQL. With the default prefix
 * the table and index names are those of every earlier release, so existing databases are used as
 * they are.
 */
class SqlSchema(val dialect: SqlDialect, prefix: String = DEFAULT_PREFIX) {

    val prefix: String = validatePrefix(prefix)

    val playerData = "${this.prefix}player_data"
    val versions = "${this.prefix}versions"
    val deaths = "${this.prefix}deaths"
    val tempGroups = "${this.prefix}temp_groups"

    /** One row per schema migration run on this database (see SchemaMigrator). */
    val schemaVersion = "${this.prefix}schema_version"

    /** Every table this schema creates under its prefix, `schema_version` included. */
    val tables: List<String> = listOf(playerData, versions, deaths, tempGroups, schemaVersion)

    /**
     * Index names are global to the database in SQLite and per schema in PostgreSQL, so two
     * prefixes in one database need their own. The default prefix keeps the historical names.
     */
    fun index(name: String): String = if (prefix == DEFAULT_PREFIX) name else "$prefix$name"

    // ═══════════════════════════════════════════════════════════════════
    // Player data
    // ═══════════════════════════════════════════════════════════════════

    /** The player data columns in insert order (without the generated id). */
    val playerDataColumns: List<SqlColumn> = PLAYER_DATA_COLUMNS

    private val playerDataColumnNames = playerDataColumns.map { it.name }

    /** Columns that are the unique key of a player data row; never updated by the upsert. */
    private val playerDataKey = listOf("uuid", "group_name", "gamemode")

    fun createStatements(): List<String> = buildList {
        add(createPlayerData())
        add(createTable(versions, VERSION_COLUMNS, "id"))
        add(createTable(deaths, DEATH_COLUMNS, "id"))
        add(createTable(tempGroups, TEMP_GROUP_COLUMNS, "player_uuid"))
        addAll(createIndexes())
    }

    private fun createPlayerData(): String {
        val id = when (dialect) {
            SqlDialect.SQLITE -> "id INTEGER PRIMARY KEY AUTOINCREMENT"
            SqlDialect.MYSQL -> "id BIGINT PRIMARY KEY AUTO_INCREMENT"
            SqlDialect.POSTGRESQL -> "id BIGSERIAL PRIMARY KEY"
        }
        val body = buildList {
            add(id)
            playerDataColumns.forEach { add(it.definition(dialect)) }
            if (dialect == SqlDialect.MYSQL) {
                add("UNIQUE KEY unique_player_group (uuid, group_name, gamemode)")
                add("INDEX idx_uuid (uuid)")
                add("INDEX idx_group (group_name)")
            } else {
                add("UNIQUE(uuid, group_name, gamemode)")
            }
        }
        return "CREATE TABLE IF NOT EXISTS $playerData (\n    ${body.joinToString(",\n    ")}\n)$tableOptions"
    }

    private fun createTable(table: String, columns: List<SqlColumn>, primaryKey: String): String {
        val body = columns.map { column ->
            column.definition(dialect) + if (column.name == primaryKey) " PRIMARY KEY" else ""
        } + mysqlInlineIndexes(table)
        return "CREATE TABLE IF NOT EXISTS $table (\n    ${body.joinToString(",\n    ")}\n)$tableOptions"
    }

    private val tableOptions: String
        get() = if (dialect == SqlDialect.MYSQL) MYSQL_TABLE_OPTIONS else ""

    /** Secondary indexes per table: name to columns. */
    private fun indexes(): Map<String, List<Pair<String, String>>> = mapOf(
        playerData to listOf(
            "idx_uuid" to "uuid",
            "idx_group" to "group_name",
            "idx_uuid_group" to "uuid, group_name"
        ),
        versions to listOf(
            "idx_versions_player" to "player_uuid",
            "idx_versions_player_group" to "player_uuid, group_name",
            "idx_versions_timestamp" to "timestamp"
        ),
        deaths to listOf(
            "idx_deaths_player" to "player_uuid",
            "idx_deaths_timestamp" to "timestamp"
        ),
        tempGroups to listOf("idx_temp_expires" to "expires_at")
    )

    /** MySQL declares indexes inside CREATE TABLE (its CREATE INDEX has no IF NOT EXISTS). */
    private fun mysqlInlineIndexes(table: String): List<String> {
        if (dialect != SqlDialect.MYSQL) return emptyList()
        return MYSQL_INLINE_INDEXES[table.removePrefix(prefix)].orEmpty()
    }

    private fun createIndexes(): List<String> {
        if (dialect == SqlDialect.MYSQL) return emptyList()
        return indexes().flatMap { (table, list) ->
            list.map { (name, columns) -> "CREATE INDEX IF NOT EXISTS ${index(name)} ON $table ($columns)" }
        }
    }

    /** Adds a column that an older schema lacks. */
    fun addColumn(table: String, column: SqlColumn): String =
        "ALTER TABLE $table ADD COLUMN ${column.definition(dialect)}"

    /** Insert or update one player data row; parameters in [playerDataColumns] order. */
    val upsertPlayerData: String = upsert(playerData, playerDataColumnNames, playerDataKey)

    /**
     * Like [upsertPlayerData], but an existing row is only updated when the new version is higher
     * than the stored one; parameters in [playerDataColumns] order. On SQLite and PostgreSQL a
     * skipped update reports 0 rows. MySQL and MariaDB report 1 for an insert and for a skipped
     * update alike (their drivers count found rows) and 2 for an update, so the caller also reads
     * the version before and after with [selectPlayerDataVersion].
     */
    val upsertPlayerDataIfNewer: String = run {
        val placeholders = playerDataColumnNames.joinToString(", ") { "?" }
        val insert = "INSERT INTO $playerData (${playerDataColumnNames.joinToString(", ")}) VALUES ($placeholders)"
        // version goes last: MySQL applies the assignments in order, and every condition must see
        // the stored version, not the new one.
        val updated = playerDataColumnNames.filter { it !in playerDataKey && it != "version" } + "version"
        when (dialect) {
            SqlDialect.MYSQL -> "$insert ON DUPLICATE KEY UPDATE " +
                updated.joinToString(", ") { "$it = IF(VALUES(version) > version, VALUES($it), $it)" }
            SqlDialect.SQLITE, SqlDialect.POSTGRESQL ->
                "$insert ON CONFLICT(${playerDataKey.joinToString(", ")}) DO UPDATE SET " +
                    updated.joinToString(", ") { "$it = excluded.$it" } +
                    " WHERE $playerData.version < excluded.version"
        }
    }

    /** The stored version of one row: key parameters uuid, group, gamemode. */
    val selectPlayerDataVersion = "SELECT version FROM $playerData WHERE uuid = ? AND group_name = ? AND gamemode = ?"

    val selectPlayerData = "SELECT * FROM $playerData WHERE uuid = ? AND group_name = ? AND gamemode = ?"

    /**
     * Rewrites a row's items ([REWRITTEN_COLUMNS], in order) if it is still the one that was read:
     * key, then version and timestamp.
     */
    val rewriteItems = "UPDATE $playerData SET " + REWRITTEN_COLUMNS.joinToString(", ") { "$it = ?" } +
        " WHERE uuid = ? AND group_name = ? AND gamemode = ? AND version = ? AND timestamp = ?"

    /** A copy of the player data table under a new name, data included; one statement per entry. */
    fun copyPlayerData(target: String): List<String> = when (dialect) {
        // CREATE TABLE ... SELECT is refused by MySQL servers that enforce GTID consistency.
        SqlDialect.MYSQL -> listOf(
            "CREATE TABLE $target LIKE $playerData",
            "INSERT INTO $target SELECT * FROM $playerData"
        )
        SqlDialect.SQLITE, SqlDialect.POSTGRESQL -> listOf("CREATE TABLE $target AS SELECT * FROM $playerData")
    }

    /** Every row a player has in a group (combined slot and per-gamemode rows), newest first. */
    val selectPlayerDataByGroup = "SELECT * FROM $playerData WHERE uuid = ? AND group_name = ? ORDER BY timestamp DESC"

    val selectAllPlayerData = "SELECT * FROM $playerData WHERE uuid = ?"
    val deletePlayerData = "DELETE FROM $playerData WHERE uuid = ? AND group_name = ? AND gamemode = ?"
    val deletePlayerDataByGroup = "DELETE FROM $playerData WHERE uuid = ? AND group_name = ?"
    val deleteAllPlayerData = "DELETE FROM $playerData WHERE uuid = ?"
    val existsPlayerData = "SELECT 1 FROM $playerData WHERE uuid = ? AND group_name = ? AND gamemode = ? LIMIT 1"
    val existsPlayerDataByGroup = "SELECT 1 FROM $playerData WHERE uuid = ? AND group_name = ? LIMIT 1"
    val selectAllUuids = "SELECT DISTINCT uuid FROM $playerData"
    val selectPlayerGroups = "SELECT DISTINCT group_name FROM $playerData WHERE uuid = ?"

    /** The newest record's UUID for a player name; the parameter is the name in lower case. */
    val selectUuidByName =
        "SELECT uuid FROM $playerData WHERE LOWER(player_name) = ? ORDER BY timestamp DESC LIMIT 1"
    val countEntries = "SELECT COUNT(*) FROM $playerData"

    /** Every (uuid, player name) pair with the newest timestamp it was saved at. */
    val selectPlayerNames =
        "SELECT uuid, player_name, MAX(timestamp) AS saved_at FROM $playerData GROUP BY uuid, player_name"

    // ═══════════════════════════════════════════════════════════════════
    // Versions, deaths, temporary groups
    // ═══════════════════════════════════════════════════════════════════

    val insertVersion =
        "INSERT INTO $versions (id, player_uuid, group_name, gamemode, timestamp, trigger_type, data, metadata) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
    val selectVersionsByPlayer = "SELECT * FROM $versions WHERE player_uuid = ? ORDER BY timestamp DESC LIMIT ?"
    val selectVersionsByPlayerGroup =
        "SELECT * FROM $versions WHERE player_uuid = ? AND group_name = ? ORDER BY timestamp DESC LIMIT ?"
    val selectVersionById = "SELECT * FROM $versions WHERE id = ?"
    val deleteVersionById = "DELETE FROM $versions WHERE id = ?"
    val deleteVersionsOlderThan = "DELETE FROM $versions WHERE timestamp < ?"

    val insertDeathRecord =
        "INSERT INTO $deaths (id, player_uuid, timestamp, world, x, y, z, death_cause, killer_name, killer_uuid, " +
            "group_name, gamemode, inventory_data) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
    val selectDeathsByPlayer = "SELECT * FROM $deaths WHERE player_uuid = ? ORDER BY timestamp DESC LIMIT ?"
    val selectDeathById = "SELECT * FROM $deaths WHERE id = ?"
    val deleteDeathById = "DELETE FROM $deaths WHERE id = ?"
    val deleteDeathsOlderThan = "DELETE FROM $deaths WHERE timestamp < ?"

    val upsertTempGroup: String = upsert(
        tempGroups,
        listOf("player_uuid", "temp_group", "original_group", "expires_at", "assigned_by", "assigned_at", "reason"),
        listOf("player_uuid")
    )
    val selectTempGroup = "SELECT * FROM $tempGroups WHERE player_uuid = ?"
    val selectAllTempGroups = "SELECT * FROM $tempGroups"
    val deleteTempGroup = "DELETE FROM $tempGroups WHERE player_uuid = ?"
    val deleteExpiredTempGroups = "DELETE FROM $tempGroups WHERE expires_at < ?"

    /** Insert, or update the non-key columns when a row with the same [key] exists. */
    private fun upsert(table: String, columns: List<String>, key: List<String>): String {
        val placeholders = columns.joinToString(", ") { "?" }
        val updated = columns.filter { it !in key }
        val insert = "INSERT INTO $table (${columns.joinToString(", ")}) VALUES ($placeholders)"
        return when (dialect) {
            SqlDialect.MYSQL ->
                "$insert ON DUPLICATE KEY UPDATE " + updated.joinToString(", ") { "$it = VALUES($it)" }
            SqlDialect.SQLITE, SqlDialect.POSTGRESQL ->
                "$insert ON CONFLICT(${key.joinToString(", ")}) DO UPDATE SET " +
                    updated.joinToString(", ") { "$it = excluded.$it" }
        }
    }

    companion object {
        /** The columns [rewriteItems] sets: the item values and the record's format marker. */
        val REWRITTEN_COLUMNS = listOf(
            "main_inventory", "armor_inventory", "offhand", "ender_chest", "item_format", "format_version"
        )

        /** The prefix every release before 1.3.0 used (and the default). */
        const val DEFAULT_PREFIX = "xinventories_"

        private const val MYSQL_TABLE_OPTIONS = " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci"

        private const val MAX_PREFIX_LENGTH = 32
        private val PREFIX_PATTERN = Regex("[a-z0-9_]*")

        /**
         * The prefix in lower case. Letters, digits and underscores only, at most 32 characters:
         * it becomes part of SQL statements, and PostgreSQL folds unquoted names to lower case.
         */
        fun validatePrefix(prefix: String): String {
            val lower = prefix.lowercase()
            require(lower.length <= MAX_PREFIX_LENGTH && PREFIX_PATTERN.matches(lower)) {
                "table prefix '$prefix' may only contain letters, digits and '_' " +
                    "(at most $MAX_PREFIX_LENGTH characters)"
            }
            return lower
        }

        private fun col(name: String, sqlite: String, mysql: String, postgres: String = mysql) =
            SqlColumn(name, sqlite, mysql, postgres)

        private fun text(name: String, big: Boolean = false) =
            col(name, "TEXT", if (big) "MEDIUMTEXT" else "TEXT", "TEXT")

        private fun int(name: String, default: Int) =
            col(
                name,
                "INTEGER NOT NULL DEFAULT $default",
                "INT NOT NULL DEFAULT $default",
                "INTEGER NOT NULL DEFAULT $default"
            )

        private fun real(name: String, default: String) =
            col(
                name,
                "REAL NOT NULL DEFAULT $default",
                "FLOAT NOT NULL DEFAULT $default",
                "REAL NOT NULL DEFAULT $default"
            )

        private fun double(name: String, default: String) =
            col(name, "REAL NOT NULL DEFAULT $default", "DOUBLE NOT NULL DEFAULT $default",
                "DOUBLE PRECISION NOT NULL DEFAULT $default")

        private fun flag(name: String) =
            col(name, "INTEGER NOT NULL DEFAULT 0", "TINYINT(1) NOT NULL DEFAULT 0", "BOOLEAN NOT NULL DEFAULT FALSE")

        private fun varchar(name: String, length: Int, notNull: Boolean) =
            (if (notNull) " NOT NULL" else "").let { nn -> col(name, "TEXT$nn", "VARCHAR($length)$nn") }

        private val PLAYER_DATA_COLUMNS = listOf(
            varchar("uuid", 36, notNull = true),
            varchar("player_name", 64, notNull = true),
            varchar("group_name", 64, notNull = true),
            varchar("gamemode", 16, notNull = true),
            col("timestamp", "INTEGER NOT NULL", "BIGINT NOT NULL"),
            double("health", "20.0"),
            double("max_health", "20.0"),
            int("food_level", 20),
            real("saturation", "5.0"),
            real("exhaustion", "0.0"),
            real("experience", "0.0"),
            int("level", 0),
            int("total_experience", 0),
            text("main_inventory", big = true),
            text("armor_inventory"),
            text("offhand"),
            text("ender_chest", big = true),
            text("potion_effects"),
            text("balances"),
            col("version", "INTEGER NOT NULL DEFAULT 0", "BIGINT NOT NULL DEFAULT 0"),
            text("statistics", big = true),
            text("advancements", big = true),
            text("recipes", big = true),
            flag("is_flying"),
            flag("allow_flight"),
            col("display_name", "TEXT", "VARCHAR(256)"),
            real("fall_distance", "0.0"),
            int("fire_ticks", 0),
            int("maximum_air", 300),
            int("remaining_air", 300),
            varchar("actual_gamemode", 16, notNull = false),
            // 1.3.0: record layout and item format (rows from before have neither: 1, bukkit),
            // and further per-record state as a YAML map.
            int("format_version", 1),
            col("item_format", "TEXT NOT NULL DEFAULT 'bukkit'", "VARCHAR(16) NOT NULL DEFAULT 'bukkit'"),
            text("extra", big = true)
        )

        private val VERSION_COLUMNS = listOf(
            varchar("id", 36, notNull = false),
            varchar("player_uuid", 36, notNull = true),
            varchar("group_name", 64, notNull = true),
            varchar("gamemode", 16, notNull = false),
            col("timestamp", "INTEGER NOT NULL", "BIGINT NOT NULL"),
            varchar("trigger_type", 32, notNull = true),
            col("data", "TEXT NOT NULL", "MEDIUMTEXT NOT NULL", "TEXT NOT NULL"),
            text("metadata")
        )

        private val DEATH_COLUMNS = listOf(
            varchar("id", 36, notNull = false),
            varchar("player_uuid", 36, notNull = true),
            col("timestamp", "INTEGER NOT NULL", "BIGINT NOT NULL"),
            varchar("world", 64, notNull = true),
            col("x", "REAL NOT NULL", "DOUBLE NOT NULL", "DOUBLE PRECISION NOT NULL"),
            col("y", "REAL NOT NULL", "DOUBLE NOT NULL", "DOUBLE PRECISION NOT NULL"),
            col("z", "REAL NOT NULL", "DOUBLE NOT NULL", "DOUBLE PRECISION NOT NULL"),
            varchar("death_cause", 64, notNull = false),
            varchar("killer_name", 64, notNull = false),
            varchar("killer_uuid", 36, notNull = false),
            varchar("group_name", 64, notNull = true),
            varchar("gamemode", 16, notNull = true),
            col("inventory_data", "TEXT NOT NULL", "MEDIUMTEXT NOT NULL", "TEXT NOT NULL")
        )

        private val TEMP_GROUP_COLUMNS = listOf(
            varchar("player_uuid", 36, notNull = false),
            varchar("temp_group", 64, notNull = true),
            varchar("original_group", 64, notNull = true),
            col("expires_at", "INTEGER NOT NULL", "BIGINT NOT NULL"),
            varchar("assigned_by", 64, notNull = false),
            col("assigned_at", "INTEGER NOT NULL", "BIGINT NOT NULL"),
            col("reason", "TEXT", "VARCHAR(255)")
        )

        /** Index clauses inside MySQL's CREATE TABLE, by table name without the prefix. */
        private val MYSQL_INLINE_INDEXES = mapOf(
            "versions" to listOf(
                "INDEX idx_player_uuid (player_uuid)",
                "INDEX idx_player_group (player_uuid, group_name)",
                "INDEX idx_timestamp (timestamp)"
            ),
            "deaths" to listOf(
                "INDEX idx_deaths_player (player_uuid)",
                "INDEX idx_deaths_timestamp (timestamp)"
            ),
            "temp_groups" to listOf("INDEX idx_temp_expires (expires_at)")
        )
    }
}
