package sh.pcx.ashlar.inventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import sh.pcx.ashlar.inventories.internal.storage.JdbcDrivers
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.loader.Dependency
import sh.pcx.ashlar.inventories.loader.DependencyManager
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Driver
import java.util.logging.Logger

/**
 * The downloadable JDBC drivers, against the jars Gradle resolved for the same coordinates
 * (system property `jdbcDrivers.jars`, see build.gradle). No network: the jar is put in the
 * libraries folder first, where the plugin would have downloaded it.
 */
@DisplayName("JDBC driver download and loading")
class JdbcDriversTest {

    @TempDir
    lateinit var librariesDir: Path

    private val logger = Logger.getLogger("JdbcDriversTest")

    private fun resolvedJar(dependency: Dependency): File {
        val jars = System.getProperty("jdbcDrivers.jars").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
        return jars.map(::File).firstOrNull { it.name == dependency.fileName }
            ?: error("${dependency.fileName} is not among the jars Gradle resolved: $jars (build.gradle jdbcDriverJars)")
    }

    @ParameterizedTest
    @EnumSource(Dependency::class, names = ["MARIADB_JDBC", "POSTGRESQL_JDBC"])
    @DisplayName("the recorded checksum is the jar's")
    fun checksum(dependency: Dependency) {
        assertTrue(dependency in Dependency.JDBC_DRIVERS)
        val actual = DependencyManager(librariesDir, logger).calculateChecksum(resolvedJar(dependency).toPath())
        assertEquals(dependency.sha256, actual, "Dependency.${dependency.name} checksum")
    }

    @Test
    @DisplayName("every downloaded driver is a known dependency, and MySQL's is the server's")
    fun driverDependencies() {
        assertEquals(null, SqlServer.MYSQL.driver)
        assertEquals(Dependency.MARIADB_JDBC, SqlServer.MARIADB.driver)
        assertEquals(Dependency.POSTGRESQL_JDBC, SqlServer.POSTGRESQL.driver)
        assertEquals(Dependency.JDBC_DRIVERS.toSet(), SqlServer.entries.mapNotNull { it.driver }.toSet())
    }

    @ParameterizedTest
    @EnumSource(SqlServer::class, names = ["MARIADB", "POSTGRESQL"])
    @DisplayName("a verified jar is loaded in a class loader of its own")
    fun loadsIsolated(server: SqlServer) {
        val dependency = server.driver!!
        Files.copy(resolvedJar(dependency).toPath(), librariesDir.resolve(dependency.fileName))

        val loader = JdbcDrivers.classLoader(dependency, librariesDir, logger)
        val driverClass = Class.forName(server.driverClass, true, loader)

        assertTrue(Driver::class.java.isAssignableFrom(driverClass))
        assertSame(loader, driverClass.classLoader)
        assertThrows<ClassNotFoundException>("not on the plugin's own class path") {
            Class.forName(server.driverClass, false, JdbcDriversTest::class.java.classLoader)
        }
        assertSame(loader, JdbcDrivers.classLoader(dependency, librariesDir, logger), "loaded once")
    }

    @Test
    @DisplayName("the context class loader is set only for the block")
    fun contextClassLoader() {
        val original = Thread.currentThread().contextClassLoader
        val other = object : ClassLoader(original) {}

        val seen = JdbcDrivers.withContextClassLoader(other) { Thread.currentThread().contextClassLoader }

        assertSame(other, seen)
        assertSame(original, Thread.currentThread().contextClassLoader)
        assertFalse(JdbcDrivers.withContextClassLoader(null) { Thread.currentThread().contextClassLoader } === other)
    }
}
