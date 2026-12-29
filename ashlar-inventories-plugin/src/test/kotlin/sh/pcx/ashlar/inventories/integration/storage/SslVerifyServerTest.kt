package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.config.MigrationResult
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.PooledSqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * `ssl-verify` against a real MariaDB server whose certificate is for the name `localhost` only and
 * issued by a throwaway authority: verifying (the default) refuses it without that authority, and
 * under another name for the same server (`127.0.0.1`); with the authority named in `properties` it
 * connects encrypted; a config.yml from before 1.3.1 with `use-ssl: true` is migrated to
 * `ssl-verify: false` with the warning, and then connects encrypted without the check. Through
 * MariaDB's driver (loaded as the plugin loads it) and MySQL's Connector/J (as Spigot and Paper
 * ship it).
 *
 * Skipped unless `XINV_TEST_SSL_MARIADB` (`port`, the server on localhost) and `XINV_TEST_SSL_CA`
 * (the authority's PEM file) are set; database `xinv_test`, user `xinv`, password `xinv`.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("ssl-verify against a MariaDB server with a self-signed certificate")
class SslVerifyServerTest {

    @TempDir
    lateinit var tempDir: Path

    private val opened = mutableListOf<PooledSqlStorage>()
    private val logger = Logger.getLogger("SslVerifyServerTest")
    private val warnings = mutableListOf<String>()
    private val handler = object : Handler() {
        override fun publish(record: LogRecord) {
            if (record.level == Level.WARNING) warnings.add(record.message)
        }
        override fun flush() = Unit
        override fun close() = Unit
    }

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        logger.addHandler(handler)
        Logging.init(logger, debug = false)
    }

    @AfterAll
    fun tearDown() {
        logger.removeHandler(handler)
        MockBukkit.unmock()
    }

    @AfterEach
    fun close() = runBlocking {
        opened.forEach { it.shutdown() }
        opened.clear()
    }

    private fun ca(): String {
        val ca = System.getenv("XINV_TEST_SSL_CA")
        val port = System.getenv("XINV_TEST_SSL_MARIADB")
        assumeTrue(!ca.isNullOrBlank() && !port.isNullOrBlank(), "XINV_TEST_SSL_MARIADB and XINV_TEST_SSL_CA are not set")
        return ca!!
    }

    private fun settings(host: String = "localhost", verify: Boolean = true, properties: String = "") = SqlServerConfig(
        host = host,
        port = System.getenv("XINV_TEST_SSL_MARIADB")!!.toInt(),
        database = "xinv_test",
        username = "xinv",
        password = "xinv",
        pool = PoolConfig(maximumPoolSize = 2, minimumIdle = 1, connectionTimeout = 5_000),
        useSsl = true,
        sslVerify = verify,
        properties = properties
    )

    private fun driverLoader(server: SqlServer): ClassLoader? {
        val dependency = server.driver ?: return null
        val jar = System.getProperty("jdbcDrivers.jars").orEmpty().split(File.pathSeparator)
            .map(::File).first { it.name == dependency.fileName }
        return URLClassLoader(arrayOf(jar.toURI().toURL()), javaClass.classLoader)
    }

    private fun plugin(): XInventories = mockk(relaxed = true) {
        every { this@mockk.plugin } returns this@mockk
        every { this@mockk.dataFolder } returns tempDir.toFile()
    }

    private fun open(server: SqlServer, config: SqlServerConfig): PooledSqlStorage = runBlocking {
        val prefix = "s" + UUID.randomUUID().toString().replace("-", "").take(8) + "_"
        PooledSqlStorage(plugin(), server, config, prefix, driverLoader(server)).also {
            opened.add(it)
            it.initialize()
        }
    }

    /** The cipher of a connection from the storage's own pool: the connection is encrypted. */
    private fun cipher(storage: PooledSqlStorage): String {
        val pool = PooledSqlStorage::class.java.getDeclaredField("dataSource").apply { isAccessible = true }
            .get(storage) as javax.sql.DataSource
        return pool.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'").use { rs -> if (rs.next()) rs.getString(2) else "" }
            }
        }
    }

    /** Refused by the certificate or host-name check, not by anything else. */
    private fun assertRefusedByTheCheck(server: SqlServer, config: SqlServerConfig) {
        val refused = assertThrows(Exception::class.java) { open(server, config) }
        val chain = generateSequence<Throwable>(refused) { it.cause }.joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message}" }
        assertTrue(
            listOf("PKIX", "certificat", "Certificate", "hostname", "host name", "No name matching", "No subject alternative")
                .any { it in chain },
            chain
        )
        assertFalse("Access denied" in chain, chain)
        // The console says so in plain words, then the driver's own text.
        val plain = generateSequence<Throwable>(refused) { it.cause }.mapNotNull { it.message }
            .first { "TLS certificate did not verify" in it }
        assertTrue(plain.startsWith("The ${server.displayName} server's TLS certificate did not verify"), plain)
        assertTrue("ssl-verify: false" in plain && "docs.pcx.sh" in plain && "The driver said: " in plain, plain)
        println("Refusal (${server.name}): $plain")
    }

    /** A PKCS12 trust store holding the authority, for Connector/J. */
    private fun trustStore(ca: String): File {
        val cert = File(ca).inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        val file = tempDir.resolve("trust.p12").toFile()
        KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setCertificateEntry("test-ca", cert)
            file.outputStream().use { store(it, "changeit".toCharArray()) }
        }
        return file
    }

    @Test
    fun `MariaDB driver - verifying refuses a certificate Java does not trust`() {
        ca()
        assertRefusedByTheCheck(SqlServer.MARIADB, settings())
    }

    @Test
    fun `MariaDB driver - with the authority in properties it connects encrypted`() {
        val storage = open(SqlServer.MARIADB, settings(properties = "serverSslCert=${ca()}"))
        assertTrue(cipher(storage).isNotBlank())
    }

    @Test
    fun `MariaDB driver - the authority does not cover another name for the server`() {
        assertRefusedByTheCheck(SqlServer.MARIADB, settings(host = "127.0.0.1", properties = "serverSslCert=${ca()}"))
    }

    @Test
    fun `MySQL driver - VERIFY_IDENTITY refuses without, connects with the trust store`() {
        val ca = ca()
        assertRefusedByTheCheck(SqlServer.MYSQL, settings())
        val store = trustStore(ca)
        val props = "trustCertificateKeyStoreUrl=${store.toURI()}&trustCertificateKeyStoreType=PKCS12" +
            "&trustCertificateKeyStorePassword=changeit"
        val storage = open(SqlServer.MYSQL, settings(properties = props))
        assertTrue(cipher(storage).isNotBlank())
    }

    @Test
    fun `an old config with use-ssl true is migrated, warned about, and keeps connecting`() {
        ca()
        val port = System.getenv("XINV_TEST_SSL_MARIADB")!!
        val file = tempDir.resolve("config.yml").toFile()
        file.writeText(
            """
            storage:
              type: mariadb
              mysql:
                host: localhost
                port: $port
                database: xinv_test
                username: xinv
                password: xinv
                use-ssl: true
                properties: ""
            config-version: 3
            """.trimIndent()
        )
        warnings.clear()
        val result = ConfigMigrator(plugin()).migrate(file)
        assertTrue(result is MigrationResult.Success, result.toString())

        val warning = warnings.single { "ssl-verify" in it }
        assertTrue("storage.mysql.ssl-verify was written as false" in warning && "NOT checked" in warning, warning)
        // What the owner sees in the console, once.
        println("Migration warning: $warning")

        val yaml = YamlConfiguration.loadConfiguration(file)
        assertFalse(yaml.getBoolean("storage.mysql.ssl-verify", true))
        val config = settings(verify = yaml.getBoolean("storage.mysql.ssl-verify", true))
        for (server in listOf(SqlServer.MARIADB, SqlServer.MYSQL)) {
            val storage = open(server, config)
            assertTrue(cipher(storage).isNotBlank(), server.name)
        }

        warnings.clear()
        val again = ConfigMigrator(plugin()).migrate(file)
        assertEquals(0, (again as MigrationResult.Success).migrationsApplied)
        assertTrue(warnings.none { "ssl-verify" in it }, warnings.toString())
    }
}
