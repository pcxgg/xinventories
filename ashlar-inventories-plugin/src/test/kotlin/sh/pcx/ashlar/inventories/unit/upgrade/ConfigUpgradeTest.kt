package sh.pcx.ashlar.inventories.unit.upgrade

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.testsupport.pluginIn
import sh.pcx.ashlar.inventories.testsupport.released
import java.io.File

/** A config.yml of every released layout, read by this version: every value an owner set stays. */
@DisplayName("config.yml of 1.x")
class ConfigUpgradeTest {

    @TempDir
    lateinit var folder: File
    private val config get() = File(folder, "config.yml")

    private fun load(): MainConfig = ConfigManager(pluginIn(folder)).also { assertTrue(it.loadAll()); assertTrue(it.usable) }.mainConfig

    private fun write(version: String, vararg changes: Pair<String, Any>) {
        val yaml = YamlConfiguration().apply { loadFromString(released(version, "config.yml")) }
        for ((path, value) in changes) {
            assertTrue(yaml.contains(path), "$path is in the config.yml of $version")
            yaml.set(path, value)
        }
        config.writeText(yaml.saveToString())
    }

    @ParameterizedTest
    @ValueSource(strings = ["1.1.0", "1.3.0", "main"])
    fun `values an owner set stay`(version: String) {
        write(
            version,
            "storage.type" to "mysql", "storage.mysql.host" to "db.example", "storage.mysql.port" to 3310,
            "storage.mysql.password" to "p: \"#1", "storage.mysql.pool.maximum-pool-size" to 17,
            "cache.max-size" to 321, "cache.enabled" to false
        )
        val read = load()
        assertEquals(StorageType.MYSQL, read.storage.type)
        assertEquals("db.example", read.storage.mysql.host)
        assertEquals(3310, read.storage.mysql.port)
        assertEquals("p: \"#1", read.storage.mysql.password)
        assertEquals(17, read.storage.mysql.pool.maximumPoolSize)
        assertEquals(321, read.cache.maxSize)
        assertFalse(read.cache.enabled)
        assertEquals(read, load(), "the second start reads the same")
        assertEquals(5, YamlConfiguration.loadConfiguration(config).getInt("config-version"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["1.1.0", "1.3.0", "main"])
    fun `a file as shipped is upgraded with a copy of the old one`(version: String) {
        config.writeText(released(version, "config.yml"))
        load()
        val copies = folder.listFiles()!!.filter { it.name.startsWith("config.yml.v") }
        assertEquals(1, copies.size, folder.list()!!.toList().toString())
    }

    @Test
    fun `the pool of PostgreSQL stays with PostgreSQL`() {
        write("1.3.0", "storage.type" to "postgresql", "storage.postgresql.pool.maximum-pool-size" to 23)
        assertEquals(23, load().storage.postgresql.pool.maximumPoolSize)
    }

    @Test
    fun `the default exempt permission follows the rename, another one stays`() {
        val path = "expiration.exclude-permission"
        write("1.3.0")
        assertEquals("ashlar.inventories.expiration.exempt", load().expiration.excludePermission)
        write("1.3.0", path to "my.vip")
        assertEquals("my.vip", load().expiration.excludePermission)
    }

    @Test
    fun `an owner's comment survives the upgrade`() {
        config.writeText(released("1.3.0", "config.yml").replaceFirst("storage:\n", "# Ask Bob before you touch this\nstorage:\n"))
        load()
        assertTrue("# Ask Bob before you touch this" in config.readText())
    }
}
