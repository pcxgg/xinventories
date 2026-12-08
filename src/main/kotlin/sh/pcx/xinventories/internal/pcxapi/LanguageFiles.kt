package sh.pcx.xinventories.internal.pcxapi

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Writes a translation downloaded from the PCX service as `messages_<code>.yml` in the data
 * folder, where the `language` setting finds it. The file starts with a header holding the SHA-256
 * of the downloaded text, so a later download can tell whether the admin edited it: an unedited
 * file is replaced, an edited one is first copied to `messages_<code>.yml.backup-<time>`. The
 * text is only ever parsed as YAML. Blocking file work: off the main thread.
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
     * @property backup the backup's name, null when none was needed
     * @property unchanged the file already held this text
     */
    data class Saved(val file: String, val backup: String?, val unchanged: Boolean)

    /** The messages file of [code]: `messages_de.yml`. */
    fun fileName(code: String): String = "messages_$code.yml"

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
        val target = File(dataFolder, name)
        val hash = ServiceClient.sha256(text.toByteArray(Charsets.UTF_8))
        val content = "$HEADER$hash\n$text"
        Files.createDirectories(dataFolder.toPath())
        var backup: String? = null
        if (target.isFile) {
            val existing = target.readText(Charsets.UTF_8)
            if (existing == content) return Saved(name, null, true)
            if (edited(existing)) {
                backup = "$name.backup-${LocalDateTime.now().format(STAMP)}"
                Files.copy(target.toPath(), File(dataFolder, backup).toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
        val temporary = File(dataFolder, "$name.download")
        temporary.writeText(content, Charsets.UTF_8)
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return Saved(name, backup, false)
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
