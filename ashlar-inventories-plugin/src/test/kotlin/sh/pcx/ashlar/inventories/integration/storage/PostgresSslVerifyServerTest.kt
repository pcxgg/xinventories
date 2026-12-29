package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.PooledSqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger

/**
 * `ssl-verify` against a real PostgreSQL server whose certificate is for `localhost` only and issued
 * by a throwaway authority: `verify-full` against Java's authorities (DefaultJavaSSLFactory, the
 * default) refuses it with the plain-words message; with `sslrootcert` naming the authority it
 * connects encrypted; under another name (`127.0.0.1`) it is refused even with the authority; and
 * `ssl-verify: false` (`require`) connects encrypted without the check.
 *
 * Skipped unless `XINV_TEST_SSL_POSTGRES` (`port`, the server on localhost) and `XINV_TEST_SSL_CA`
 * (the authority's PEM file) are set; database `xinv_test`, user `xinv`, password `xinv`.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("ssl-verify against a PostgreSQL server with a self-signed certificate")
class PostgresSslVerifyServerTest {

    @TempDir
    lateinit var tempDir: Path

    private val opened = mutableListOf<PooledSqlStorage>()

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("PostgresSslVerifyServerTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    @AfterEach
    fun close() = runBlocking {
        opened.forEach { it.shutdown() }
        opened.clear()
    }

    private fun ca(): String {
        val ca = System.getenv("XINV_TEST_SSL_CA")
        val port = System.getenv("XINV_TEST_SSL_POSTGRES")
        assumeTrue(!ca.isNullOrBlank() && !port.isNullOrBlank(), "XINV_TEST_SSL_POSTGRES and XINV_TEST_SSL_CA are not set")
        return ca!!
    }

    private fun settings(host: String = "localhost", verify: Boolean = true, properties: String = "") = SqlServerConfig(
        host = host,
        port = System.getenv("XINV_TEST_SSL_POSTGRES")!!.toInt(),
        database = "xinv_test",
        username = "xinv",
        password = "xinv",
        pool = PoolConfig(maximumPoolSize = 2, minimumIdle = 1, connectionTimeout = 5_000),
        useSsl = true,
        sslVerify = verify,
        properties = properties
    )

    private fun driverLoader(): ClassLoader {
        val dependency = SqlServer.POSTGRESQL.driver!!
        val jar = System.getProperty("jdbcDrivers.jars").orEmpty().split(File.pathSeparator)
            .map(::File).first { it.name == dependency.fileName }
        return URLClassLoader(arrayOf(jar.toURI().toURL()), javaClass.classLoader)
    }

    private fun plugin(): XInventories = mockk(relaxed = true) {
        every { this@mockk.plugin } returns this@mockk
        every { this@mockk.dataFolder } returns tempDir.toFile()
    }

    private fun open(config: SqlServerConfig): PooledSqlStorage = runBlocking {
        val prefix = "s" + UUID.randomUUID().toString().replace("-", "").take(8) + "_"
        PooledSqlStorage(plugin(), SqlServer.POSTGRESQL, config, prefix, driverLoader()).also {
            opened.add(it)
            it.initialize()
        }
    }

    /** Whether this session of the storage's own pool is encrypted (pg_stat_ssl). */
    private fun encrypted(storage: PooledSqlStorage): Boolean {
        val pool = PooledSqlStorage::class.java.getDeclaredField("dataSource").apply { isAccessible = true }
            .get(storage) as javax.sql.DataSource
        return pool.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()").use { rs -> rs.next() && rs.getBoolean(1) }
            }
        }
    }

    private fun assertRefused(config: SqlServerConfig) {
        val refused = assertThrows(Exception::class.java) { open(config) }
        val messages = generateSequence<Throwable>(refused) { it.cause }.mapNotNull { it.message }.toList()
        val plain = messages.firstOrNull { "TLS certificate did not verify" in it }
        assertTrue(plain != null, messages.joinToString(" | "))
        assertTrue(plain!!.startsWith("The PostgreSQL server's TLS certificate did not verify"), plain)
        assertTrue("sslrootcert=" in plain && "ssl-verify: false" in plain && "The driver said: " in plain, plain)
        assertTrue(messages.none { "password authentication failed" in it }, messages.toString())
        println("Refusal: $plain")
    }

    @Test
    fun `verify-full against Java's authorities refuses a self-signed certificate`() {
        ca()
        assertEquals("verify-full", Regex("sslmode=([^&]+)").find(SqlServer.POSTGRESQL.jdbcUrl(settings()))!!.groupValues[1])
        assertRefused(settings())
    }

    @Test
    fun `with sslrootcert naming the authority it connects encrypted`() {
        assertTrue(encrypted(open(settings(properties = "sslrootcert=${ca()}"))))
    }

    @Test
    fun `the authority does not cover another name for the server`() {
        assertRefused(settings(host = "127.0.0.1", properties = "sslrootcert=${ca()}"))
    }

    @Test
    fun `ssl-verify false encrypts without the check`() {
        ca()
        assertTrue(encrypted(open(settings(verify = false))))
    }
}
