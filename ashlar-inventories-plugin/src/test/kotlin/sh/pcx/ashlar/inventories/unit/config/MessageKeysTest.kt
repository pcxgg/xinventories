package sh.pcx.ashlar.inventories.unit.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The message keys main code sends (through MessageService) against messages.yml: a key the code
 * sends but the file lacks shows players "Missing message: <key>", and a key nothing sends is
 * text a server owner edits for nothing. The translations and the built-in defaults are held to
 * messages.yml's keys by [TranslationFilesTest].
 */
@DisplayName("Message keys sent by the code")
class MessageKeysTest {

    private val fileKeys: Set<String> = YamlConfiguration.loadConfiguration(File("src/main/resources/messages.yml"))
        .getConfigurationSection("messages")!!.getKeys(false)

    /** Calls whose key is the second argument (after the recipient). */
    private val recipientFirst = setOf("send", "sendRaw", "getFor", "getRawFor", "getWithPrefixFor", "broadcast")

    /**
     * Calls whose key is the first argument (a PCX service Notice is sent by ServiceNoticeListener;
     * `lines` is a menu item's lore, `getRaw` a word put into another message).
     */
    private val keyFirst = setOf("get", "getRaw", "lines", "getWithPrefix", "broadcastAll", "alertAdmins", "Notice", "nameOf", "loreOf")

    /** `nameOf` and `loreOf` are a menu's own shorthands for an item name and lore (AbstractGUI). */
    private val call = Regex("""(?:\b(?:messages|messageService)\??\.(\w+)|(?<![.\w])(getFor|getRawFor|getWithPrefixFor|Notice|nameOf|loreOf))\(""")

    /** The top-level arguments of the call whose opening parenthesis ends at [start]. */
    private fun arguments(text: String, start: Int): List<String> {
        val args = mutableListOf<String>()
        var depth = 1
        var inString = false
        var current = StringBuilder()
        var i = start
        while (i < text.length && depth > 0) {
            val c = text[i]
            when {
                inString -> { if (c == '"' && text[i - 1] != '\\') inString = false }
                c == '"' -> inString = true
                c == '(' || c == '{' || c == '[' -> depth++
                c == ')' || c == '}' || c == ']' -> depth--
                c == ',' && depth == 1 -> { args += current.toString(); current = StringBuilder(); i++; continue }
            }
            if (depth > 0) current.append(c)
            i++
        }
        args += current.toString()
        return args
    }

    /** Every key literal main code passes to MessageService, with the files that send it. */
    private fun sentKeys(): Map<String, Set<String>> {
        val keys = mutableMapOf<String, MutableSet<String>>()
        File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "MessagesConfig.kt" }
            .forEach { file ->
                val text = file.readText()
                call.findAll(text).forEach { match ->
                    val method = match.groupValues[1].ifEmpty { match.groupValues[2] }
                    val index = when (method) {
                        in recipientFirst -> 1
                        in keyFirst -> 0
                        else -> return@forEach
                    }
                    val arg = arguments(text, match.range.last + 1).getOrNull(index) ?: return@forEach
                    Regex(""""([a-z0-9-]+)"""").findAll(arg).forEach { keys.getOrPut(it.groupValues[1]) { mutableSetOf() } += file.name }
                }
            }
        // Why an action failed travels as a key (a LocalizedException, a MergeResult's messageKey,
        // an ItemPattern.Invalid's key) and MessageService.describe shows it: every failure-* and
        // merge-msg-* literal in main code is a key sent that way.
        File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "AdminMessageDefaults.kt" }
            .forEach { file ->
                Regex(""""((?:failure|merge-msg)-[a-z0-9-]+)"""").findAll(file.readText())
                    .forEach { keys.getOrPut(it.groupValues[1]) { mutableSetOf() } += file.name }
            }
        return keys
    }

    @Test
    fun `the scan finds the keys it should`() {
        val sent = sentKeys()
        // A plain send, one in a conditional, the admin notification sent from MessageService itself,
        // and a PCX service notice chosen in a conditional.
        listOf("no-permission", "expiration-run-dryrun-start", "admin-error", "service-unsafe-unfixed",
            "failure-group-not-found", "merge-msg-no-pending", "failure-item-pattern-material").forEach {
            assertTrue(it in sent, "the scan missed $it")
        }
    }

    @Test
    fun `every key the code sends is in messages_yml`() {
        val missing = sentKeys().filterKeys { it !in fileKeys }
        assertTrue(missing.isEmpty(), "sent but not in messages.yml: $missing")
    }

    @Test
    fun `every key in messages_yml is sent by the code`() {
        val unused = fileKeys - sentKeys().keys
        assertTrue(unused.isEmpty(), "in messages.yml but sent by nothing: $unused")
    }
}
