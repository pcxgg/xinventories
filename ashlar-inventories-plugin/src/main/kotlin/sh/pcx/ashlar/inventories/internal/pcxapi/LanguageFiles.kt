package sh.pcx.ashlar.inventories.internal.pcxapi

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Writes a translation downloaded from the PCX service as `messages_<code>.yml` in the data
 * folder, where the `language` setting finds it. The code is always written one way, lower case
 * with an underscore (`pt-BR` -> `messages_pt_br.yml`); another file that names the same language
 * (`messages_pt-br.yml`) is removed, also when the file itself is already up to date, so one file
 * holds each language. The file starts with a
 * header holding the SHA-256 of the downloaded text, so a later download can tell whether the
 * admin edited it: an unedited file is replaced, an edited one is first copied to
 * `<file>.backup-<time>`. The text is only ever parsed as YAML. Blocking file work: off the main
 * thread.
 */
object LanguageFiles {

    /** The first line of a downloaded file; the SHA-256 of everything after it follows. */
    const val HEADER = "# Downloaded with /xinv language download. Edit freely: a later download keeps " +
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

    /** The messages file of [code]: `messages_de.yml`, `messages_pt_br.yml` for `pt-BR`. */
    fun fileName(code: String): String = MessagesConfig.fileName(code)

    /**
     * Saves [text] for [code].
     *
     * @throws IOException when the text is not valid YAML or the file cannot be written
     */
    fun save(dataFolder: File, code: String, text: String): Saved {
        try {
            YamlConfiguration().loadFromString(text)
        } catch (e: InvalidConfigurationException) {
            throw IOException("the downloaded file is not valid YAML", e)
        }
        val name = fileName(code)
        val language = MessagesConfig.normalize(code)
        val target = File(dataFolder, name)
        val hash = ServiceClient.sha256(text.toByteArray(Charsets.UTF_8))
        val content = "$HEADER$hash\n$text"
        Files.createDirectories(dataFolder.toPath())
        // Other spellings of the same language (messages_pt-br.yml): the loader would read only one.
        val others = dataFolder.listFiles { file ->
            file.isFile && file.name != name && MessagesConfig.codeOf(file.name) == language
        }.orEmpty().sortedBy { it.name }
        val current = target.isFile && target.readText(Charsets.UTF_8) == content
        val backups = mutableListOf<String>()
        val stamp = LocalDateTime.now().format(STAMP)
        if (!current && target.isFile && edited(target.readText(Charsets.UTF_8))) {
            backups += "$name.backup-$stamp".also { copy(target, File(dataFolder, it)) }
        }
        for (other in others) {
            if (edited(other.readText(Charsets.UTF_8))) {
                backups += "${other.name}.backup-$stamp".also { copy(other, File(dataFolder, it)) }
            }
            Files.delete(other.toPath())
        }
        val removed = others.map { it.name }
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
