package sh.pcx.ashlar.inventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.ImportSourceConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.import.ImportDatabase
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.storage.toMortar
import sh.pcx.mortar.storage.StorageType
import java.io.File

@DisplayName("Database settings as Mortar takes them")
class SqlServerSettingsTest {

    @Test
    fun `the connection settings go over as they are`() {
        val config = SqlServerConfig(
            host = "db", port = 3307, database = "inv", username = "u", password = "p", useSsl = true, sslVerify = false,
            pool = PoolConfig(maximumPoolSize = 7, connectionTimeout = 4_000), trustStore = "ca.pem", trustStorePassword = "s"
        )
        val types = mapOf(
            SqlServer.MYSQL to StorageType.MYSQL, SqlServer.MARIADB to StorageType.MARIADB, SqlServer.POSTGRESQL to StorageType.POSTGRESQL
        )
        types.forEach { (server, type) ->
            val out = server.toMortar(config, "xinventories_")
            assertEquals(type, out.type())
            assertEquals(listOf("db", 3307, "inv", "u", "p"), listOf(out.host(), out.port(), out.database(), out.username(), out.password()))
            assertTrue(out.ssl())
            assertFalse(out.sslVerify())
            assertEquals("ca.pem" to "s", out.trustStore() to out.trustStorePassword())
            assertEquals("xinventories_", out.tablePrefix())
            assertEquals(7, out.poolSize())
            assertEquals(4_000L, out.connectionTimeoutMs())
        }
    }

    @Test
    fun `an unencrypted MySQL login keeps public key retrieval, an encrypted one does without`() {
        assertEquals("true", SqlServer.MYSQL.toMortar(SqlServerConfig(), "").properties()["allowPublicKeyRetrieval"])
        assertFalse("allowPublicKeyRetrieval" in SqlServer.MYSQL.toMortar(SqlServerConfig(useSsl = true), "").properties())
    }

    @Test
    fun `the owner's properties win`() {
        val out = SqlServer.MYSQL.toMortar(
            SqlServerConfig(properties = "socketTimeout=5000& allowPublicKeyRetrieval = false &serverTimezone=UTC&junk"), ""
        ).properties()
        assertEquals("5000", out["socketTimeout"])
        assertEquals("false", out["allowPublicKeyRetrieval"])
        assertEquals("UTC", out["serverTimezone"])
        assertFalse("junk" in out)
    }

    @Test
    fun `a certificate named the 1_3 way for PostgreSQL becomes the trust store`() {
        val config = SqlServerConfig(useSsl = true, properties = "sslrootcert=/etc/ca.pem")
        val out = SqlServer.POSTGRESQL.toMortar(config, "")
        assertEquals("/etc/ca.pem", out.trustStore())
        assertFalse("sslrootcert" in out.properties())

        val own = SqlServer.POSTGRESQL.toMortar(config.copy(properties = "sslrootcert=/etc/ca.pem&sslfactory=x.Y"), "")
        assertEquals("", own.trustStore(), "they chose how it is read")
        assertEquals("/etc/ca.pem", own.properties()["sslrootcert"])
    }

    @Test
    fun `MariaDB's and PostgreSQL's drivers are the feature sets the build declares, MySQL's is the server's`() {
        assertEquals(null, SqlServer.MYSQL.feature)
        val build = File("build.gradle").readText()
        for (server in SqlServer.entries) {
            val feature = server.feature ?: continue
            assertTrue("feature '$feature'" in build, feature)
        }
    }

    @Test
    fun `import sources read ssl-verify, on unless turned off, and no address means no source`() {
        fun source(type: String, config: SqlServerConfig) = ImportDatabase.from(ImportSourceConfig(type, config))
        val checked = source("MYSQL", SqlServerConfig(host = "db", useSsl = true))!!
        assertTrue(checked.server.toMortar(checked.config, "").sslVerify())
        val unchecked = source("MARIADB", SqlServerConfig(host = "db", useSsl = true, sslVerify = false))!!
        assertFalse(unchecked.server.toMortar(unchecked.config, "").sslVerify())
        assertEquals(null, source("MYSQL", SqlServerConfig(host = " ")))
        assertEquals(null, source("MONGO", SqlServerConfig(host = "db")))
    }
}
