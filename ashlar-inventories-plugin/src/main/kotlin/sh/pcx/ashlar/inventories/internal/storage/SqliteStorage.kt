package sh.pcx.ashlar.inventories.internal.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.mortar.storage.StorageSettings
import java.io.File

/** SQLite storage: one file, one connection (Mortar opens it in WAL mode with a busy timeout). */
class SqliteStorage(
    plugin: PluginContext,
    private val dbFile: String,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX
) : SqlStorage(plugin, SqlSchema(SqlDialect.SQLITE, tablePrefix)) {

    override val name = "SQLite"

    private val databaseFile: File get() = File(plugin.plugin.dataFolder, dbFile)

    // One call at a time: waiting for the one connection would otherwise hold a thread per call.
    @OptIn(ExperimentalCoroutinesApi::class)
    override val dispatcher = Dispatchers.IO.limitedParallelism(1)

    // The whole path: Mortar takes "/x.db" as absolute, 1.3 looked for it in the plugin's folder.
    override fun settings(): StorageSettings = StorageSettings.sqlite(databaseFile.absolutePath, schema.prefix)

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

    override suspend fun doIsHealthy(): Boolean = try {
        db { it.isValid(HEALTH_CHECK_SECONDS) }
    } catch (e: Exception) {
        false
    }

    private companion object {
        const val HEALTH_CHECK_SECONDS = 5
    }
}
