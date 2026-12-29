package sh.pcx.ashlar.inventories.internal.config.migrations

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.ConfigMigration
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Config version 3 to 4: `ssl-verify` beside every `use-ssl`.
 *
 * Until 1.3.1 `use-ssl: true` encrypted the connection without checking the database server's
 * certificate. From 1.3.1 `ssl-verify` (default true) checks it. A section that had
 * `use-ssl: true` gets `ssl-verify: false`, so a database with a self-signed certificate keeps
 * connecting as before, and one warning per section says what that means and how to turn the check
 * on. A section with TLS off gets `ssl-verify: true`, the new default. A true or false the owner
 * wrote is kept. The key is written right after `use-ssl`.
 *
 * Both this migration and the reader ([sslVerify]) read `use-ssl` with the same `getBoolean` the
 * storage settings are read with, so whatever the reader takes as TLS on is what keeps the old,
 * unchecked behaviour here. A file that was never migrated (it could not be rewritten, or the
 * plugin started from its last-good copy) is read by the same rule: see [sslVerify].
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

    /**
     * Whether [section] (a database section of config.yml, read with the same `getBoolean` as
     * `use-ssl`) checks the server's certificate. A real true or false in `ssl-verify` is what it
     * says. Otherwise (no key, or a value that is not a boolean) it depends on the file's
     * `config-version`: a file from before version 4 (or without a version) with `use-ssl` on
     * kept the unchecked TLS it always had, so false; anything else verifies, the new default.
     * An upgrade can never turn the check on for an install that had TLS on.
     */
    fun sslVerify(section: ConfigurationSection, useSsl: Boolean = section.getBoolean("use-ssl", false)): Boolean {
        (section.get(KEY, null) as? Boolean)?.let { return it }
        return !(useSsl && preVersion(section))
    }

    /**
     * True when [section] is in a pre-version-4 file with TLS on and no real `ssl-verify`, so
     * [sslVerify] keeps the connection unchecked by the old rule: it is warned about.
     */
    fun keptUnverified(section: ConfigurationSection): Boolean =
        section.get(KEY, null) !is Boolean && section.getBoolean("use-ssl", false) && preVersion(section)

    // get(path, default) and getInt(path, default) never look at the bundled defaults Bukkit sets
    // on plugin.config (which say ssl-verify: true and config-version: 4): only at the file.
    private fun preVersion(section: ConfigurationSection): Boolean =
        (section.root?.getInt(ConfigMigrator.VERSION_KEY, 1) ?: 1) < toVersion

    /**
     * The warning for [path] when the reader keeps a pre-version-4 file's encrypted connection
     * unchecked because the file was not migrated (see [keptUnverified]).
     */
    fun keptWarning(path: String): String =
        "config.yml is from before config version 4 and could not be migrated (it could not be rewritten, " +
            "or the settings came from its last-good copy), so $path keeps encrypting without checking the " +
            "database server's certificate, as before. The certificate is NOT checked: a machine between this " +
            "server and the database can pose as the database. To check it, set $path.$KEY to true and restart."

    override fun migrate(config: YamlConfiguration): YamlConfiguration {
        for (path in SECTIONS) {
            val section = config.getConfigurationSection(path) ?: continue
            if (section.get(KEY, null) is Boolean) continue
            val unverified = keptUnverified(section)
            if (section.contains(KEY)) section.set(KEY, !unverified) else insertAfter(section, "use-ssl", KEY, !unverified)
            if (unverified) Logging.warning(warning(path))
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
