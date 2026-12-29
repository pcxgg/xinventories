package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Storage backend for confiscated items.
 * Items are stored here when they violate restrictions with MOVE_TO_VAULT action.
 * Players can later retrieve their confiscated items through a GUI or command.
 */
class ConfiscationStorage(private val plugin: PluginContext) {

    private var connection: Connection? = null
    private val dbFile: File = File(plugin.plugin.dataFolder, "data/confiscations.db")

    /**
     * Initializes the confiscation storage.
     */
    suspend fun initialize() {
        try {
            // Ensure data directory exists
            dbFile.parentFile?.mkdirs()

            // Initialize SQLite connection
            Class.forName("org.sqlite.JDBC")
            connection = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")

            // Create table
            connection?.createStatement()?.use { stmt ->
                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS xinv_confiscations (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_uuid TEXT NOT NULL,
                        item_data TEXT NOT NULL,
                        item_type TEXT NOT NULL,
                        item_name TEXT NOT NULL,
                        amount INTEGER NOT NULL,
                        confiscated_at INTEGER NOT NULL,
                        reason TEXT NOT NULL,
                        group_name TEXT NOT NULL,
                        world_name TEXT
                    )
                """.trimIndent())

                // Added in 2.0.0. A pending row is not in the vault yet (see ConfiscationVault); a server
                // running 1.x on this file stores and reads its rows as before.
                val columns = stmt.executeQuery("PRAGMA table_info(xinv_confiscations)").use { rs ->
                    generateSequence { if (rs.next()) rs.getString("name") else null }.toList()
                }
                if ("pending" !in columns) {
                    stmt.execute("ALTER TABLE xinv_confiscations ADD COLUMN pending INTEGER NOT NULL DEFAULT 0")
                }

                // Create indexes
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_confiscations_player ON xinv_confiscations(player_uuid)")
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_confiscations_timestamp ON xinv_confiscations(confiscated_at)")
            }

            Logging.debug { "ConfiscationStorage initialized at ${dbFile.absolutePath}" }
        } catch (e: Exception) {
            Logging.error("Failed to initialize ConfiscationStorage", e)
            throw e
        }
    }

    /**
     * Shuts down the confiscation storage.
     */
    suspend fun shutdown() {
        try {
            connection?.close()
            connection = null
            Logging.debug { "ConfiscationStorage shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down ConfiscationStorage", e)
        }
    }

    /**
     * Stores [items] as pending, all or none, and returns their ids; null when they could not be
     * stored. Blocks until they are in the file.
     */
    fun storePending(items: List<ConfiscatedItem>): List<Long>? = change("store confiscated items") { conn ->
        val sql = """
            INSERT INTO xinv_confiscations
            (player_uuid, item_data, item_type, item_name, amount, confiscated_at, reason, group_name, world_name, pending)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
        """.trimIndent()
        conn.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS).use { stmt ->
            items.map { item ->
                stmt.setString(1, item.playerUuid.toString())
                stmt.setString(2, item.itemData)
                stmt.setString(3, item.itemType)
                stmt.setString(4, item.itemName)
                stmt.setInt(5, item.amount)
                stmt.setLong(6, item.confiscatedAt.toEpochMilli())
                stmt.setString(7, item.reason)
                stmt.setString(8, item.groupName)
                stmt.setString(9, item.worldName)
                stmt.executeUpdate()
                stmt.generatedKeys.use { rs -> check(rs.next()) { "no id for a stored item" }; rs.getLong(1) }
            }
        }
    }

    /** The pending rows [ids] count from now on. False when that could not be written. */
    fun confirm(ids: Collection<Long>): Boolean = each("confirm confiscated items", ids, "UPDATE xinv_confiscations SET pending = 0 WHERE id = ?")

    /** Removes those of [ids] that are still pending. False when that could not be written. */
    fun deletePending(ids: Collection<Long>): Boolean =
        each("remove unfinished confiscations", ids, "DELETE FROM xinv_confiscations WHERE id = ? AND pending = 1")

    /** Removes [ids] (claimed). False when that could not be written; an id that is gone already is fine. */
    fun deleteItems(ids: Collection<Long>): Boolean = each("remove claimed items", ids, "DELETE FROM xinv_confiscations WHERE id = ?")

    /** The ids of [uuid]'s pending rows; null when they cannot be read. */
    fun pendingOf(uuid: UUID): Set<Long>? = synchronized(this) {
        try {
            connection?.prepareStatement("SELECT id FROM xinv_confiscations WHERE player_uuid = ? AND pending = 1")?.use { stmt ->
                stmt.setString(1, uuid.toString())
                stmt.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getLong(1) else null }.toSet() }
            }
        } catch (e: Exception) {
            Logging.error("Failed to read unfinished confiscations of $uuid", e)
            null
        }
    }

    private fun each(what: String, ids: Collection<Long>, sql: String): Boolean = ids.isEmpty() || change(what) { conn ->
        conn.prepareStatement(sql).use { stmt ->
            ids.forEach {
                stmt.setLong(1, it)
                stmt.executeUpdate()
            }
        }
    } != null

    /** Runs [block] as one transaction; null when it failed and nothing of it was kept. */
    private fun <T : Any> change(what: String, block: (Connection) -> T): T? = synchronized(this) {
        val conn = connection ?: return null
        try {
            conn.autoCommit = false
            block(conn).also { conn.commit() }
        } catch (e: Exception) {
            Logging.error("Failed to $what", e)
            runCatching { conn.rollback() }
            null
        } finally {
            runCatching { conn.autoCommit = true }
        }
    }

    /**
     * Gets all confiscated items for a player.
     */
    @Synchronized
    fun getItemsForPlayer(uuid: UUID, limit: Int = 100): List<ConfiscatedItem> {
        val conn = connection ?: return emptyList()

        try {
            val sql = """
                SELECT * FROM xinv_confiscations
                WHERE player_uuid = ? AND pending = 0
                ORDER BY confiscated_at DESC
                LIMIT ?
            """.trimIndent()

            conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, uuid.toString())
                stmt.setInt(2, limit)
                return resultSetToItems(stmt.executeQuery())
            }
        } catch (e: Exception) {
            Logging.error("Failed to get confiscated items for player $uuid", e)
            return emptyList()
        }
    }

    /**
     * Gets a specific confiscated item by ID.
     */
    @Synchronized
    fun getItemById(id: Long): ConfiscatedItem? {
        val conn = connection ?: return null

        try {
            val sql = "SELECT * FROM xinv_confiscations WHERE id = ? AND pending = 0"

            conn.prepareStatement(sql).use { stmt ->
                stmt.setLong(1, id)
                val results = resultSetToItems(stmt.executeQuery())
                return results.firstOrNull()
            }
        } catch (e: Exception) {
            Logging.error("Failed to get confiscated item $id", e)
            return null
        }
    }

    /**
     * Deletes a confiscated item (when player claims it).
     */
    @Synchronized
    fun deleteItem(id: Long): Boolean {
        val conn = connection ?: return false

        try {
            conn.prepareStatement("DELETE FROM xinv_confiscations WHERE id = ?").use { stmt ->
                stmt.setLong(1, id)
                return stmt.executeUpdate() > 0
            }
        } catch (e: Exception) {
            Logging.error("Failed to delete confiscated item $id", e)
            return false
        }
    }

    /**
     * Deletes all confiscated items for a player.
     */
    @Synchronized
    fun deleteAllForPlayer(uuid: UUID): Int {
        val conn = connection ?: return 0

        try {
            conn.prepareStatement("DELETE FROM xinv_confiscations WHERE player_uuid = ? AND pending = 0").use { stmt ->
                stmt.setString(1, uuid.toString())
                return stmt.executeUpdate()
            }
        } catch (e: Exception) {
            Logging.error("Failed to delete confiscated items for player $uuid", e)
            return 0
        }
    }

    /**
     * Gets the count of confiscated items for a player.
     */
    @Synchronized
    fun getCountForPlayer(uuid: UUID): Int {
        val conn = connection ?: return 0

        try {
            conn.prepareStatement("SELECT COUNT(*) FROM xinv_confiscations WHERE player_uuid = ? AND pending = 0").use { stmt ->
                stmt.setString(1, uuid.toString())
                val rs = stmt.executeQuery()
                return if (rs.next()) rs.getInt(1) else 0
            }
        } catch (e: Exception) {
            Logging.error("Failed to get confiscation count for player $uuid", e)
            return 0
        }
    }

    /**
     * Cleans up confiscated items older than the specified number of days.
     */
    @Synchronized
    fun cleanup(retentionDays: Int): Int {
        val conn = connection ?: return 0

        try {
            val cutoff = Instant.now().minus(retentionDays.toLong(), ChronoUnit.DAYS)

            conn.prepareStatement("DELETE FROM xinv_confiscations WHERE confiscated_at < ? AND pending = 0").use { stmt ->
                stmt.setLong(1, cutoff.toEpochMilli())
                val deleted = stmt.executeUpdate()

                if (deleted > 0) {
                    Logging.info("Cleaned up $deleted confiscated items older than $retentionDays days")
                }

                return deleted
            }
        } catch (e: Exception) {
            Logging.error("Failed to cleanup confiscated items", e)
            return 0
        }
    }

    /**
     * Gets total count of confiscated items.
     */
    @Synchronized
    fun getTotalCount(): Int {
        val conn = connection ?: return 0

        try {
            conn.createStatement().use { stmt ->
                val rs = stmt.executeQuery("SELECT COUNT(*) FROM xinv_confiscations WHERE pending = 0")
                return if (rs.next()) rs.getInt(1) else 0
            }
        } catch (e: Exception) {
            Logging.error("Failed to get total confiscation count", e)
            return 0
        }
    }

    private fun resultSetToItems(rs: java.sql.ResultSet): List<ConfiscatedItem> {
        val items = mutableListOf<ConfiscatedItem>()

        while (rs.next()) {
            items.add(ConfiscatedItem(
                id = rs.getLong("id"),
                playerUuid = UUID.fromString(rs.getString("player_uuid")),
                itemData = rs.getString("item_data"),
                itemType = rs.getString("item_type"),
                itemName = rs.getString("item_name"),
                amount = rs.getInt("amount"),
                confiscatedAt = Instant.ofEpochMilli(rs.getLong("confiscated_at")),
                reason = rs.getString("reason"),
                groupName = rs.getString("group_name"),
                worldName = rs.getString("world_name")
            ))
        }

        return items
    }
}
