package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

/**
 * SQLite storage: one file, one connection.
 */
class SqliteStorage(
    plugin: PluginContext,
    private val dbFile: String,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX
) : SqlStorage(plugin, SqlSchema(SqlDialect.SQLITE, tablePrefix)) {

    override val name = "SQLite"

    private var connection: Connection? = null
    private lateinit var databaseFile: File

    // All access goes through the one connection, one call at a time: JDBC connections are not
    // safe for concurrent use, and a batch save turns autocommit off for its transaction, which
    // a concurrent single save would otherwise run inside of (and roll back with).
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    override suspend fun <T> db(block: (Connection) -> T): T = withContext(dispatcher) {
        block(connection ?: throw IllegalStateException("Database not connected"))
    }

    override suspend fun doInitialize() {
        withContext(dispatcher) {
            databaseFile = File(plugin.plugin.dataFolder, dbFile)
            databaseFile.parentFile?.mkdirs()

            Class.forName("org.sqlite.JDBC")
            val conn = DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}")
            connection = conn
            configureConnection(conn)
            createSchema(conn)

            Logging.debug { "SQLite database initialized at ${databaseFile.absolutePath}" }
        }
    }

    override suspend fun doShutdown() {
        withContext(dispatcher) {
            connection?.close()
            connection = null
        }
    }

    /**
     * WAL lets readers (other tools, a backup) work while the plugin writes, and the busy timeout
     * makes a write wait for a lock held elsewhere instead of failing at once with SQLITE_BUSY.
     *
     * Switching the file to WAL does not wait for the busy timeout: when another connection opens
     * the file at the same moment it fails at once with SQLITE_BUSY. It is retried for as long as
     * the busy timeout would have waited.
     */
    private fun configureConnection(conn: Connection) {
        conn.createStatement().use { stmt ->
            stmt.execute("PRAGMA busy_timeout = $BUSY_TIMEOUT_MILLIS")
            val deadline = System.nanoTime() + BUSY_TIMEOUT_MILLIS * 1_000_000L
            while (true) {
                try {
                    stmt.execute("PRAGMA journal_mode = WAL")
                    break
                } catch (e: SQLException) {
                    if (!isBusy(e) || System.nanoTime() > deadline) throw e
                    Thread.sleep(BUSY_RETRY_MILLIS)
                }
            }
        }
    }

    private fun isBusy(e: SQLException): Boolean =
        e.errorCode == SQLITE_BUSY || e.message?.contains("SQLITE_BUSY") == true

    /** A consistent copy of the whole database file (VACUUM INTO works while the file is in use). */
    override suspend fun doBackupPlayerData(stamp: String): String {
        val target = File(backupFolder("item-format", stamp), databaseFile.name)
        db { conn ->
            conn.createStatement().use { it.execute("VACUUM INTO '${target.absolutePath.replace("'", "''")}'") }
        }
        return target.absolutePath
    }

    override suspend fun doGetStorageSize(): Long = withContext(dispatcher) {
        if (databaseFile.exists()) databaseFile.length() else 0L
    }

    override suspend fun doIsHealthy(): Boolean = withContext(dispatcher) {
        try {
            connection?.isValid(5) == true
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val BUSY_TIMEOUT_MILLIS = 5000
        const val BUSY_RETRY_MILLIS = 20L
        const val SQLITE_BUSY = 5
    }
}
