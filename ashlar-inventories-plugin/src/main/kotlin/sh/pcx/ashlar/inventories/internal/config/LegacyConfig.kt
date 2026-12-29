package sh.pcx.ashlar.inventories.internal.config

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.mortar.model.yaml.LinePatcher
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
 * - `per-player-language` left out meant off;
 * - the exempt permission of the data expiration under its new name when it was the default.
 *
 * A file that is not valid YAML is not touched: Mortar then starts from the last copy that loaded.
 */
object LegacyConfig {

    private const val LAYOUT = 5
    private val POOL = listOf("maximum-pool-size", "minimum-idle", "connection-timeout", "idle-timeout", "max-lifetime")
    private val DATABASES = listOf("storage.mysql", "storage.postgresql", "import-sources.husksync", "import-sources.mpdb")

    fun prepare(folder: Path, log: (String) -> Unit) {
        val file = folder.resolve("config.yml")
        if (!Files.isRegularFile(file)) return
        val text = Files.readString(file, StandardCharsets.UTF_8)
        val changed = convert(text, log)
        if (changed != text) {
            val temp = file.resolveSibling(".config.yml.tmp")
            Files.writeString(temp, changed, StandardCharsets.UTF_8)
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** [text] with the changes above; the same text when there is nothing to change. */
    internal fun convert(text: String, log: (String) -> Unit): String {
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
                is LinePatcher.Refused -> log("config.yml: $path could not be set to $value (${result.reason()}, line ${result.line()})")
                else -> {}
            }
        }

        if (yaml.getString("storage.type").equals("postgresql", ignoreCase = true)) {
            for (key in POOL) {
                yaml.get("storage.postgresql.pool.$key")?.takeIf { it is Number }?.let { value ->
                    if (!yaml.isConfigurationSection("storage.mysql")) return@let
                    if (!yaml.isConfigurationSection("storage.mysql.pool") && key == POOL.first()) set("storage.mysql.pool", emptyMap<String, Any>())
                    set("storage.mysql.pool.$key", value)
                }
            }
        }
        if (version == LAYOUT - 1) {
            DATABASES.filter { yaml.getBoolean("$it.use-ssl") && yaml.get("$it.ssl-verify") !is Boolean }
                .forEach { set("$it.ssl-verify", true) }
        }
        if (!yaml.contains("per-player-language")) set("per-player-language", false)
        if (yaml.getString("expiration.exclude-permission") == "xinventories.expiration.exempt") {
            set("expiration.exclude-permission", "ashlar.inventories.expiration.exempt")
        }
        return out
    }
}
