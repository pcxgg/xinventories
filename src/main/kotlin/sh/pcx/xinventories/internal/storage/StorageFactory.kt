package sh.pcx.xinventories.internal.storage

import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.api.model.StorageType
import sh.pcx.xinventories.internal.config.StorageConfig

/** Builds the backend for a storage type from the storage configuration. */
object StorageFactory {

    fun create(plugin: PluginContext, config: StorageConfig, type: StorageType = config.type): Storage = when (type) {
        StorageType.YAML -> YamlStorage(plugin)
        StorageType.SQLITE -> SqliteStorage(plugin, config.sqlite.file, config.tablePrefix)
        StorageType.MYSQL -> MySqlStorage(plugin, config.mysql, config.tablePrefix)
    }

    /**
     * Identifies where [type]'s data lives under [config]: two equal keys are the same data, so
     * switching between them is not a backend change.
     */
    fun backendKey(config: StorageConfig, type: StorageType = config.type): Any = when (type) {
        StorageType.YAML -> StorageType.YAML
        StorageType.SQLITE -> Triple(StorageType.SQLITE, config.sqlite, config.tablePrefix)
        StorageType.MYSQL -> Triple(StorageType.MYSQL, config.mysql, config.tablePrefix)
    }
}
