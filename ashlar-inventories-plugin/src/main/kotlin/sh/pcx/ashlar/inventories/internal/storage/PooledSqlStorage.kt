package sh.pcx.ashlar.inventories.internal.storage

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import com.zaxxer.hikari.pool.HikariPool
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.loader.Dependency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.sql.SQLException

/**
 * A database server reached over the network, through a HikariCP pool.
 *
 * @property driver the JDBC driver to download, or null when the server ships it (MySQL's
 *   Connector/J is in the libraries of Spigot, Paper and Folia; see [JdbcDrivers.SERVER_MYSQL_DRIVERS])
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
     * The JDBC URL for [config]: TLS on or off per `use-ssl`; with `ssl-verify` (the default) the
     * server's certificate is checked against Java's trusted authorities, or the trust store the
     * `properties` name, and its name against the host (MySQL `VERIFY_IDENTITY`, MariaDB and
     * PostgreSQL `verify-full`); with `ssl-verify: false` the connection is encrypted without a
     * check (MySQL `REQUIRED`, MariaDB `trust`, PostgreSQL `require`). Then the user's
     * `properties`, which replace any parameter of the same name.
     */
    fun jdbcUrl(config: SqlServerConfig): String {
        val params = linkedMapOf<String, String>()
        val verify = config.useSsl && config.sslVerify
        when (this) {
            MYSQL -> {
                if (config.useSsl) {
                    params["sslMode"] = if (verify) "VERIFY_IDENTITY" else "REQUIRED"
                } else {
                    params["useSSL"] = "false"
                    // Needed for caching_sha2_password logins over an unencrypted connection.
                    params["allowPublicKeyRetrieval"] = "true"
                }
                params["useUnicode"] = "true"
                params["characterEncoding"] = "UTF-8"
            }
            MARIADB -> params["sslMode"] = when {
                !config.useSsl -> "disable"
                verify -> "verify-full"
                else -> "trust"
            }
            POSTGRESQL -> {
                params["sslmode"] = when {
                    !config.useSsl -> "disable"
                    verify -> "verify-full"
                    else -> "require"
                }
                // Without it the driver checks against ~/.postgresql/root.crt, not Java's authorities.
                if (verify) params["sslfactory"] = POSTGRES_JAVA_TRUST
                params["ApplicationName"] = "xInventories"
            }
        }
        val own = linkedMapOf<String, String>()
        config.properties.split('&').map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
            val key = pair.substringBefore('=').trim()
            if (key.isNotEmpty()) own[key] = pair.substringAfter('=', "").trim()
        }
        // A trust store of the owner's (sslrootcert) is read only by the driver's own factory.
        if (this == POSTGRESQL && "sslrootcert" in own && "sslfactory" !in own) params.remove("sslfactory")
        params.putAll(own)
        val scheme = when (this) {
            MYSQL -> "mysql"
            MARIADB -> "mariadb"
            POSTGRESQL -> "postgresql"
        }
        val query = params.entries.joinToString("&") { (k, v) -> "$k=$v" }
        return "jdbc:$scheme://${config.host}:${config.port}/${config.database}?$query"
    }

    private companion object {
        /** PostgreSQL JDBC's factory that checks certificates against Java's trusted authorities. */
        const val POSTGRES_JAVA_TRUST = "org.postgresql.ssl.DefaultJavaSSLFactory"
    }
}

/** Where the database settings, `ssl-verify` and the trust-store properties are explained. */
const val DATABASE_DOCS = "https://docs.pcx.sh/xinventories/storage-and-networks"

/**
 * When [error] is a connection refused because the server's certificate (or its name) did not
 * verify, on a connection that checks it (`use-ssl` and `ssl-verify` on): an exception that says
 * so in plain words for the console (what failed, that `ssl-verify` and the trust-store
 * properties exist, where the docs are), followed by the driver's own text, with [error] as its
 * cause. Null for every other error.
 */
fun certificateRefusal(server: SqlServer, config: SqlServerConfig, error: Throwable): SQLException? {
    if (!config.useSsl || !config.sslVerify) return null
    val chain = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }.take(MAX_CAUSES).toList()
    val certificate = chain.any { e ->
        e is javax.net.ssl.SSLHandshakeException || e is javax.net.ssl.SSLPeerUnverifiedException ||
            e is java.security.cert.CertificateException || e is java.security.cert.CertPathValidatorException ||
            e is java.security.cert.CertPathBuilderException ||
            CERTIFICATE_WORDS.any { word -> e.message.orEmpty().contains(word, ignoreCase = true) }
    }
    if (!certificate) return null
    // The driver's own words: HikariCP's wrapper ("Failed to initialize pool: ...") repeats them.
    val driver = chain.filterNot { it is HikariPool.PoolInitializationException }.ifEmpty { chain }
        .mapNotNull { it.message?.trim()?.trimEnd('.')?.takeIf(String::isNotEmpty) }.distinct()
        .fold(listOf<String>()) { kept, m -> if (kept.any { m in it }) kept else kept + m }
        .joinToString(": ")
    val trustStore = when (server) {
        SqlServer.MYSQL -> "trustCertificateKeyStoreUrl=file:/path/to/trust.p12 with trustCertificateKeyStoreType and trustCertificateKeyStorePassword"
        SqlServer.MARIADB -> "serverSslCert=/path/to/ca.pem"
        SqlServer.POSTGRESQL -> "sslrootcert=/path/to/ca.pem"
    }
    return SQLException(
        "The ${server.displayName} server's TLS certificate did not verify, so the connection was refused. " +
            "With use-ssl and ssl-verify on, the certificate must be signed by an authority Java trusts and " +
            "be issued for the host '${config.host}'. For a self-signed certificate, name it in the section's " +
            "properties ($trustStore); or set ssl-verify: false to encrypt without the check. See $DATABASE_DOCS. " +
            "The driver said: $driver",
        error
    )
}

private const val MAX_CAUSES = 16

/** Words in a driver's message that mean the certificate or its name was refused. */
private val CERTIFICATE_WORDS = listOf("certificate", "trust anchor", "PKIX", "could not be verified", "identity verification")

/**
 * MySQL, MariaDB or PostgreSQL storage with HikariCP connection pooling.
 *
 * @param driverLoader the class loader holding [SqlServer.driver]'s classes; looked up (and the jar
 *   downloaded) through [JdbcDrivers] when null
 * @param serverLoader the class loader that sees the server's libraries, where a driver the server
 *   ships ([SqlServer.MYSQL]) is looked for
 */
class PooledSqlStorage(
    plugin: PluginContext,
    val server: SqlServer,
    private val config: SqlServerConfig,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX,
    private val driverLoader: ClassLoader? = null,
    private val serverLoader: ClassLoader = PooledSqlStorage::class.java.classLoader
) : SqlStorage(plugin, SqlSchema(server.dialect, tablePrefix)) {

    override val name = server.displayName

    private var dataSource: HikariDataSource? = null

    override suspend fun <T> db(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        val source = dataSource ?: error("Database not connected")
        source.connection.use(block)
    }

    override suspend fun doInitialize() {
        withContext(Dispatchers.IO) {
            val downloaded = driverLoader ?: server.driver?.let { driver ->
                JdbcDrivers.classLoader(
                    driver,
                    plugin.plugin.dataFolder.toPath().resolve("libraries"),
                    plugin.plugin.logger
                )
            }
            // A downloaded driver is in its own class loader; MySQL's is the server's, found through
            // the plugin's class loader (whose parent sees the server's libraries). Either way the
            // class is named to HikariCP: DriverManager does not offer the server's driver to a
            // plugin ("Failed to get driver instance").
            val loader = downloaded ?: serverLoader
            val driverClass = if (downloaded != null) {
                server.driverClass
            } else {
                JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, loader)
                    ?: throw SQLException(JdbcDrivers.noMysqlDriverMessage())
            }
            // MariaDB's driver (a server that ships it instead of MySQL's) takes its own URL and settings.
            val protocol = if (driverClass == JdbcDrivers.MARIADB_DRIVER) SqlServer.MARIADB else server
            Logging.debug { "${server.displayName}: JDBC driver $driverClass" }

            val hikariConfig = HikariConfig().apply {
                jdbcUrl = protocol.jdbcUrl(config)
                username = config.username
                password = config.password

                maximumPoolSize = config.pool.maximumPoolSize
                minimumIdle = config.pool.minimumIdle
                connectionTimeout = config.pool.connectionTimeout
                idleTimeout = config.pool.idleTimeout
                maxLifetime = config.pool.maxLifetime

                poolName = "xInventories-${server.displayName}"
                driverProperties(protocol).forEach { (key, value) -> addDataSourceProperty(key, value) }
            }

            try {
                dataSource = JdbcDrivers.withContextClassLoader(loader) {
                    hikariConfig.driverClassName = driverClass
                    HikariDataSource(hikariConfig)
                }
                dataSource!!.connection.use { conn -> createSchema(conn) }
            } catch (e: Exception) {
                // Not connected: close the pool, or every reconnect attempt would leave one open.
                dataSource?.close()
                dataSource = null
                throw certificateRefusal(protocol, config, e) ?: e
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

    // The health check waits for a connection at most HEALTH_CHECK_TIMEOUT_SECONDS, not the pool's
    // connection-timeout (30 s in the bundled config): a database that went away is noticed in
    // seconds, and StorageService then stops holding the reads that wait for it.
    override suspend fun doIsHealthy(): Boolean = try {
        withContext(Dispatchers.IO) {
            val source = dataSource ?: error("Database not connected")
            val timeoutMillis = HEALTH_CHECK_TIMEOUT_SECONDS * 1000L
            val connection = (source.hikariPoolMXBean as? HikariPool)?.getConnection(timeoutMillis) ?: source.connection
            connection.use { conn -> conn.isValid(HEALTH_CHECK_TIMEOUT_SECONDS) }
        }
    } catch (e: Exception) {
        Logging.debug { "${server.displayName} health check failed: ${e.message}" }
        false
    }

    companion object {
        /** Room for Floodgate names (a prefix plus a Bedrock gamertag) and other long names. */
        const val PLAYER_NAME_LENGTH = SchemaMigrator.PLAYER_NAME_LENGTH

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
