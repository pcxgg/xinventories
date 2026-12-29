package sh.pcx.ashlar.inventories.unit.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.DATABASE_DOCS
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.storage.certificateRefusal
import java.net.ConnectException
import java.security.cert.CertPathValidatorException
import java.sql.SQLException
import java.sql.SQLNonTransientConnectionException
import javax.net.ssl.SSLHandshakeException

/**
 * A connection refused because the certificate did not verify is explained in plain words (what
 * failed, ssl-verify, the trust-store property, the docs), followed by the driver's own text.
 */
@DisplayName("The console message for a refused database certificate")
class CertificateRefusalTest {

    private val verifying = SqlServerConfig(host = "db.example", useSsl = true, sslVerify = true)

    /** What MariaDB's driver throws for an untrusted certificate (shape of the real chain). */
    private fun untrusted(): Exception {
        val pkix = CertPathValidatorException("Path does not chain with any of the trust anchors")
        val handshake = SSLHandshakeException("PKIX path validation failed: ${pkix.message}").apply { initCause(pkix) }
        return SQLNonTransientConnectionException("Socket fail to connect to db.example. ${handshake.message}", "08000", handshake)
    }

    @Test
    fun `an untrusted certificate is explained, then the driver's text`() {
        val error = untrusted()
        val refusal = certificateRefusal(SqlServer.MARIADB, verifying, error)
        assertNotNull(refusal)
        val message = refusal!!.message!!
        assertTrue(message.startsWith("The MariaDB server's TLS certificate did not verify, so the connection was refused. "), message)
        assertTrue("ssl-verify: false" in message, message)
        assertTrue("serverSslCert=" in message, message)
        assertTrue("issued for the host 'db.example'" in message, message)
        assertTrue("See $DATABASE_DOCS. " in message, message)
        assertTrue(message.endsWith("The driver said: Socket fail to connect to db.example. PKIX path validation failed: Path does not chain with any of the trust anchors"), message)
        assertTrue(".." !in message, message)
        assertSame(error, refusal.cause)
        assertTrue(DATABASE_DOCS.startsWith("https://docs.pcx.sh/"))
    }

    @Test
    fun `HikariCP's wrapper is left out of the driver's text`() {
        val wrapped = com.zaxxer.hikari.pool.HikariPool.PoolInitializationException(untrusted())
        val message = certificateRefusal(SqlServer.MARIADB, verifying, wrapped)!!.message!!
        assertTrue("Failed to initialize pool" !in message, message)
        assertTrue(message.endsWith("The driver said: Socket fail to connect to db.example. PKIX path validation failed: Path does not chain with any of the trust anchors"), message)
    }

    @Test
    fun `each driver names its own trust-store property`() {
        val error = SSLHandshakeException("PKIX path building failed")
        assertTrue("sslrootcert=" in certificateRefusal(SqlServer.POSTGRESQL, verifying, error)!!.message!!)
        assertTrue("trustCertificateKeyStoreUrl=" in certificateRefusal(SqlServer.MYSQL, verifying, error)!!.message!!)
    }

    @Test
    fun `a host name that does not match is a refusal too`() {
        // PostgreSQL's text for a name mismatch carries no SSL exception.
        val error = SQLException("The hostname 127.0.0.1 could not be verified by hostnameverifier PgjdbcHostnameVerifier.")
        val message = certificateRefusal(SqlServer.POSTGRESQL, verifying, error)!!.message!!
        assertTrue(message.endsWith("The driver said: The hostname 127.0.0.1 could not be verified by hostnameverifier PgjdbcHostnameVerifier"), message)
    }

    @Test
    fun `other errors, and connections that do not verify, are left as they are`() {
        assertNull(certificateRefusal(SqlServer.MYSQL, verifying, SQLException("Access denied for user 'x'")))
        assertNull(certificateRefusal(SqlServer.MYSQL, verifying, SQLException("Connection refused", ConnectException("Connection refused"))))
        assertNull(certificateRefusal(SqlServer.MARIADB, verifying.copy(sslVerify = false), untrusted()))
        assertNull(certificateRefusal(SqlServer.MARIADB, verifying.copy(useSsl = false), untrusted()))
        assertEquals(true, verifying.sslVerify)
    }
}
