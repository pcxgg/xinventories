package sh.pcx.xinventories.internal.config.migrations

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.xinventories.internal.config.ConfigMigration
import sh.pcx.xinventories.internal.util.Logging

/**
 * Config version 3 to 4: `ssl-verify` beside every `use-ssl`.
 *
 * Until 1.3.1 `use-ssl: true` encrypted the connection without checking the database server's
 * certificate. From 1.3.1 `ssl-verify` (default true) checks it. A section that had
 * `use-ssl: true` gets `ssl-verify: false`, so a database with a self-signed certificate keeps
 * connecting as before, and one warning per section says what that means and how to turn the check
 * on. A section with TLS off gets `ssl-verify: true`, the new default. A value the owner wrote is
 * kept. The key is written right after `use-ssl`.
 */
object Migration_3_to_4 : ConfigMigration {
    override val fromVersion: Int = 3
    override val toVersion: Int = 4

    const val KEY = "ssl-verify"

    /** The sections that hold database connection settings. */
    val SECTIONS = listOf("storage.mysql", "storage.postgresql", "import-sources.husksync", "import-sources.mpdb")

    /** The one-time warning for [path] when its encrypted connection is kept unchecked. */
    fun warning(path: String): String =
        "config.yml: $path.$KEY was written as false, so the encrypted database connection keeps working " +
            "as before. The database server's certificate is NOT checked: a machine between this server " +
            "and the database can pose as the database and read and change everything sent, the password " +
            "included. To check it, set $path.$KEY to true (and, for a self-signed certificate, name its file " +
            "in $path.properties: MariaDB serverSslCert=/path/ca.pem, PostgreSQL sslrootcert=/path/ca.pem, " +
            "MySQL trustCertificateKeyStoreUrl=file:/path/truststore.p12), then restart the server."

    override fun migrate(config: YamlConfiguration): YamlConfiguration {
        for (path in SECTIONS) {
            val section = config.getConfigurationSection(path) ?: continue
            if (section.contains(KEY)) continue
            val ssl = section.getBoolean("use-ssl", false)
            insertAfter(section, "use-ssl", KEY, !ssl)
            if (ssl) Logging.warning(warning(path))
        }
        return config
    }

    /**
     * Sets [key] in [section] right after [after] (at the end without it): the keys that follow
     * are taken out and put back after it, with their comments and nested sections.
     */
    private fun insertAfter(section: ConfigurationSection, after: String, key: String, value: Any) {
        val keys = section.getKeys(false).toList()
        val index = keys.indexOf(after)
        val moved = if (index < 0) emptyList() else keys.drop(index + 1)
        val saved = moved.map { top ->
            val paths = listOf(top) + (section.getConfigurationSection(top)?.getKeys(true)?.map { "$top.$it" } ?: emptyList())
            paths.map { p -> Moved(p, section.get(p), section.getComments(p), section.getInlineComments(p)) }
        }
        moved.forEach { section.set(it, null) }
        section.set(key, value)
        saved.flatten().forEach { m ->
            if (m.value is ConfigurationSection) section.createSection(m.path) else section.set(m.path, m.value)
            section.setComments(m.path, m.comments)
            section.setInlineComments(m.path, m.inline)
        }
    }

    private class Moved(val path: String, val value: Any?, val comments: List<String?>, val inline: List<String?>)
}
