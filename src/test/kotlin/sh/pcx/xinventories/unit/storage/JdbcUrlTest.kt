package sh.pcx.xinventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.internal.config.MysqlConfig
import sh.pcx.xinventories.internal.storage.MySqlStorage

@DisplayName("MySQL JDBC URL")
class MySqlJdbcUrlTest {

    private fun params(url: String): Map<String, String> =
        url.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test
    @DisplayName("the default keeps the old unencrypted connection")
    fun defaultUnchanged() {
        val url = MySqlStorage.jdbcUrl(MysqlConfig(host = "db", port = 3307, database = "inv"))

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
        val p = params(MySqlStorage.jdbcUrl(MysqlConfig(useSsl = true)))

        assertEquals("REQUIRED", p["sslMode"])
        assertFalse(p.containsKey("useSSL"))
        assertFalse(p.containsKey("allowPublicKeyRetrieval"))
    }

    @Test
    @DisplayName("extra properties are appended and override the plugin's own")
    fun propertiesOverride() {
        val p = params(
            MySqlStorage.jdbcUrl(
                MysqlConfig(useSsl = true, properties = " sslMode=VERIFY_IDENTITY & serverTimezone=UTC &")
            )
        )

        assertEquals("VERIFY_IDENTITY", p["sslMode"])
        assertEquals("UTC", p["serverTimezone"])
    }
}
