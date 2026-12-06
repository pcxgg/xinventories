package sh.pcx.xinventories.internal.storage

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.config.SqlServerConfig
import sh.pcx.xinventories.internal.storage.query.SqlDialect
import sh.pcx.xinventories.internal.storage.query.SqlSchema
import sh.pcx.xinventories.internal.util.Logging
import sh.pcx.xinventories.loader.Dependency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection

/**
 * A database server reached over the network, through a HikariCP pool.
 *
 * @property driver the JDBC driver to download, or null when the server ships it (MySQL's
 *   Connector/J is part of Spigot and Paper)
 */
enum class SqlServer(
    val displayName: String,
    val dialect: SqlDialect,
    val driverClass: String,
    val driver: Dependency?
) {
    MYSQL("MySQL", SqlDialect.MYSQL, "com.mysql.cj.jdbc.Driver", null),
    MARIADB("MariaDB", SqlDialect.MYSQL, "org.mariadb.jdbc.Driver", Dependency.MARIADB_JDBC),
    POSTGRESQL("PostgreSQL", SqlDialect.POSTGRESQL, "org.postgresql.Driver", Dependency.POSTGRESQL_JDBC);

    /**
     * The JDBC URL for [config]: TLS on or off per `use-ssl` (encrypted without a certificate
     * check, as each driver's "required" mode), then the user's `properties`, which replace any
     * parameter of the same name.
     */
    fun jdbcUrl(config: SqlServerConfig): String {
        val params = linkedMapOf<String, String>()
        when (this) {
            MYSQL -> {
                if (config.useSsl) {
                    params["sslMode"] = "REQUIRED"
                } else {
                    params["useSSL"] = "false"
                    // Needed for caching_sha2_password logins over an unencrypted connection.
                    params["allowPublicKeyRetrieval"] = "true"
                }
                params["useUnicode"] = "true"
                params["characterEncoding"] = "UTF-8"
            }
            MARIADB -> params["sslMode"] = if (config.useSsl) "trust" else "disable"
            POSTGRESQL -> {
                params["sslmode"] = if (config.useSsl) "require" else "disable"
                params["ApplicationName"] = "xInventories"
            }
        }
        config.properties.split('&').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
            val key = pair.substringBefore('=').trim()
            if (key.isNotEmpty()) params[key] = pair.substringAfter('=', "").trim()
        }
        val scheme = when (this) {
            MYSQL -> "mysql"
            MARIADB -> "mariadb"
            POSTGRESQL -> "postgresql"
        }
        val query = params.entries.joinToString("&") { (k, v) -> "$k=$v" }
        return "jdbc:$scheme://${config.host}:${config.port}/${config.database}?$query"
    }
}

/**
 * MySQL, MariaDB or PostgreSQL storage with HikariCP connection pooling.
 *
 * @param driverLoader the class loader holding [SqlServer.driver]'s classes; looked up (and the jar
 *   downloaded) through [JdbcDrivers] when null
 */
class PooledSqlStorage(
    plugin: PluginContext,
    val server: SqlServer,
    private val config: SqlServerConfig,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX,
    private val driverLoader: ClassLoader? = null
) : SqlStorage(plugin, SqlSchema(server.dialect, tablePrefix)) {

    override val name = server.displayName

    private var dataSource: HikariDataSource? = null

    override suspend fun <T> db(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        val source = dataSource ?: error("Database not connected")
        source.connection.use(block)
    }

    override suspend fun doInitialize() {
        withContext(Dispatchers.IO) {
            val loader = driverLoader ?: server.driver?.let { driver ->
                JdbcDrivers.classLoader(
                    driver,
                    plugin.plugin.dataFolder.toPath().resolve("libraries"),
                    plugin.plugin.logger
                )
            }

            val hikariConfig = HikariConfig().apply {
                jdbcUrl = server.jdbcUrl(config)
                username = config.username
                password = config.password

                maximumPoolSize = config.pool.maximumPoolSize
                minimumIdle = config.pool.minimumIdle
                connectionTimeout = config.pool.connectionTimeout
                idleTimeout = config.pool.idleTimeout
                maxLifetime = config.pool.maxLifetime

                poolName = "xInventories-${server.displayName}"
                driverProperties(server).forEach { (key, value) -> addDataSourceProperty(key, value) }
            }

            dataSource = JdbcDrivers.withContextClassLoader(loader) {
                // A downloaded driver is named explicitly: it is not registered where
                // DriverManager (used for the server's own MySQL driver) would find it.
                if (loader != null) hikariConfig.driverClassName = server.driverClass
                HikariDataSource(hikariConfig)
            }

            dataSource!!.connection.use { conn ->
                createSchema(conn)
                if (server.dialect == SqlDialect.MYSQL) widenPlayerNameIfNeeded(conn)
            }

            Logging.debug { "${server.displayName} connection pool initialized" }
        }
    }

    override suspend fun doShutdown() {
        withContext(Dispatchers.IO) {
            dataSource?.close()
            dataSource = null
        }
    }

    /** Widens player_name from VARCHAR(16) (before 1.2.2), which rejected Floodgate (Bedrock) names. */
    private fun widenPlayerNameIfNeeded(conn: Connection) {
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

    /** A copy of the player data table next to it: `<prefix>player_data_bak_<stamp>`. */
    override suspend fun doBackupPlayerData(stamp: String): String {
        val target = "${schema.playerData}_bak_$stamp"
        db { conn -> conn.createStatement().use { stmt -> schema.copyPlayerData(target).forEach { stmt.execute(it) } } }
        return "table $target"
    }

    override suspend fun doGetStorageSize(): Long = db { conn ->
        val query = if (server.dialect == SqlDialect.POSTGRESQL) {
            "SELECT pg_total_relation_size(CAST(? AS regclass)) AS size"
        } else {
            "SELECT data_length + index_length AS size FROM information_schema.tables " +
                "WHERE table_schema = DATABASE() AND table_name = ?"
        }
        conn.prepareStatement(query).use { stmt ->
            stmt.setString(1, schema.playerData)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getLong("size") else -1L }
        }
    }

    override suspend fun doIsHealthy(): Boolean = try {
        db { conn -> conn.isValid(HEALTH_CHECK_TIMEOUT_SECONDS) }
    } catch (e: Exception) {
        Logging.debug { "${server.displayName} health check failed: ${e.message}" }
        false
    }

    companion object {
        /** Room for Floodgate names (a prefix plus a Bedrock gamertag) and other long names. */
        const val PLAYER_NAME_LENGTH = 64

        private const val HEALTH_CHECK_TIMEOUT_SECONDS = 5

        /** Driver tuning, per driver: each takes its own property names. */
        private fun driverProperties(server: SqlServer): Map<String, String> = when (server) {
            SqlServer.MYSQL -> mapOf(
                "cachePrepStmts" to "true",
                "prepStmtCacheSize" to "250",
                "prepStmtCacheSqlLimit" to "2048",
                "useServerPrepStmts" to "true",
                "useLocalSessionState" to "true",
                "rewriteBatchedStatements" to "true",
                "cacheResultSetMetadata" to "true",
                "cacheServerConfiguration" to "true",
                "elideSetAutoCommits" to "true",
                "maintainTimeStats" to "false"
            )
            SqlServer.MARIADB -> mapOf("useBulkStmts" to "true")
            SqlServer.POSTGRESQL -> mapOf("reWriteBatchedInserts" to "true")
        }
    }
}
