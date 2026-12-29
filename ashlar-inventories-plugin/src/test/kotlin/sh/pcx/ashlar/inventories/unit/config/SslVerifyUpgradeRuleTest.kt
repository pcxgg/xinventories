package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.import.ImportDatabase
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.InputStreamReader
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * The rule of the 1.3.1 upgrade: an install that existed before config version 4 and had `use-ssl`
 * on never ends up with the certificate check switched on by the upgrade, whatever shape its config
 * has: `use-ssl` as a boolean, a quoted string or any spelling, a flow-style section, a config.yml
 * that cannot be rewritten, or a start from the last-good copy (still the old version). A config
 * already at version 4 keeps what it says, and a new install verifies. Each case goes through the
 * plugin's own loader (ConfigManager.loadAll), the migration, and the JDBC URL the storage opens.
 */
@DisplayName("ssl-verify: an upgrade never turns the check on for an old TLS install")
class SslVerifyUpgradeRuleTest {

    @TempDir
    lateinit var dataFolder: File

    private lateinit var plugin: XInventories
    private lateinit var bukkitConfig: YamlConfiguration
    private val config get() = File(dataFolder, "config.yml")

    private val logger = Logger.getLogger("SslVerifyUpgradeRuleTest")
    private val warnings = mutableListOf<String>()
    private val handler = object : Handler() {
        override fun publish(record: LogRecord) {
            if (record.level == Level.WARNING) warnings.add(record.message)
        }
        override fun flush() = Unit
        override fun close() = Unit
    }

    @BeforeEach
    fun setUp() {
        logger.useParentHandlers = false
        logger.addHandler(handler)
        Logging.init(logger, false)
        bukkitConfig = YamlConfiguration()
        plugin = mockk(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        every { plugin.config } returns bukkitConfig
        every { plugin.saveResource(any(), any()) } answers {
            val target = File(dataFolder, firstArg<String>())
            if (!target.exists()) target.createNewFile()
        }
    }

    @AfterEach
    fun tearDown() {
        logger.removeHandler(handler)
        config.setWritable(true)
        dataFolder.setWritable(true)
        unmockkAll()
    }

    /** A pre-1.3.1 config.yml (version 3) with [ssl] as the mysql section's use-ssl line. */
    private fun old(ssl: String, version: String = "config-version: 3") = """
        storage:
          type: MYSQL
          mysql:
            host: db.example
            SSL
            properties: ""
        VERSION
    """.trimIndent().replace("SSL", ssl).replace("VERSION", version)

    private fun load(): ConfigManager = ConfigManager(plugin).also { it.loadAll() }

    private fun sslWarnings() = warnings.filter { "storage.mysql.ssl-verify" in it }

    /** What the storage would open: TLS on with the check means VERIFY_IDENTITY in the URL. */
    private fun verifies(settings: SqlServerConfig) = "VERIFY_IDENTITY" in SqlServer.MYSQL.jdbcUrl(settings)

    /** The rule itself: TLS that the reader turns on is never verified after the upgrade. */
    private fun assertNotSwitchedOn(manager: ConfigManager) {
        val mysql = manager.mainConfig.storage.mysql
        assertFalse(mysql.useSsl && mysql.sslVerify, "use-ssl=${mysql.useSsl} ssl-verify=${mysql.sslVerify}")
        assertFalse(verifies(mysql), SqlServer.MYSQL.jdbcUrl(mysql))
    }

    @ParameterizedTest(name = "use-ssl: {0}")
    @ValueSource(
        strings = [
            "true", "True", "TRUE", "yes", "Yes", "YES", "on", "On", "ON", "y", "Y",
            "\"true\"", "'true'", "\"yes\"", "\"on\"", "\"TRUE\"", "!!bool true", "!!str true",
            "false", "no", "off", "\"false\""
        ]
    )
    fun `every spelling of use-ssl, read by the loader's own getBoolean, keeps the old behaviour`(spelling: String) {
        config.writeText(old("use-ssl: $spelling"))
        val manager = load()
        val mysql = manager.mainConfig.storage.mysql
        assertNotSwitchedOn(manager)

        // The file was migrated to 4 and says so; a section the reader takes as TLS on got false.
        val migrated = YamlConfiguration.loadConfiguration(config)
        assertEquals(ConfigMigrator.CURRENT_VERSION, migrated.getInt("config-version"))
        assertEquals(!mysql.useSsl, migrated.getBoolean("storage.mysql.ssl-verify", !mysql.useSsl))
        assertTrue(migrated.isBoolean("storage.mysql.ssl-verify"))
        assertEquals(if (mysql.useSsl) 1 else 0, sslWarnings().size, warnings.toString())

        // The next start reads the migrated file the same way and says nothing more.
        warnings.clear()
        val again = load()
        assertEquals(mysql, again.mainConfig.storage.mysql)
        assertTrue(sslWarnings().isEmpty(), warnings.toString())
    }

    @Test
    fun `YAML 1_1 spellings are booleans to the loader, so they are treated as TLS on`() {
        // Documents what the reader accepts, so the parameterised cases above cover real TLS-on files.
        for (word in listOf("yes", "on", "True", "ON")) {
            val yaml = YamlConfiguration().apply { loadFromString("use-ssl: $word") }
            assertTrue(yaml.getBoolean("use-ssl", false), word)
        }
        val quoted = YamlConfiguration().apply { loadFromString("use-ssl: \"true\"") }
        assertFalse(quoted.getBoolean("use-ssl", false), "a quoted string is not TLS on to the loader")
    }

    @Test
    fun `a flow-style mysql section is migrated and read like any other`() {
        config.writeText(
            """
            storage:
              type: MYSQL
              mysql: {host: db.example, use-ssl: yes, properties: ""}
            config-version: 3
            """.trimIndent()
        )
        val manager = load()
        assertTrue(manager.mainConfig.storage.mysql.useSsl)
        assertFalse(manager.mainConfig.storage.mysql.sslVerify)
        assertFalse(YamlConfiguration.loadConfiguration(config).getBoolean("storage.mysql.ssl-verify", true))
        assertEquals(1, sslWarnings().size, warnings.toString())
    }

    @Test
    fun `a flow-style storage section and an all-flow document`() {
        config.writeText("{storage: {type: MYSQL, mysql: {host: db.example, use-ssl: true}}, config-version: 3}")
        val manager = load()
        assertTrue(manager.mainConfig.storage.mysql.useSsl)
        assertNotSwitchedOn(manager)
    }

    @Test
    fun `a pre-version ssl-verify that is not a real boolean does not turn the check on`() {
        config.writeText(old("use-ssl: true\n    ssl-verify: \"yes\""))
        val manager = load()
        assertNotSwitchedOn(manager)
        assertFalse(YamlConfiguration.loadConfiguration(config).getBoolean("storage.mysql.ssl-verify", true))
    }

    @Test
    fun `a config-yml that cannot be rewritten keeps the old behaviour and warns`() {
        config.writeText(old("use-ssl: true"))
        assumeTrue(config.setWritable(false) && !config.canWrite(), "cannot make the file read-only here (root?)")
        val manager = load()
        assertTrue(manager.mainConfig.storage.mysql.useSsl)
        assertNotSwitchedOn(manager)
        assertEquals(3, YamlConfiguration.loadConfiguration(config).getInt("config-version"), "not rewritten")
        val kept = sslWarnings().single { "could not be migrated" in it }
        assertTrue(kept.contains("NOT checked"), kept)
    }

    @Test
    fun `starting from an old last-good copy keeps the old behaviour and warns`() {
        File(dataFolder, "config.last-good.yml").writeText(old("use-ssl: on"))
        config.writeText("storage:\n  type: mysql\n   bad-indent: [\n")
        val manager = load()
        assertTrue(manager.usable)
        assertTrue(manager.mainConfig.storage.mysql.useSsl, "the last-good copy is in force")
        assertNotSwitchedOn(manager)
        assertTrue(sslWarnings().single().contains("could not be migrated"), warnings.toString())
    }

    @Test
    fun `a config without config-version is from before it, so it keeps the old behaviour`() {
        config.writeText(old("use-ssl: true", version = ""))
        assertNotSwitchedOn(load())
    }

    @Test
    fun `a config already at version 4 keeps what it says`() {
        config.writeText(old("use-ssl: true\n    ssl-verify: true", version = "config-version: 4"))
        assertTrue(load().mainConfig.storage.mysql.sslVerify)
        config.writeText(old("use-ssl: true\n    ssl-verify: false", version = "config-version: 4"))
        assertFalse(load().mainConfig.storage.mysql.sslVerify)
        // At version 4 a missing key is the new default, and nothing is warned about.
        warnings.clear()
        config.writeText(old("use-ssl: true", version = "config-version: 4"))
        assertTrue(load().mainConfig.storage.mysql.sslVerify)
        assertTrue(sslWarnings().isEmpty(), warnings.toString())
    }

    @Test
    fun `a new install verifies`() {
        val bundled = javaClass.classLoader.getResourceAsStream("config.yml")!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val withTls = bundled.replace(Regex("(?m)^(\\s*)use-ssl: false"), "$1use-ssl: true")
        assertTrue(withTls != bundled)
        config.writeText(withTls)
        val manager = load()
        assertTrue(manager.mainConfig.storage.mysql.useSsl)
        assertTrue(manager.mainConfig.storage.mysql.sslVerify)
        assertTrue(manager.mainConfig.storage.postgresql.sslVerify)
        assertTrue(verifies(manager.mainConfig.storage.mysql))
        assertTrue(warnings.none { "ssl-verify" in it }, warnings.toString())
    }

    @Test
    fun `import sections follow the same rule, even with Bukkit's bundled defaults on plugin config`() {
        // JavaPlugin.getConfig() has the jar's config.yml as defaults: ssl-verify true, version 4.
        val defaults = javaClass.classLoader.getResourceAsStream("config.yml")!!.use {
            YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8))
        }
        val old = YamlConfiguration().apply {
            loadFromString("import-sources:\n  mpdb:\n    host: db.example\n    use-ssl: yes\nconfig-version: 3\n")
            setDefaults(defaults)
        }
        assertFalse(ImportDatabase.from(old.getConfigurationSection("import-sources.mpdb"))!!.config.sslVerify)

        val current = YamlConfiguration().apply {
            loadFromString("import-sources:\n  mpdb:\n    host: db.example\n    use-ssl: yes\nconfig-version: 4\n")
            setDefaults(defaults)
        }
        assertTrue(ImportDatabase.from(current.getConfigurationSection("import-sources.mpdb"))!!.config.sslVerify)
    }
}
