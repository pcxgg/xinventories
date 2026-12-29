package sh.pcx.ashlar.inventories.internal.config

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.mortar.model.yaml.LinePatcher
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * What the migrations of [sh.pcx.ashlar.inventories.internal.config.settings.Settings] cannot say
 * about a config.yml from before layout 5, done line by line before Mortar reads the file:
 *
 * - the connection pool of the database in use: 1.x had one pool for MySQL and one for PostgreSQL,
 *   now there is one, and Mortar takes it from `storage.mysql.pool`;
 * - `ssl-verify` left out of a layout 4 file means the certificate is checked, while in an older
 *   file it means it never was (Mortar's own rule), so layout 4 gets it written;
 * - a `use-ssl` that is no YAML boolean (a quoted `"true"`, `y`) meant off, while Mortar reads the
 *   word: it is written as `false`, so no connection turns to TLS by the upgrade; an `ssl-verify`
 *   like that is written as what it meant;
 * - `per-player-language` left out meant off;
 * - the exempt permission of the data expiration under its new name when it was the default.
 *
 * A file that is not valid YAML is not touched: Mortar then starts from the last copy that loaded,
 * `config.last-good.yml`, which gets the same changes.
 */
object LegacyConfig {

    private const val LAYOUT = 5
    private val POOL = listOf("maximum-pool-size", "minimum-idle", "connection-timeout", "idle-timeout", "max-lifetime")
    private val DATABASES = listOf("storage.mysql", "storage.postgresql", "import-sources.husksync", "import-sources.mpdb")

    fun prepare(folder: Path, log: (String) -> Unit) {
        for (name in listOf("config.yml", "config.last-good.yml")) {
            val file = folder.resolve(name)
            if (!Files.isRegularFile(file)) continue
            try {
                val text = Files.readString(file, StandardCharsets.UTF_8)
                val changed = convert(text, name, log)
                if (changed != text) {
                    val temp = file.resolveSibling(".$name.tmp")
                    Files.writeString(temp, changed, StandardCharsets.UTF_8)
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: IOException) {
                // Mortar's own reading says what is wrong with the file, and never turns the check on.
                log("$name could not be prepared for this version: ${e.message ?: e}")
            }
        }
    }

    /** [text] with the changes above; the same text when there is nothing to change. */
    internal fun convert(text: String, name: String = "config.yml", log: (String) -> Unit): String {
        val yaml = try {
            YamlConfiguration().apply { loadFromString(text) }
        } catch (e: org.bukkit.configuration.InvalidConfigurationException) {
            return text
        }
        val version = yaml.getInt("config-version", 1)
        if (version >= LAYOUT) return text

        var out = text
        fun set(path: String, value: Any) {
            when (val result = LinePatcher.set(out, path.split('.'), value)) {
                is LinePatcher.Patched -> out = result.text()
                is LinePatcher.Refused -> log("$name: $path could not be set to $value (${result.reason()}, line ${result.line()})")
                else -> {}
            }
        }

        if (yaml.getString("storage.type").equals("postgresql", ignoreCase = true)) {
            val first = POOL.firstOrNull { yaml.get("storage.postgresql.pool.$it") is Number }
            for (key in POOL) {
                yaml.get("storage.postgresql.pool.$key")?.takeIf { it is Number }?.let { value ->
                    if (!yaml.isConfigurationSection("storage.mysql") && key == first) set("storage.mysql", emptyMap<String, Any>())
                    if (!yaml.isConfigurationSection("storage.mysql.pool") && key == first) set("storage.mysql.pool", emptyMap<String, Any>())
                    set("storage.mysql.pool.$key", value)
                }
            }
        }
        for (database in DATABASES) {
            val ssl = yaml.get("$database.use-ssl")
            val verify = yaml.get("$database.ssl-verify")
            if (ssl != null && ssl !is Boolean) set("$database.use-ssl", false)
            if (ssl != true || verify is Boolean) continue
            if (version == LAYOUT - 1) {
                set("$database.ssl-verify", true)
            } else if (verify != null) {
                set("$database.ssl-verify", false)
                log("$name: $database.ssl-verify was '$verify', which 1.x did not read: the server's certificate is NOT checked, as before. Set it to true to check it.")
            } else if (name != "config.yml") {
                log("$name: $database.ssl-verify is not in it, so if that copy is used the server's certificate is NOT checked, as before.")
            }
        }
        if (!yaml.contains("per-player-language")) set("per-player-language", false)
        if (yaml.getString("expiration.exclude-permission") == "xinventories.expiration.exempt") {
            set("expiration.exclude-permission", "ashlar.inventories.expiration.exempt")
        }
        return out
    }
}
