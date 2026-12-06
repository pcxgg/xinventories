package sh.pcx.xinventories.internal.storage

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.config.MysqlConfig
import sh.pcx.xinventories.internal.storage.query.SqlDialect
import sh.pcx.xinventories.internal.storage.query.SqlSchema
import sh.pcx.xinventories.internal.util.Logging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection

/**
 * MySQL storage implementation with HikariCP connection pooling.
 */
class MySqlStorage(
    plugin: PluginContext,
    private val config: MysqlConfig,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX
) : SqlStorage(plugin, SqlSchema(SqlDialect.MYSQL, tablePrefix)) {

    override val name = "MySQL"

    private var dataSource: HikariDataSource? = null

    override suspend fun <T> db(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        val source = dataSource ?: throw IllegalStateException("Database not connected")
        source.connection.use(block)
    }

    override suspend fun doInitialize() {
        withContext(Dispatchers.IO) {
            val hikariConfig = HikariConfig().apply {
                jdbcUrl = jdbcUrl(config)
                username = config.username
                password = config.password

                maximumPoolSize = config.pool.maximumPoolSize
                minimumIdle = config.pool.minimumIdle
                connectionTimeout = config.pool.connectionTimeout
                idleTimeout = config.pool.idleTimeout
                maxLifetime = config.pool.maxLifetime

                poolName = "xInventories-MySQL"

                // Performance settings
                addDataSourceProperty("cachePrepStmts", "true")
                addDataSourceProperty("prepStmtCacheSize", "250")
                addDataSourceProperty("prepStmtCacheSqlLimit", "2048")
                addDataSourceProperty("useServerPrepStmts", "true")
                addDataSourceProperty("useLocalSessionState", "true")
                addDataSourceProperty("rewriteBatchedStatements", "true")
                addDataSourceProperty("cacheResultSetMetadata", "true")
                addDataSourceProperty("cacheServerConfiguration", "true")
                addDataSourceProperty("elideSetAutoCommits", "true")
                addDataSourceProperty("maintainTimeStats", "false")
            }

            dataSource = HikariDataSource(hikariConfig)

            dataSource!!.connection.use { conn ->
                createSchema(conn)
                widenPlayerNameIfNeeded(conn)
            }

            Logging.debug { "MySQL connection pool initialized" }
        }
    }

    companion object {
        /**
         * The JDBC URL for [config]: TLS on or off per `use-ssl`, then the user's `properties`,
         * which replace any parameter of the same name.
         */
        fun jdbcUrl(config: MysqlConfig): String {
            val params = linkedMapOf<String, String>()
            if (config.useSsl) {
                params["sslMode"] = "REQUIRED"
            } else {
                params["useSSL"] = "false"
                // Needed for caching_sha2_password logins over an unencrypted connection.
                params["allowPublicKeyRetrieval"] = "true"
            }
            params["useUnicode"] = "true"
            params["characterEncoding"] = "UTF-8"
            config.properties.split('&').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
                val key = pair.substringBefore('=').trim()
                if (key.isNotEmpty()) params[key] = pair.substringAfter('=', "").trim()
            }
            val query = params.entries.joinToString("&") { (k, v) -> "$k=$v" }
            return "jdbc:mysql://${config.host}:${config.port}/${config.database}?$query"
        }

        /** Room for Floodgate names (a prefix plus a Bedrock gamertag) and other long names. */
        const val PLAYER_NAME_LENGTH = 64
    }

    override suspend fun doShutdown() {
        withContext(Dispatchers.IO) {
            dataSource?.close()
            dataSource = null
        }
    }

    /** Widens player_name from VARCHAR(16), which rejected Floodgate (Bedrock) names. */
    private fun widenPlayerNameIfNeeded(conn: Connection) {
        val size = conn.metaData.getColumns(conn.catalog, null, schema.playerData, "player_name").use { rs ->
            if (rs.next()) rs.getInt("COLUMN_SIZE") else return
        }
        if (size >= PLAYER_NAME_LENGTH) return

        Logging.info("Running database migration: widening player_name to $PLAYER_NAME_LENGTH characters...")
        conn.createStatement().use { stmt ->
            stmt.execute("ALTER TABLE ${schema.playerData} MODIFY COLUMN player_name VARCHAR($PLAYER_NAME_LENGTH) NOT NULL")
        }
    }

    override suspend fun doGetStorageSize(): Long = db { conn ->
        conn.prepareStatement(
            "SELECT data_length + index_length AS size FROM information_schema.tables " +
                "WHERE table_schema = DATABASE() AND table_name = ?"
        ).use { stmt ->
            stmt.setString(1, schema.playerData)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getLong("size") else -1L }
        }
    }

    override suspend fun doIsHealthy(): Boolean = try {
        db { conn -> conn.isValid(5) }
    } catch (e: Exception) {
        false
    }
}
