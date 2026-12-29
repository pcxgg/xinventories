package sh.pcx.ashlar.inventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.storage.JdbcDrivers
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import java.io.File
import java.sql.Driver

/** Where the JDBC drivers come from. */
@DisplayName("JDBC driver download and loading")
class JdbcDriversTest {

    @Test
    @DisplayName("MariaDB's and PostgreSQL's drivers are the feature sets the build declares, MySQL's is the server's")
    fun features() {
        assertEquals(null, SqlServer.MYSQL.feature)
        val build = File("build.gradle").readText()
        for (server in SqlServer.entries) {
            val feature = server.feature ?: continue
            assertTrue("feature '$feature'" in build, feature)
            assertTrue(Driver::class.java.isAssignableFrom(Class.forName(server.driverClass)), server.driverClass)
        }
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
