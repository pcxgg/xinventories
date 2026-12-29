package sh.pcx.ashlar.inventories.unit.storage

import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.MysqlConfig
import sh.pcx.ashlar.inventories.internal.import.ImportDatabase
import sh.pcx.ashlar.inventories.internal.storage.SqlServer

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
    @DisplayName("use-ssl verifies the certificate and host by default and drops public key retrieval")
    fun sslVerifiedByDefault() {
        val p = params(SqlServer.MYSQL.jdbcUrl(MysqlConfig(useSsl = true)))

        assertEquals("VERIFY_IDENTITY", p["sslMode"])
        assertFalse(p.containsKey("useSSL"))
        assertFalse(p.containsKey("allowPublicKeyRetrieval"))
    }

    @Test
    @DisplayName("ssl-verify false encrypts without checking (MySQL REQUIRED)")
    fun sslUnverified() {
        val p = params(SqlServer.MYSQL.jdbcUrl(MysqlConfig(useSsl = true, sslVerify = false)))

        assertEquals("REQUIRED", p["sslMode"])
        assertFalse(p.containsKey("allowPublicKeyRetrieval"))
    }

    @Test
    @DisplayName("ssl-verify changes nothing while use-ssl is off")
    fun verifyWithoutSsl() {
        for (server in SqlServer.entries) {
            assertEquals(
                server.jdbcUrl(MysqlConfig(sslVerify = false)),
                server.jdbcUrl(MysqlConfig(sslVerify = true)),
                server.name
            )
        }
    }

    @Test
    @DisplayName("a MySQL trust store is given through properties")
    fun mysqlTrustStore() {
        val p = params(
            SqlServer.MYSQL.jdbcUrl(
                MysqlConfig(
                    useSsl = true,
                    properties = "trustCertificateKeyStoreUrl=file:/srv/trust.p12&trustCertificateKeyStoreType=PKCS12"
                )
            )
        )
        assertEquals("VERIFY_IDENTITY", p["sslMode"])
        assertEquals("file:/srv/trust.p12", p["trustCertificateKeyStoreUrl"])
        assertEquals("PKCS12", p["trustCertificateKeyStoreType"])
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
        assertEquals(mapOf("sslMode" to "verify-full", "connectTimeout" to "5000"), tls)

        val unchecked = params(SqlServer.MARIADB.jdbcUrl(MysqlConfig(useSsl = true, sslVerify = false)))
        assertEquals(mapOf("sslMode" to "trust"), unchecked)

        val ownCa = params(SqlServer.MARIADB.jdbcUrl(MysqlConfig(useSsl = true, properties = "serverSslCert=/srv/ca.pem")))
        assertEquals(mapOf("sslMode" to "verify-full", "serverSslCert" to "/srv/ca.pem"), ownCa)
    }

    @Test
    @DisplayName("PostgreSQL uses its own scheme, sslmode and an application name")
    fun postgresql() {
        val plain = SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(host = "pg", port = 5432, database = "inv"))
        assertTrue(plain.startsWith("jdbc:postgresql://pg:5432/inv?"), plain)
        assertEquals(mapOf("sslmode" to "disable", "ApplicationName" to "xInventories"), params(plain))

        // Verified against Java's trusted authorities, not ~/.postgresql/root.crt.
        val tls = params(SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(useSsl = true)))
        assertEquals("verify-full", tls["sslmode"])
        assertEquals("org.postgresql.ssl.DefaultJavaSSLFactory", tls["sslfactory"])

        val unchecked = params(SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(useSsl = true, sslVerify = false)))
        assertEquals(mapOf("sslmode" to "require", "ApplicationName" to "xInventories"), unchecked)

        // The owner's own authority: the driver's default factory reads sslrootcert.
        val ownCa = params(SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(useSsl = true, properties = "sslrootcert=/srv/ca.pem")))
        assertEquals("verify-full", ownCa["sslmode"])
        assertEquals("/srv/ca.pem", ownCa["sslrootcert"])
        assertFalse(ownCa.containsKey("sslfactory"), ownCa.toString())

        val ownFactory = params(
            SqlServer.POSTGRESQL.jdbcUrl(MysqlConfig(useSsl = true, properties = "sslrootcert=/srv/ca.pem&sslfactory=x.Y"))
        )
        assertEquals("x.Y", ownFactory["sslfactory"])
    }

    @Test
    @DisplayName("import sources read ssl-verify, on unless turned off")
    fun importSources() {
        val yaml = YamlConfiguration().apply {
            // At the current version: a missing ssl-verify is the new default (an older file keeps
            // unchecked TLS, see SslVerifyUpgradeRuleTest).
            set("config-version", ConfigMigrator.CURRENT_VERSION)
            set("a.host", "db")
            set("a.use-ssl", true)
            set("b.host", "db")
            set("b.type", "MARIADB")
            set("b.use-ssl", true)
            set("b.ssl-verify", false)
        }
        val a = ImportDatabase.from(yaml.getConfigurationSection("a"))!!
        assertTrue(a.config.sslVerify)
        assertEquals("VERIFY_IDENTITY", params(a.server.jdbcUrl(a.config))["sslMode"])
        val b = ImportDatabase.from(yaml.getConfigurationSection("b"))!!
        assertFalse(b.config.sslVerify)
        assertEquals("trust", params(b.server.jdbcUrl(b.config))["sslMode"])
    }
}
