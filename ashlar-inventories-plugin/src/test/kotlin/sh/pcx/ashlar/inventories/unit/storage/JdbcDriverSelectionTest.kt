package sh.pcx.ashlar.inventories.unit.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.JdbcDrivers
import sh.pcx.ashlar.inventories.internal.storage.PooledSqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.nio.file.Path
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverPropertyInfo
import java.sql.SQLException
import java.util.Properties
import java.util.logging.Logger

/**
 * Which JDBC driver MySQL storage uses: the server's own, named explicitly (Spigot, Paper and Folia
 * ship Connector/J but DriverManager does not hand it to a plugin), tried in a fixed order, and a
 * clear error when the server has none.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("JDBC driver selection for MySQL storage")
class JdbcDriverSelectionTest {

    @TempDir
    lateinit var tempDir: Path

    /** A stand-in driver class. */
    class FakeDriver : Driver {
        override fun connect(url: String?, info: Properties?): Connection? = null
        override fun acceptsURL(url: String?) = false
        override fun getPropertyInfo(url: String?, info: Properties?) = emptyArray<DriverPropertyInfo>()
        override fun getMajorVersion() = 1
        override fun getMinorVersion() = 0
        override fun jdbcCompliant() = false
        override fun getParentLogger(): java.util.logging.Logger = Logger.getGlobal()
    }

    /** A class loader that has exactly [classes] (name to class) and nothing else of the drivers. */
    private class OfferingLoader(private val classes: Map<String, Class<*>>) : ClassLoader(null) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> =
            classes[name] ?: throw ClassNotFoundException(name)
    }

    private fun offering(vararg names: String) = OfferingLoader(names.associateWith { FakeDriver::class.java })

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("JdbcDriverSelectionTest"), debug = false)
    }

    @AfterAll
    fun tearDown() {
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("Connector/J 8+ is tried first, then MariaDB's driver, then Connector/J 5")
    fun order() {
        assertEquals(
            listOf("com.mysql.cj.jdbc.Driver", "org.mariadb.jdbc.Driver", "com.mysql.jdbc.Driver"),
            JdbcDrivers.SERVER_MYSQL_DRIVERS
        )
        val all = offering(*JdbcDrivers.SERVER_MYSQL_DRIVERS.toTypedArray())
        assertEquals("com.mysql.cj.jdbc.Driver", JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, all))
        assertEquals(
            "org.mariadb.jdbc.Driver",
            JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, offering("org.mariadb.jdbc.Driver", "com.mysql.jdbc.Driver"))
        )
        assertEquals(
            "com.mysql.jdbc.Driver",
            JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, offering("com.mysql.jdbc.Driver"))
        )
    }

    @Test
    @DisplayName("a class of a driver's name that is not a java.sql.Driver is passed over")
    fun notADriver() {
        val loader = OfferingLoader(
            mapOf("com.mysql.cj.jdbc.Driver" to String::class.java, "com.mysql.jdbc.Driver" to FakeDriver::class.java)
        )
        assertEquals("com.mysql.jdbc.Driver", JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, loader))
    }

    @Test
    @DisplayName("no driver at all: none is found, and the message says what to do")
    fun none() {
        assertNull(JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, offering()))
        val message = JdbcDrivers.noMysqlDriverMessage()
        assertTrue(message.contains("storage.type to mariadb"), message)
        assertTrue(message.contains("/ashinv reload"), message)
        assertTrue(message.contains("protected mode"), message)
    }

    @Test
    @DisplayName("the plugin's own class loader finds the server's Connector/J (on the test class path as on a server)")
    fun pluginLoaderSeesServerDriver() {
        assertEquals(
            "com.mysql.cj.jdbc.Driver",
            JdbcDrivers.findDriver(JdbcDrivers.SERVER_MYSQL_DRIVERS, PooledSqlStorage::class.java.classLoader)
        )
    }

    @Test
    @DisplayName("MySQL storage on a server without a driver fails to connect with that message, not a driver lookup error")
    fun storageWithoutDriver() {
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns tempDir.toFile()
        }
        val config = SqlServerConfig(
            host = "127.0.0.1", port = 1, database = "none", username = "u", password = "p",
            pool = PoolConfig(maximumPoolSize = 1, minimumIdle = 0, connectionTimeout = 1_000)
        )
        val storage = PooledSqlStorage(plugin, SqlServer.MYSQL, config, serverLoader = offering())

        val error = assertThrows<SQLException> { runBlocking { storage.initialize() } }
        assertEquals(JdbcDrivers.noMysqlDriverMessage(), error.message)
    }
}
