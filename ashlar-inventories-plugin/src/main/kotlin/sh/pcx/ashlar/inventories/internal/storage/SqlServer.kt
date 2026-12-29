package sh.pcx.ashlar.inventories.internal.storage

import com.zaxxer.hikari.pool.HikariPool
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.mortar.storage.StorageSettings
import java.sql.SQLException
import sh.pcx.mortar.storage.StorageType as MortarType

/**
 * A database server reached over the network. The plugin's own storage goes through Mortar
 * ([toMortar]); [jdbcUrl] is for the single connections of an import ([sh.pcx.ashlar.inventories.internal.import.ImportDatabase]).
 *
 * @property feature the Mortar feature set with the JDBC driver, or null when the server ships it (MySQL's
 *   Connector/J is in the libraries of Spigot, Paper and Folia)
 */
enum class SqlServer(
    val displayName: String,
    val dialect: SqlDialect,
    val driverClass: String,
    val feature: String?
) {
    MYSQL("MySQL", SqlDialect.MYSQL, "com.mysql.cj.jdbc.Driver", null),
    MARIADB("MariaDB", SqlDialect.MYSQL, "org.mariadb.jdbc.Driver", "mariadb"),
    POSTGRESQL("PostgreSQL", SqlDialect.POSTGRESQL, "org.postgresql.Driver", "postgresql");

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
                params["ApplicationName"] = "Ashlar Inventories"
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
