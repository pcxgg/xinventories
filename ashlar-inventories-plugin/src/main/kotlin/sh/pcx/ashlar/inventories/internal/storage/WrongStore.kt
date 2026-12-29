package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import java.io.File
import java.sql.DriverManager
import java.sql.SQLException

/** The configured storage is empty while the players' inventories are known to be somewhere else. */
class WrongStoreException(message: String) : IllegalStateException(message)

/**
 * Notices that the storage that was opened is not the one that holds the players' inventories: a
 * `storage.type`, database, prefix or path changed by hand or by a mistake in an upgrade. Everyone
 * would be given an empty inventory, and the next save would make that permanent.
 */
internal object WrongStore {

    /** Where [config]'s data is, for messages and for remembering it. Never a password or user name. */
    fun describe(config: StorageConfig): String = when (config.type) {
        StorageType.YAML -> "YAML files"
        StorageType.SQLITE -> "SQLite file ${config.sqlite.file}, prefix ${config.tablePrefix}"
        else -> {
            val server = StorageFactory.sqlServer(config.type)!!
            val at = StorageFactory.serverConfig(config, server)
            // MariaDB's and MySQL's drivers open the same database.
            val kind = if (server == SqlServer.POSTGRESQL) "PostgreSQL" else "MySQL/MariaDB"
            "$kind database ${at.database} on ${at.host}:${at.port}, prefix ${config.tablePrefix}"
        }
    }

    /**
     * For an empty storage at [config]: why it is not the right one, or null when nothing says so.
     *
     * @param remembered where the last run had its records ([describe]), null when unknown
     */
    fun reason(folder: File, config: StorageConfig, remembered: String?): String? {
        val now = describe(config)
        if (config.type != StorageType.YAML && hasYamlRecords(folder)) {
            return "the $now holds no inventories, but data/players does. Set storage.type back to yaml and use " +
                "'/ashinv convert yaml ${config.type.name.lowercase()}', or move data/players away to start empty"
        }
        if (config.type != StorageType.SQLITE && hasSqliteRecords(folder, config)) {
            return "the $now holds no inventories, but the SQLite file ${config.sqlite.file} does. Set storage.type back to " +
                "sqlite and use '/ashinv convert sqlite ${config.type.name.lowercase()}', or move that file away to start empty"
        }
        if (remembered != null && remembered != now) {
            return "the $now holds no inventories, and the last run had them in the $remembered. Correct the storage " +
                "settings, or delete last-run.yml to start empty"
        }
        return null
    }

    private fun hasYamlRecords(folder: File): Boolean = File(folder, "data/players").listFiles().orEmpty()
        .any { player -> player.isDirectory && player.listFiles().orEmpty().any { it.extension == "yml" } }

    private fun hasSqliteRecords(folder: File, config: StorageConfig): Boolean {
        val file = File(folder, config.sqlite.file)
        if (!file.isFile || file.length() == 0L) return false
        return try {
            DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT 1 FROM ${config.tablePrefix}player_data LIMIT 1").use { it.next() }
                }
            }
        } catch (e: SQLException) {
            false // Not this plugin's file, or without its table: no inventories in it.
        }
    }
}
