package sh.pcx.xinventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.internal.config.MysqlConfig
import sh.pcx.xinventories.internal.storage.SqlServer

@DisplayName("JDBC URLs")
class JdbcUrlTest {

    private fun params(url: String): Map<String, String> =
        url.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test
    @DisplayName("the default keeps the old unencrypted connection")
    fun defaultUnchanged() {
        val url = SqlServer.MYSQL.jdbcUrl(MysqlConfig(host = "db", port = 3307, database = "inv"))

        assertTrue(url.startsWith("jdbc:mysql://db:3307/inv?"))
        assertEquals(
            mapOf(
                "useSSL" to "false",
                "allowPublicKeyRetrieval" to "true",
                "useUnicode" to "true",
                "characterEncoding" to "UTF-8"
            ),
            params(url)
        )
    }

    @Test
    @DisplayName("use-ssl requires TLS and drops public key retrieval")
    fun sslRequired() {
        val p = params(SqlServer.MYSQL.jdbcUrl(MysqlConfig(useSsl = true)))

        assertEquals("REQUIRED", p["sslMode"])
        assertFalse(p.containsKey("useSSL"))
        assertFalse(p.containsKey("allowPublicKeyRetrieval"))
    }

    @Test
    @DisplayName("extra properties are appended and override the plugin's own")
    fun propertiesOverride() {
        val p = params(
            SqlServer.MYSQL.jdbcUrl(
                MysqlConfig(useSsl = true, properties = " sslMode=VERIFY_IDENTITY & serverTimezone=UTC &")
            )
        )

        assertEquals("VERIFY_IDENTITY", p["sslMode"])
        assertEquals("UTC", p["serverTimezone"])
    }

    @Test
    @DisplayName("MariaDB uses its own scheme and sslMode values")
    fun mariadb() {
        val plain = SqlServer.MARIADB.jdbcUrl(MysqlConfig(host = "db", port = 3307, database = "inv"))
        assertTrue(plain.startsWith("jdbc:mariadb://db:3307/inv?"), plain)
        assertEquals(mapOf("sslMode" to "disable"), params(plain))

        val tls = params(SqlServer.MARIADB.jdbcUrl(MysqlConfig(useSsl = true, properties = "connectTimeout=5000")))
        assertEquals(mapOf("sslMode" to "trust", "connectTimeout" to "5000"), tls)
    }

    @Test
    @DisplayName("PostgreSQL uses its own scheme, sslmode and an application name")
    fun postgresql() {
        val plain = SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(host = "pg", port = 5432, database = "inv"))
        assertTrue(plain.startsWith("jdbc:postgresql://pg:5432/inv?"), plain)
        assertEquals(mapOf("sslmode" to "disable", "ApplicationName" to "xInventories"), params(plain))

        val tls = params(SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(useSsl = true, properties = "sslmode=verify-full")))
        assertEquals("verify-full", tls["sslmode"])
    }
}
