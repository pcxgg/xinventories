package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.config.MigrationResult
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.config.migrations.Migration_3_to_4
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.InputStreamReader
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * `ssl-verify`: on for new installs; config version 4 writes `ssl-verify: false` (with one
 * warning) where `use-ssl: true` was, so an encrypted connection to a self-signed database keeps
 * working, `ssl-verify: true` where TLS was off, and keeps a value the owner wrote.
 */
@DisplayName("ssl-verify and its config migration")
class SslVerifyMigrationTest {

    @TempDir
    lateinit var dataFolder: File

    private val logger = Logger.getLogger("SslVerifyMigrationTest")
    private val warnings = mutableListOf<String>()
    private val handler = object : Handler() {
        override fun publish(record: LogRecord) {
            if (record.level == Level.WARNING) warnings.add(record.message)
        }
        override fun flush() = Unit
        override fun close() = Unit
    }

    @BeforeEach
    fun capture() {
        logger.useParentHandlers = false
        logger.addHandler(handler)
        Logging.init(logger, false)
    }

    @AfterEach
    fun release() {
        logger.removeHandler(handler)
    }

    private fun migrator(): ConfigMigrator {
        val plugin = mockk<XInventories>(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        return ConfigMigrator(plugin)
    }

    private var files = 0

    private fun migrate(text: String): File {
        val file = File(dataFolder, "config-${++files}.yml")
        file.writeText(text.trimIndent())
        val result = migrator().migrate(file)
        assertTrue(result is MigrationResult.Success, result.toString())
        return file
    }

    private val old = """
        # my server
        storage:
          type: mysql
          mysql:
            host: db.example
            # encrypted, the certificate is self-signed
            use-ssl: true
            # extra parameters
            properties: "connectTimeout=5000"
            pool:
              # a big pool
              maximum-pool-size: 20
              minimum-idle: 2
          postgresql:
            use-ssl: false
            properties: ""
        import-sources:
          mpdb:
            type: MYSQL
            use-ssl: true
            properties: ""
        config-version: 3
    """

    @Test
    fun `the bundled config verifies by default everywhere, at the current version`() {
        val bundled = javaClass.classLoader.getResourceAsStream("config.yml")!!.use {
            YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8))
        }
        Migration_3_to_4.SECTIONS.forEach { path ->
            assertTrue(bundled.contains("$path.ssl-verify"), path)
            assertTrue(bundled.getBoolean("$path.ssl-verify", false), path)
            val keys = bundled.getConfigurationSection(path)!!.getKeys(false).toList()
            assertEquals(keys.indexOf("use-ssl") + 1, keys.indexOf("ssl-verify"), "$path: beside use-ssl")
        }
        assertEquals(ConfigMigrator.CURRENT_VERSION, bundled.getInt("config-version"))
        assertEquals(4, ConfigMigrator.CURRENT_VERSION)
        assertTrue(SqlServerConfig().sslVerify, "a config without the key verifies")
    }

    @Test
    fun `use-ssl true keeps working unverified, warns once, keeps comments and order`() {
        val file = migrate(old)
        val migrated = YamlConfiguration.loadConfiguration(file)

        assertTrue(migrated.getBoolean("storage.mysql.use-ssl"))
        assertFalse(migrated.getBoolean("storage.mysql.ssl-verify", true), "kept working: not checked")
        assertTrue(migrated.getBoolean("storage.postgresql.ssl-verify", false), "TLS was off: the default")
        assertFalse(migrated.getBoolean("import-sources.mpdb.ssl-verify", true))
        assertFalse(migrated.contains("import-sources.husksync"), "a missing section is not created")
        assertEquals(20, migrated.getInt("storage.mysql.pool.maximum-pool-size"))
        assertEquals("connectTimeout=5000", migrated.getString("storage.mysql.properties"))
        assertEquals(4, migrated.getInt("config-version"))

        val mysqlKeys = migrated.getConfigurationSection("storage.mysql")!!.getKeys(false).toList()
        assertEquals(listOf("host", "use-ssl", "ssl-verify", "properties", "pool"), mysqlKeys)

        val text = file.readText()
        assertTrue(text.contains("# encrypted, the certificate is self-signed"), text)
        assertTrue(text.contains("# extra parameters"), text)
        assertTrue(text.contains("# a big pool"), text)
        assertTrue(text.contains("# my server"), text)

        val ssl = warnings.filter { it.contains("ssl-verify") }
        assertEquals(2, ssl.size, warnings.toString())
        val mysql = ssl.single { it.contains("storage.mysql.ssl-verify") }
        assertTrue(mysql.contains("NOT checked"), mysql)
        assertTrue(mysql.contains("set storage.mysql.ssl-verify to true"), mysql)
        assertTrue(mysql.contains("serverSslCert") && mysql.contains("sslrootcert"), mysql)
        assertTrue(ssl.any { it.contains("import-sources.mpdb.ssl-verify") }, ssl.toString())

        // The next start: already at version 4, nothing changes and nothing is said.
        warnings.clear()
        val before = file.readText()
        val again = migrator().migrate(file)
        assertTrue(again is MigrationResult.Success && again.migrationsApplied == 0, again.toString())
        assertEquals(before, file.readText())
        assertTrue(warnings.none { it.contains("ssl-verify") }, warnings.toString())
    }

    @Test
    fun `a value the owner wrote is kept and not warned about`() {
        val owners = old.replace("use-ssl: true\n            # extra", "use-ssl: true\n            ssl-verify: true\n            # extra")
        assertTrue(owners != old)
        val file = migrate(owners)
        val migrated = YamlConfiguration.loadConfiguration(file)
        assertTrue(migrated.getBoolean("storage.mysql.ssl-verify", false))
        assertTrue(warnings.none { it.contains("storage.mysql") }, warnings.toString())
    }

    @Test
    fun `a section without use-ssl gets the default at its end`() {
        val file = migrate(
            """
            storage:
              mysql:
                host: db
            config-version: 3
            """
        )
        val migrated = YamlConfiguration.loadConfiguration(file)
        assertTrue(migrated.getBoolean("storage.mysql.ssl-verify", false))
        assertEquals("db", migrated.getString("storage.mysql.host"))
        assertTrue(warnings.none { it.contains("ssl-verify") }, warnings.toString())
    }

    @Test
    fun `a version 1 config goes through every migration to 4`() {
        val file = migrate(
            """
            storage:
              postgresql:
                use-ssl: true
            config-version: 1
            """
        )
        val migrated = YamlConfiguration.loadConfiguration(file)
        assertFalse(migrated.getBoolean("storage.postgresql.ssl-verify", true))
        assertFalse(migrated.getBoolean("audit.log-saves", true))
        assertEquals(4, migrated.getInt("config-version"))
    }
}
