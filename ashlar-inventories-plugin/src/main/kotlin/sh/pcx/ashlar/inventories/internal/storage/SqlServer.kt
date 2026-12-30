package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.mortar.storage.StorageSettings
import sh.pcx.mortar.storage.StorageType as MortarType

/**
 * A database server reached over the network, opened through Mortar ([toMortar]).
 *
 * @property feature the Mortar feature set with the JDBC driver, or null when the server ships it (MySQL's
 *   Connector/J is in the libraries of Spigot, Paper and Folia)
 */
enum class SqlServer(
    val displayName: String,
    val dialect: SqlDialect,
    val feature: String?
) {
    MYSQL("MySQL", SqlDialect.MYSQL, null),
    MARIADB("MariaDB", SqlDialect.MYSQL, "mariadb"),
    POSTGRESQL("PostgreSQL", SqlDialect.POSTGRESQL, "postgresql");
}

/**
 * [config] as Mortar takes it, with [tablePrefix]. What the owner wrote in `properties` wins over
 * everything Mortar and this plugin set.
 */
internal fun SqlServer.toMortar(config: SqlServerConfig, tablePrefix: String): StorageSettings {
    val own = linkedMapOf<String, String>()
    config.properties.split('&').map { it.trim() }.filter { '=' in it }.forEach { pair ->
        own[pair.substringBefore('=').trim()] = pair.substringAfter('=').trim()
    }
    // 1.3 took a certificate for PostgreSQL as the driver's own property; Mortar sets that property
    // from the trust store, together with what the driver needs to read it.
    val rootCert = if (this == SqlServer.POSTGRESQL && "sslfactory" !in own) own.remove("sslrootcert") else null
    val properties = linkedMapOf<String, String>()
    when (this) {
        SqlServer.MYSQL -> {
            // A caching_sha2_password login over an unencrypted connection needs it (1.0 to 1.3 set it).
            if (!config.useSsl) properties["allowPublicKeyRetrieval"] = "true"
            properties["cachePrepStmts"] = "true"
            properties["useServerPrepStmts"] = "true"
            properties["rewriteBatchedStatements"] = "true"
        }
        SqlServer.MARIADB -> properties["useBulkStmts"] = "true"
        SqlServer.POSTGRESQL -> properties["reWriteBatchedInserts"] = "true"
    }
    // Mortar's 30 s would cut off the copy of a large table (the backup before a rewrite of the
    // items). A read a player waits for does not depend on it: StorageService gives up sooner.
    properties["socketTimeout"] = if (this == SqlServer.POSTGRESQL) "$SOCKET_TIMEOUT_SECONDS" else "${SOCKET_TIMEOUT_SECONDS}000"
    properties.putAll(own)
    return StorageSettings(
        when (this) {
            SqlServer.MYSQL -> MortarType.MYSQL
            SqlServer.MARIADB -> MortarType.MARIADB
            SqlServer.POSTGRESQL -> MortarType.POSTGRESQL
        },
        "", config.host, config.port, config.database, config.username, config.password, config.useSsl, config.sslVerify,
        rootCert ?: config.trustStore, config.trustStorePassword, properties, tablePrefix,
        config.pool.maximumPoolSize, config.pool.connectionTimeout
    )
}

private const val SOCKET_TIMEOUT_SECONDS = 600
