package sh.pcx.ashlar.inventories.internal.config

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.mortar.model.yaml.LinePatcher
import sh.pcx.mortar.model.yaml.YamlScalars
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * The messages.yml and messages_<code>.yml of xInventories 1.1.0 to 1.3.1 as Mortar's
 * lang/<code>.yml. Only what the owner changed is taken over: a text some release shipped
 * (legacy-messages.bin knows them all) is left out, so it follows the plugin's own wording. The old
 * file stays beside it as `messages.yml.v1.bak`. A file that cannot be read stays where it is under
 * a name nothing reads, and is reported.
 */
object LegacyMessageFiles {

    private val FILE = Regex("messages(?:_([A-Za-z]{2,3}(?:[_-][A-Za-z0-9]{2,8})?))?\\.yml")
    private const val PREFIX = "prefix"

    /** Converts every old messages file in [folder]; nothing to do, nothing done. Repeatable. */
    fun convert(folder: Path, log: (String) -> Unit) {
        if (!Files.isDirectory(folder)) return
        val old = Files.list(folder).use { list -> list.filter { FILE.matches(it.fileName.toString()) }.sorted().toList() }
        old.forEach { convertFile(folder, it, log) }
    }

    private fun convertFile(folder: Path, file: Path, log: (String) -> Unit) {
        val name = file.fileName.toString()
        val code = MessagesConfig.normalize(FILE.matchEntire(name)!!.groupValues[1].ifEmpty { MessagesConfig.ENGLISH })
        val target = folder.resolve("lang").resolve("$code.yml")
        val changed = try {
            changedTexts(code, Files.readString(file, StandardCharsets.UTF_8), log, name)
        } catch (e: Exception) {
            val aside = free(folder, "$name.unreadable")
            Files.move(file, aside)
            log("$name could not be read (${e.message?.lineSequence()?.firstOrNull()}): its texts were not taken over; it is now ${aside.fileName}")
            return
        }
        if (changed.isNotEmpty() && !Files.exists(target)) {
            write(target, if (code == MessagesConfig.ENGLISH) english(changed) else translation(code, changed))
            log("Took over ${changed.size} changed text(s) of $name into lang/$code.yml")
        } else if (changed.isNotEmpty()) {
            log("$name was not taken over: lang/$code.yml is there already")
        }
        val backup = free(folder, "$name.v1.bak")
        Files.move(file, backup)
        log("$name is now ${backup.fileName}" + if (changed.isEmpty()) " (it held no text of your own)" else "")
    }

    /** The texts of one old file that no release shipped, by key, in Mortar's form. */
    internal fun changedTexts(code: String, text: String, log: (String) -> Unit = {}, name: String = "messages.yml"): Map<String, String> {
        val yaml = YamlConfiguration().apply { loadFromString(text) }
        val changed = linkedMapOf<String, String>()
        yaml.getString(PREFIX)?.takeIf { !shipped(code, "", it) }?.let { changed[PREFIX] = it }
        val gone = mutableListOf<String>()
        yaml.getConfigurationSection("messages")?.let { section ->
            for (key in section.getKeys(true)) {
                val value = section.getString(key)?.takeIf { !section.isConfigurationSection(key) } ?: continue
                if (shipped(code, key, value)) continue
                if (!MessagesConfig.isKey(key)) {
                    gone += key
                    continue
                }
                changed[key] = MessagesConfig.fromBraces(value, MessagesConfig.placeholders(key))
            }
        }
        if (gone.isNotEmpty()) log("$name: ${gone.size} changed text(s) belong to messages that no longer exist: ${gone.joinToString()}")
        return changed
    }

    /** Every text of a messages file of 1.x as the body of a lang file; keys the plugin no longer has are left out. */
    internal fun converted(yaml: YamlConfiguration): String = buildString {
        yaml.getString(PREFIX)?.let { append(PREFIX).append(": ").append(YamlScalars.doubleQuoted(it)).append('\n') }
        val section = yaml.getConfigurationSection("messages") ?: return@buildString
        section.getKeys(true).filter { !section.isConfigurationSection(it) && MessagesConfig.isKey(it) }.forEach { key ->
            val text = MessagesConfig.fromBraces(section.getString(key).orEmpty(), MessagesConfig.placeholders(key))
            append(key).append(": ").append(YamlScalars.doubleQuoted(text)).append('\n')
        }
    }

    /** The generated English file with [changed] in place: Mortar then finds every key in it. */
    private fun english(changed: Map<String, String>): String {
        var text = LangGen.BUNDLE.bundleSpec().englishText()
        for ((key, value) in changed) {
            (LinePatcher.set(text, listOf(key), value) as? LinePatcher.Patched)?.let { text = it.text() }
        }
        return text.trimEnd('\n') + '\n' + refusal(changed)
    }

    /** The owner's own refusal is also what Mortar says when it refuses a command. */
    private fun refusal(changed: Map<String, String>): String =
        changed["no-permission"]?.let { "mortar:\n  command:\n    no-permission: ${YamlScalars.doubleQuoted(it)}\n" }.orEmpty()

    private fun translation(code: String, changed: Map<String, String>): String = buildString {
        append("# Your own texts in '").append(code).append("'. A message that is not here is shown as the plugin ships it,\n")
        append("# or in English when it ships none in this language.\n")
        changed.forEach { (key, value) -> append(key).append(": ").append(YamlScalars.doubleQuoted(value)).append('\n') }
        append(refusal(changed))
    }

    // ---- what the releases shipped ---------------------------------------------------------------

    private val shippedTexts: Set<Int> by lazy {
        val bytes = LegacyMessageFiles::class.java.getResourceAsStream("/legacy-messages.bin")
            ?.use { it.readBytes() } ?: throw IOException("legacy-messages.bin is missing from the jar")
        val ints = java.nio.ByteBuffer.wrap(bytes).asIntBuffer()
        HashSet<Int>(ints.remaining() * 2).apply { while (ints.hasRemaining()) add(ints.get()) }
    }

    /** Whether a release shipped [text] for [key] (empty: the prefix) in the language [code]. */
    internal fun shipped(code: String, key: String, text: String): Boolean {
        val hash = MessageDigest.getInstance("SHA-256").digest("$code\u0000$key\u0000$text".toByteArray(StandardCharsets.UTF_8))
        return java.nio.ByteBuffer.wrap(hash).getInt() in shippedTexts
    }

    // ---- files -----------------------------------------------------------------------------------

    private fun free(folder: Path, name: String): Path =
        generateSequence(0) { it + 1 }.map { folder.resolve(if (it == 0) name else "$name.$it") }.first { !Files.exists(it) }

    private fun write(target: Path, text: String) {
        Files.createDirectories(target.parent)
        val temp = target.resolveSibling(".${target.fileName}.tmp")
        Files.writeString(temp, text, StandardCharsets.UTF_8)
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
    }
}
