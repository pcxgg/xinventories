package sh.pcx.ashlar.inventories.internal.pcxapi

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.LegacyMessageFiles
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Writes a translation downloaded from the PCX service as `lang/<code>.yml` in the data folder,
 * where the `language` setting finds it. The code is always written one way, lower case with an
 * underscore (`pt-BR` -> `lang/pt_br.yml`); another file that names the same language
 * (`lang/pt-br.yml`) is removed. A text in the layout of xInventories 1.x (`messages:` with
 * `{name}` placeholders) is converted first. The file starts with a header holding the SHA-256 of
 * the text after it, so a later download can tell whether the admin edited it: an unedited file
 * is replaced, an edited one is first copied to `<file>.backup-<time>`. The text is only ever
 * parsed as YAML. Blocking file work: off the main thread.
 */
object LanguageFiles {

    /** The first line of a downloaded file; the SHA-256 of everything after it follows. */
    const val HEADER = "# Downloaded with /ashinv language download. Edit freely: a later download keeps " +
        "your edited copy as a backup. sha256 of the downloaded text: "
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /**
     * What was done.
     *
     * @property file the messages file's name
     * @property backups the backups made of edited files, empty when none was needed
     * @property unchanged the file already held this text
     * @property removed other files for the same language that were removed (an edited one is
     *   also in [backups])
     */
    data class Saved(
        val file: String,
        val backups: List<String>,
        val unchanged: Boolean,
        val removed: List<String> = emptyList()
    )

    /** The messages file of [code]: `lang/de.yml`, `lang/pt_br.yml` for `pt-BR`. */
    fun fileName(code: String): String = "lang/${MessagesConfig.normalize(code)}.yml"

    /**
     * Saves [downloaded] for [code].
     *
     * @throws IOException when the text is not valid YAML or the file cannot be written
     */
    fun save(dataFolder: File, code: String, downloaded: String): Saved {
        val language = MessagesConfig.normalize(code)
        val text = try {
            val yaml = YamlConfiguration().apply { loadFromString(downloaded) }
            if (yaml.isConfigurationSection("messages")) LegacyMessageFiles.converted(yaml) else downloaded
        } catch (e: InvalidConfigurationException) {
            throw IOException("the downloaded file is not valid YAML", e)
        }
        val name = fileName(code)
        val target = File(dataFolder, name)
        val hash = ServiceClient.sha256(text.toByteArray(Charsets.UTF_8))
        val content = "$HEADER$hash\n$text"
        Files.createDirectories(target.parentFile.toPath())
        // Other spellings of the same language (lang/pt-br.yml): the loader would read only one.
        val others = target.parentFile.listFiles { file ->
            file.isFile && file.extension == "yml" && file.name != target.name &&
                MessagesConfig.normalize(file.nameWithoutExtension) == language
        }.orEmpty().sortedBy { it.name }
        val current = target.isFile && target.readText(Charsets.UTF_8) == content
        val backups = mutableListOf<String>()
        val stamp = LocalDateTime.now().format(STAMP)
        if (!current && target.isFile && edited(target.readText(Charsets.UTF_8))) {
            backups += "$name.backup-$stamp".also { copy(target, File(dataFolder, it)) }
        }
        for (other in others) {
            if (edited(other.readText(Charsets.UTF_8))) {
                backups += "lang/${other.name}.backup-$stamp".also { copy(other, File(dataFolder, it)) }
            }
            Files.delete(other.toPath())
        }
        val removed = others.map { "lang/${it.name}" }
        if (current) return Saved(name, backups, true, removed)
        val temporary = File(dataFolder, "$name.download")
        temporary.writeText(content, Charsets.UTF_8)
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return Saved(name, backups, false, removed)
    }

    private fun copy(from: File, to: File) {
        Files.copy(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /**
     * Whether a messages file differs from what was downloaded: no header (the bundled copy or one
     * the admin wrote), or a text that no longer matches the header's hash.
     */
    fun edited(existing: String): Boolean {
        if (!existing.startsWith(HEADER)) return true
        val newline = existing.indexOf('\n')
        if (newline < 0) return true
        val recorded = existing.substring(HEADER.length, newline).trim()
        val body = existing.substring(newline + 1)
        return recorded != ServiceClient.sha256(body.toByteArray(Charsets.UTF_8))
    }
}
