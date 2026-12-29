package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig

/** Builds the backend for a storage type from the storage configuration. */
object StorageFactory {

    fun create(plugin: PluginContext, config: StorageConfig, type: StorageType = config.type): Storage = when (type) {
        StorageType.YAML -> YamlStorage(plugin)
        StorageType.SQLITE -> SqliteStorage(plugin, config.sqlite.file, config.tablePrefix)
        else -> {
            val server = sqlServer(type)!!
            PooledSqlStorage(plugin, server, serverConfig(config, server), config.tablePrefix)
        }
    }

    /** The database server [type] is, or null for the file-based backends. */
    fun sqlServer(type: StorageType): SqlServer? = when (type) {
        StorageType.YAML, StorageType.SQLITE -> null
        StorageType.MYSQL -> SqlServer.MYSQL
        StorageType.MARIADB -> SqlServer.MARIADB
        StorageType.POSTGRESQL -> SqlServer.POSTGRESQL
    }

    /** The connection settings of [server]: MariaDB uses the `mysql` section. */
    fun serverConfig(config: StorageConfig, server: SqlServer): SqlServerConfig = when (server) {
        SqlServer.MYSQL, SqlServer.MARIADB -> config.mysql
        SqlServer.POSTGRESQL -> config.postgresql
    }

    /**
     * Identifies where [type]'s data lives under [config]: two equal keys are the same data, so
     * switching between them is not a backend change.
     */
    fun backendKey(config: StorageConfig, type: StorageType = config.type): Any = when (type) {
        StorageType.YAML -> StorageType.YAML
        StorageType.SQLITE -> Triple(type, config.sqlite, config.tablePrefix)
        else -> Triple(type, serverConfig(config, sqlServer(type)!!), config.tablePrefix)
    }
}
