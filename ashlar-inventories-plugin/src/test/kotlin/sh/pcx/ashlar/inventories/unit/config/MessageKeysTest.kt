package sh.pcx.ashlar.inventories.unit.config

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import java.io.File

/**
 * The message keys main code sends (through MessageService) against Lang: a key the code
 * sends but the file lacks shows players "Missing message: <key>", and a key nothing sends is
 * text a server owner edits for nothing. The translations and the built-in defaults are held to
 * Lang's keys by [TranslationFilesTest].
 */
@DisplayName("Message keys sent by the code")
class MessageKeysTest {

    private val fileKeys: Set<String> = MessagesConfig.defaultMessages().keys
        .filterNot { it.startsWith("mortar.") }.toSet() // sent by Mortar

    /** Calls whose key is the second argument (after the recipient). */
    private val recipientFirst = setOf("send", "sendRaw", "getFor", "getRawFor", "getWithPrefixFor", "broadcast", "text")

    /**
     * Calls whose key is the first argument (a PCX service Notice is sent by ServiceNoticeListener;
     * `lines` is a menu item's lore, `getRaw` a word put into another message).
     */
    private val keyFirst = setOf("get", "getRaw", "lines", "getWithPrefix", "broadcastAll", "alertAdmins", "Notice", "TextPart", "of")

    /** `Words.of` is a menu's text (Words); `text` one put into another message. */
    private val call = Regex("""(?:\b(?:messages|messageService)\??\.(\w+)|(?<![.\w])(getFor|getRawFor|getWithPrefixFor|Notice|TextPart)|\bWords\.(of))\(""")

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
            .filter { it.isFile && it.extension == "kt" && it.name != "Lang.kt" }
            .forEach { file ->
                val text = file.readText()
                call.findAll(text).forEach { match ->
                    val method = match.groupValues.drop(1).first { it.isNotEmpty() }
                    val indices = when (method) {
                        in recipientFirst -> listOf(1)
                        in keyFirst -> listOf(0)
                        "sendFigure" -> listOf(1, 2) // the line and the figure's name
                        else -> return@forEach
                    }
                    val given = arguments(text, match.range.last + 1)
                    val arg = indices.mapNotNull(given::getOrNull).joinToString()
                    Regex(""""([a-z0-9-]+)"""").findAll(arg).forEach { keys.getOrPut(it.groupValues[1]) { mutableSetOf() } += file.name }
                }
            }
        // Why an action failed travels as a key (a LocalizedException, a MergeResult's messageKey,
        // an ItemPattern.Invalid's key) and MessageService.describe shows it: every failure-* and
        // merge-msg-* literal in main code is a key sent that way.
        File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "Lang.kt" }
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
    fun `every key the code sends is in the bundle`() {
        val missing = sentKeys().filterKeys { it !in fileKeys }
        assertTrue(missing.isEmpty(), "sent but not in Lang: $missing")
    }

    @Test
    fun `every key in the bundle is sent by the code`() {
        val unused = fileKeys - sentKeys().keys
        assertTrue(unused.isEmpty(), "in Lang but sent by nothing: $unused")
    }
}
