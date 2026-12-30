package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.TemporaryGroupAssignment
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import sh.pcx.mortar.storage.DataSources
import sh.pcx.mortar.storage.DriverFeatures
import sh.pcx.mortar.storage.SqlDatabase
import sh.pcx.mortar.storage.StorageSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.bukkit.GameMode
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.io.IOException
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Everything the SQL backends share: the queries of [schema] and the mapping between rows and
 * objects, over Mortar's connections, drivers and schema steps. A subclass only says where its
 * database is ([settings]).
 */
abstract class SqlStorage(
    plugin: PluginContext,
    val schema: SqlSchema
) : AbstractStorage(plugin) {

    /** Where the database is, for Mortar's pool. */
    protected abstract fun settings(): StorageSettings

    /** Where statements run; never a server thread. */
    protected abstract val dispatcher: CoroutineDispatcher

    private var database: SqlDatabase? = null

    /** Where [db] gets its connections; replaced in tests. */
    internal var connections: () -> Connection = { (database ?: error("Database not connected")).connection() }

    /**
     * Runs [block] with a connection, off the calling thread. [block] must not suspend. The
     * connection is in auto-commit mode when handed over and must be left that way; for more than
     * one write see [transaction].
     */
    protected suspend fun <T> db(block: (Connection) -> T): T = withContext(dispatcher) { connections().use(block) }

    /** Runs [block] in one transaction, again when the database gave it up for another (a deadlock). */
    protected suspend fun <T> transaction(action: String, block: (Connection) -> T): T = withContext(dispatcher) {
        (database ?: error("Database not connected")).transaction(action, block)
    }

    /**
     * Opens the database through Mortar, which brings the schema up to date ([SchemaSteps]) and
     * refuses one a newer version wrote.
     */
    override suspend fun doInitialize() {
        withContext(dispatcher) {
            val settings = settings()
            val folder = plugin.plugin.dataFolder.toPath()
            DriverFeatures.prepare(settings, ::fetchDriver, POOL_NAME)
            // The pool keeps trying for its whole connection-timeout, and this start (or reload)
            // waits for it: a database that is away is asked once, and retried in the background.
            if (!settings.type().isFile) DataSources.probe(settings, folder, POOL_NAME, FIRST_ANSWER)
            database = SqlDatabase.open(settings, folder, SchemaSteps.of(schema), false, Logging::info, Logging::warning, POOL_NAME)
            Logging.debug { "Opened ${settings.describe()}" }
        }
    }

    private fun fetchDriver(feature: String): CompletableFuture<Void> = try {
        plugin.driverLoader(feature)
        CompletableFuture.completedFuture(null)
    } catch (e: IOException) {
        CompletableFuture.failedFuture(e)
    }

    override suspend fun doShutdown() {
        withContext(dispatcher) {
            database?.close()
            database = null
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Player data
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun doSavePlayerData(data: PlayerData) {
        val row = PlayerDataSerializer.toSqlMap(data)
        db { conn ->
            conn.prepareStatement(schema.upsertPlayerData).use { stmt ->
                bindPlayerData(stmt, row)
                stmt.executeUpdate()
            }
        }
    }

    /**
     * The conditional write is one statement ([SqlSchema.upsertPlayerDataIfNewer]), so a newer row
     * another server writes at the same moment is never replaced. The stored version is read back
     * afterwards: it says whether this record is the one stored.
     *
     * MySQL and MariaDB need more: their drivers count found rows, so an upsert that left an
     * existing row alone reports 1, the same as an insert, and a stored row of the same version
     * reads back as this record's version. There a row count of 2 means the row was updated, and a
     * count of 1 means a write only when no row existed before the statement.
     */
    override suspend fun savePlayerDataIfNewer(data: PlayerData): ConditionalSaveResult {
        check(initialized) { "$name storage is not initialized" }
        val row = PlayerDataSerializer.toSqlMap(data)
        val mysql = schema.dialect == SqlDialect.MYSQL
        return db { conn ->
            val before = if (mysql) storedVersion(conn, data) else null
            val changed = conn.prepareStatement(schema.upsertPlayerDataIfNewer).use { stmt ->
                bindPlayerData(stmt, row)
                stmt.executeUpdate()
            }
            val stored = storedVersion(conn, data)
            val written = when {
                stored != data.version -> false
                !mysql -> changed > 0
                else -> changed == MYSQL_ROW_UPDATED || (changed == 1 && before == null)
            }
            if (written) ConditionalSaveResult.Written else ConditionalSaveResult.NotNewer(stored ?: -1)
        }
    }

    private fun storedVersion(conn: Connection, data: PlayerData): Long? =
        conn.prepareStatement(schema.selectPlayerDataVersion).use { stmt ->
            stmt.setString(1, data.uuid.toString())
            stmt.setString(2, data.group)
            stmt.setString(3, data.storageGameMode?.name ?: PlayerDataSerializer.COMBINED_SLOT)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }

    override suspend fun doSavePlayerDataBatch(dataList: List<PlayerData>): Int {
        // Serialised first: a failure must not leave a half-written transaction behind.
        val rows = dataList.map { PlayerDataSerializer.toSqlMap(it) }
        return transaction("save ${rows.size} inventories") { conn ->
            conn.prepareStatement(schema.upsertPlayerData).use { stmt ->
                rows.forEach { row ->
                    bindPlayerData(stmt, row)
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
            rows.size
        }
    }

    /** Binds [row] (from [PlayerDataSerializer.toSqlMap]) in [SqlSchema.playerDataColumns] order. */
    private fun bindPlayerData(stmt: PreparedStatement, row: Map<String, Any?>) {
        schema.playerDataColumns.forEachIndexed { i, column ->
            val index = i + 1
            when (val value = row[column.name]) {
                null -> stmt.setObject(index, null)
                is String -> stmt.setString(index, value)
                is Long -> stmt.setLong(index, value)
                is Int -> stmt.setInt(index, value)
                is Double -> stmt.setDouble(index, value)
                is Float -> stmt.setFloat(index, value)
                is Boolean -> stmt.setBoolean(index, value)
                else -> error("column ${column.name} has an unsupported value type ${value::class.simpleName}")
            }
        }
    }

    override suspend fun doLoadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? = db { conn ->
        // A null gamemode is the group's combined slot, a row of its own keyed DEFAULT.
        conn.prepareStatement(schema.selectPlayerData).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.setString(2, group)
            stmt.setString(3, gameMode?.name ?: PlayerDataSerializer.COMBINED_SLOT)
            stmt.executeQuery().use { rs -> if (rs.next()) resultSetToPlayerDataStrict(rs) else null }
        }
    }

    override suspend fun doLoadGroupEntries(uuid: UUID, group: String): List<PlayerData> = db { conn ->
        conn.prepareStatement(schema.selectPlayerDataByGroup).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.setString(2, group)
            stmt.executeQuery().use { rs ->
                buildList { while (rs.next()) add(resultSetToPlayerDataStrict(rs)) }
            }
        }
    }

    override suspend fun doLoadAllPlayerData(uuid: UUID): AllPlayerDataResult = db { conn ->
        val result = mutableMapOf<String, PlayerData>()
        val failures = mutableMapOf<String, Throwable>()
        conn.prepareStatement(schema.selectAllPlayerData).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    try {
                        val data = resultSetToPlayerDataStrict(rs)
                        result[PlayerDataSerializer.slotKey(data)] = data
                    } catch (e: CorruptRecordException) {
                        failures["${rs.getString("group_name")}_${rs.getString("gamemode")}"] = e
                    }
                }
            }
        }
        AllPlayerDataResult(result, failures)
    }

    override suspend fun doDeletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean = db { conn ->
        val query = if (gameMode != null) schema.deletePlayerData else schema.deletePlayerDataByGroup
        conn.prepareStatement(query).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.setString(2, group)
            if (gameMode != null) stmt.setString(3, gameMode.name)
            stmt.executeUpdate() > 0
        }
    }

    override suspend fun doDeleteAllPlayerData(uuid: UUID): Int = db { conn ->
        conn.prepareStatement(schema.deleteAllPlayerData).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.executeUpdate()
        }
    }

    override suspend fun doHasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean = db { conn ->
        val query = if (gameMode != null) schema.existsPlayerData else schema.existsPlayerDataByGroup
        conn.prepareStatement(query).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.setString(2, group)
            if (gameMode != null) stmt.setString(3, gameMode.name)
            stmt.executeQuery().use { rs -> rs.next() }
        }
    }

    override suspend fun doGetAllPlayerUUIDs(): Set<UUID> = db { conn ->
        val result = mutableSetOf<UUID>()
        conn.createStatement().use { stmt ->
            stmt.executeQuery(schema.selectAllUuids).use { rs ->
                while (rs.next()) {
                    val value = rs.getString("uuid")
                    try {
                        result.add(UUID.fromString(value))
                    } catch (e: IllegalArgumentException) {
                        Logging.debug { "Invalid UUID in database: $value" }
                    }
                }
            }
        }
        result
    }

    override suspend fun findPlayerUuid(name: String): UUID? {
        if (!initialized) return null
        return db { conn ->
            conn.prepareStatement(schema.selectUuidByName).use { stmt ->
                stmt.setString(1, name.lowercase())
                stmt.executeQuery().use { rs ->
                    if (rs.next()) runCatching { UUID.fromString(rs.getString("uuid")) }.getOrNull() else null
                }
            }
        }
    }

    override suspend fun loadPlayerNames(): List<StoredPlayerName> {
        if (!initialized) return emptyList()
        return db { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery(schema.selectPlayerNames).use { rs ->
                    buildList {
                        while (rs.next()) {
                            val uuid = runCatching { UUID.fromString(rs.getString("uuid")) }.getOrNull() ?: continue
                            val name = rs.getString("player_name") ?: continue
                            add(StoredPlayerName(uuid, name, rs.getLong("saved_at")))
                        }
                    }
                }
            }
        }
    }

    override suspend fun doGetPlayerGroups(uuid: UUID): Set<String> = db { conn ->
        conn.prepareStatement(schema.selectPlayerGroups).use { stmt ->
            stmt.setString(1, uuid.toString())
            stmt.executeQuery().use { rs ->
                buildSet { while (rs.next()) add(rs.getString("group_name")) }
            }
        }
    }

    override suspend fun doGetEntryCount(): Int = db { conn ->
        conn.createStatement().use { stmt ->
            stmt.executeQuery(schema.countEntries).use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    override suspend fun doRewriteItemFormat(data: PlayerData, format: ItemFormat): Boolean {
        val row = PlayerDataSerializer.toSqlMap(data, format)
        return db { conn ->
            conn.prepareStatement(schema.rewriteItems).use { stmt ->
                SqlSchema.REWRITTEN_COLUMNS.forEachIndexed { i, column -> stmt.setObject(i + 1, row[column]) }
                var index = SqlSchema.REWRITTEN_COLUMNS.size
                stmt.setString(++index, data.uuid.toString())
                stmt.setString(++index, data.group)
                stmt.setString(++index, data.storageGameMode?.name ?: PlayerDataSerializer.COMBINED_SLOT)
                stmt.setLong(++index, data.version)
                stmt.setLong(++index, data.timestamp.toEpochMilli())
                stmt.executeUpdate() == 1
            }
        }
    }

    override suspend fun doQuarantineRecord(uuid: UUID, group: String, gameMode: GameMode?, target: File): Boolean {
        val row = db { conn ->
            conn.prepareStatement(schema.selectPlayerData).use { stmt ->
                stmt.setString(1, uuid.toString())
                stmt.setString(2, group)
                stmt.setString(3, gameMode?.name ?: PlayerDataSerializer.COMBINED_SLOT)
                stmt.executeQuery().use { rs -> if (rs.next()) resultSetToRow(rs) else null }
            }
        } ?: return false
        db { writeQuarantineRow(row, target) }
        return true
    }

    /**
     * Reads the current row for a load whose answer is acted on: a row that is not readable player
     * data is reported as corrupt instead of being skipped (see LoadResult).
     */
    private fun resultSetToPlayerDataStrict(rs: ResultSet): PlayerData {
        val row = resultSetToRow(rs)
        return try {
            PlayerDataSerializer.fromSqlMapStrict(row)
        } catch (e: Exception) {
            throw CorruptRecordException(
                "the row of ${row["uuid"]} in group '${row["group_name"]}' (${row["gamemode"]}) is not readable " +
                    "player data: ${e.message}", e
            )
        }
    }

    /** The current row as the column map [PlayerDataSerializer.fromSqlMap] reads. */
    private fun resultSetToRow(rs: ResultSet): Map<String, Any?> {
        val present = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }.toSet()
        fun <T> read(column: String, getter: (String) -> T): T? = if (column in present) getter(column) else null
        return mapOf(
            "uuid" to rs.getString("uuid"),
            "player_name" to rs.getString("player_name"),
            "group_name" to rs.getString("group_name"),
            "gamemode" to rs.getString("gamemode"),
            "actual_gamemode" to read("actual_gamemode", rs::getString),
            "timestamp" to rs.getLong("timestamp"),
            "health" to rs.getDouble("health"),
            "max_health" to rs.getDouble("max_health"),
            "food_level" to rs.getInt("food_level"),
            "saturation" to rs.getFloat("saturation"),
            "exhaustion" to rs.getFloat("exhaustion"),
            "experience" to rs.getFloat("experience"),
            "level" to rs.getInt("level"),
            "total_experience" to rs.getInt("total_experience"),
            "main_inventory" to rs.getString("main_inventory"),
            "armor_inventory" to rs.getString("armor_inventory"),
            "offhand" to rs.getString("offhand"),
            "ender_chest" to rs.getString("ender_chest"),
            "potion_effects" to rs.getString("potion_effects"),
            "balances" to rs.getString("balances"),
            "version" to rs.getLong("version"),
            "statistics" to read("statistics", rs::getString),
            "advancements" to read("advancements", rs::getString),
            "recipes" to read("recipes", rs::getString),
            "is_flying" to read("is_flying", rs::getBoolean),
            "allow_flight" to read("allow_flight", rs::getBoolean),
            "display_name" to read("display_name", rs::getString),
            "fall_distance" to read("fall_distance", rs::getFloat),
            "fire_ticks" to read("fire_ticks", rs::getInt),
            "maximum_air" to read("maximum_air", rs::getInt),
            "remaining_air" to read("remaining_air", rs::getInt),
            "format_version" to read("format_version", rs::getInt),
            "item_format" to read("item_format", rs::getString),
            "extra" to read("extra", rs::getString)
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // Inventory versions
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun doSaveVersion(version: InventoryVersion) {
        val dataYaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(version.data, dataYaml)
        val dataString = dataYaml.saveToString()
        val metadataString = version.metadata.entries.joinToString(";") { "${it.key}=${it.value}" }

        db { conn ->
            conn.prepareStatement(schema.insertVersion).use { stmt ->
                stmt.setString(1, version.id)
                stmt.setString(2, version.playerUuid.toString())
                stmt.setString(3, version.group)
                stmt.setString(4, version.gameMode?.name)
                stmt.setLong(5, version.timestamp.toEpochMilli())
                stmt.setString(6, version.trigger.name)
                stmt.setString(7, dataString)
                stmt.setString(8, metadataString)
                stmt.executeUpdate()
            }
        }
    }

    override suspend fun doLoadVersions(
        playerUuid: UUID,
        group: String?,
        limit: Int,
    ): List<InventoryVersion> = db { conn ->
        val query = if (group != null) schema.selectVersionsByPlayerGroup else schema.selectVersionsByPlayer
        conn.prepareStatement(query).use { stmt ->
            stmt.setString(1, playerUuid.toString())
            if (group != null) {
                stmt.setString(2, group)
                stmt.setInt(3, limit)
            } else {
                stmt.setInt(2, limit)
            }
            stmt.executeQuery().use { rs ->
                buildList { while (rs.next()) resultSetToVersion(rs)?.let { add(it) } }
            }
        }
    }

    override suspend fun doLoadVersion(versionId: String): InventoryVersion? = db { conn ->
        conn.prepareStatement(schema.selectVersionById).use { stmt ->
            stmt.setString(1, versionId)
            stmt.executeQuery().use { rs -> if (rs.next()) resultSetToVersion(rs) else null }
        }
    }

    override suspend fun doDeleteVersion(versionId: String): Boolean = db { conn ->
        conn.prepareStatement(schema.deleteVersionById).use { stmt ->
            stmt.setString(1, versionId)
            stmt.executeUpdate() > 0
        }
    }

    override suspend fun doPruneVersions(olderThan: Instant): Int = db { conn ->
        conn.prepareStatement(schema.deleteVersionsOlderThan).use { stmt ->
            stmt.setLong(1, olderThan.toEpochMilli())
            stmt.executeUpdate()
        }
    }

    private fun resultSetToVersion(rs: ResultSet): InventoryVersion? {
        return try {
            val id = rs.getString("id")
            val playerUuid = UUID.fromString(rs.getString("player_uuid"))
            val group = rs.getString("group_name")
            val gameMode = rs.getString("gamemode")?.let {
                try { GameMode.valueOf(it) } catch (e: IllegalArgumentException) { null }
            }
            val timestamp = Instant.ofEpochMilli(rs.getLong("timestamp"))
            val trigger = try {
                VersionTrigger.valueOf(rs.getString("trigger_type"))
            } catch (e: IllegalArgumentException) {
                Logging.warning("Invalid trigger type in database, defaulting to MANUAL")
                VersionTrigger.MANUAL
            }
            val dataYaml = YamlConfiguration()
            dataYaml.loadFromString(rs.getString("data"))
            val data = PlayerDataSerializer.fromYaml(dataYaml) ?: return null
            val metadata = parseMetadata(rs.getString("metadata") ?: "")

            InventoryVersion.fromStorage(id, playerUuid, group, gameMode, timestamp, trigger, data, metadata)
        } catch (e: Exception) {
            Logging.error("Failed to parse version from result set", e)
            null
        }
    }

    private fun parseMetadata(value: String): Map<String, String> {
        if (value.isEmpty()) return emptyMap()
        return value.split(";")
            .filter { it.contains("=") }
            .associate {
                val parts = it.split("=", limit = 2)
                parts[0] to parts.getOrElse(1) { "" }
            }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Death records
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun doSaveDeathRecord(record: DeathRecord) {
        val dataYaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(record.inventoryData, dataYaml)
        val dataString = dataYaml.saveToString()

        db { conn ->
            conn.prepareStatement(schema.insertDeathRecord).use { stmt ->
                stmt.setString(1, record.id)
                stmt.setString(2, record.playerUuid.toString())
                stmt.setLong(3, record.timestamp.toEpochMilli())
                stmt.setString(4, record.world)
                stmt.setDouble(5, record.x)
                stmt.setDouble(6, record.y)
                stmt.setDouble(7, record.z)
                stmt.setString(8, record.deathCause)
                stmt.setString(9, record.killerName)
                stmt.setString(10, record.killerUuid?.toString())
                stmt.setString(11, record.group)
                stmt.setString(12, record.gameMode.name)
                stmt.setString(13, dataString)
                stmt.executeUpdate()
            }
        }
    }

    override suspend fun doLoadDeathRecords(playerUuid: UUID, limit: Int): List<DeathRecord> = db { conn ->
        conn.prepareStatement(schema.selectDeathsByPlayer).use { stmt ->
            stmt.setString(1, playerUuid.toString())
            stmt.setInt(2, limit)
            stmt.executeQuery().use { rs ->
                buildList { while (rs.next()) resultSetToDeathRecord(rs)?.let { add(it) } }
            }
        }
    }

    override suspend fun doLoadDeathRecord(deathId: String): DeathRecord? = db { conn ->
        conn.prepareStatement(schema.selectDeathById).use { stmt ->
            stmt.setString(1, deathId)
            stmt.executeQuery().use { rs -> if (rs.next()) resultSetToDeathRecord(rs) else null }
        }
    }

    override suspend fun doDeleteDeathRecord(deathId: String): Boolean = db { conn ->
        conn.prepareStatement(schema.deleteDeathById).use { stmt ->
            stmt.setString(1, deathId)
            stmt.executeUpdate() > 0
        }
    }

    override suspend fun doPruneDeathRecords(olderThan: Instant): Int = db { conn ->
        conn.prepareStatement(schema.deleteDeathsOlderThan).use { stmt ->
            stmt.setLong(1, olderThan.toEpochMilli())
            stmt.executeUpdate()
        }
    }

    private fun resultSetToDeathRecord(rs: ResultSet): DeathRecord? {
        return try {
            val dataYaml = YamlConfiguration()
            dataYaml.loadFromString(rs.getString("inventory_data"))
            val inventoryData = PlayerDataSerializer.fromYaml(dataYaml) ?: return null

            DeathRecord.fromStorage(
                rs.getString("id"),
                UUID.fromString(rs.getString("player_uuid")),
                Instant.ofEpochMilli(rs.getLong("timestamp")),
                rs.getString("world"),
                rs.getDouble("x"),
                rs.getDouble("y"),
                rs.getDouble("z"),
                rs.getString("death_cause"),
                rs.getString("killer_name"),
                rs.getString("killer_uuid")?.let { UUID.fromString(it) },
                rs.getString("group_name"),
                GameMode.valueOf(rs.getString("gamemode")),
                inventoryData
            )
        } catch (e: Exception) {
            Logging.error("Failed to parse death record from result set", e)
            null
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Temporary group assignments
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun doSaveTempGroupAssignment(assignment: TemporaryGroupAssignment) {
        db { conn ->
            conn.prepareStatement(schema.upsertTempGroup).use { stmt ->
                stmt.setString(1, assignment.playerUuid.toString())
                stmt.setString(2, assignment.temporaryGroup)
                stmt.setString(3, assignment.originalGroup)
                stmt.setLong(4, assignment.expiresAt.toEpochMilli())
                stmt.setString(5, assignment.assignedBy)
                stmt.setLong(6, assignment.assignedAt.toEpochMilli())
                stmt.setString(7, assignment.reason)
                stmt.executeUpdate()
            }
        }
    }

    override suspend fun doLoadTempGroupAssignment(playerUuid: UUID): TemporaryGroupAssignment? = db { conn ->
        conn.prepareStatement(schema.selectTempGroup).use { stmt ->
            stmt.setString(1, playerUuid.toString())
            stmt.executeQuery().use { rs -> if (rs.next()) resultSetToTempGroupAssignment(rs) else null }
        }
    }

    override suspend fun doLoadAllTempGroupAssignments(): List<TemporaryGroupAssignment> = db { conn ->
        conn.prepareStatement(schema.selectAllTempGroups).use { stmt ->
            stmt.executeQuery().use { rs ->
                buildList { while (rs.next()) resultSetToTempGroupAssignment(rs)?.let { add(it) } }
            }
        }
    }

    override suspend fun doDeleteTempGroupAssignment(playerUuid: UUID) {
        db { conn ->
            conn.prepareStatement(schema.deleteTempGroup).use { stmt ->
                stmt.setString(1, playerUuid.toString())
                stmt.executeUpdate()
            }
        }
    }

    override suspend fun doPruneExpiredTempGroups(): Int = db { conn ->
        conn.prepareStatement(schema.deleteExpiredTempGroups).use { stmt ->
            stmt.setLong(1, Instant.now().toEpochMilli())
            stmt.executeUpdate()
        }
    }

    private fun resultSetToTempGroupAssignment(rs: ResultSet): TemporaryGroupAssignment? {
        return try {
            TemporaryGroupAssignment(
                playerUuid = UUID.fromString(rs.getString("player_uuid")),
                temporaryGroup = rs.getString("temp_group"),
                originalGroup = rs.getString("original_group"),
                expiresAt = Instant.ofEpochMilli(rs.getLong("expires_at")),
                assignedBy = rs.getString("assigned_by"),
                assignedAt = Instant.ofEpochMilli(rs.getLong("assigned_at")),
                reason = rs.getString("reason")
            )
        } catch (e: Exception) {
            Logging.error("Failed to parse temp group assignment from result set", e)
            null
        }
    }

    private companion object {
        /** MySQL's row count for an ON DUPLICATE KEY UPDATE that changed the existing row. */
        const val MYSQL_ROW_UPDATED = 2
    }
}

/** Names the pool's threads and, on PostgreSQL, the connection. */
internal const val POOL_NAME = "Ashlar Inventories"

/** How long a database may take to answer when it is opened. */
private val FIRST_ANSWER: Duration = Duration.ofSeconds(10)
