package sh.pcx.xinventories.unit.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.testkit.BukkitYaml
import sh.pcx.xinventories.testkit.MessagesContract
import sh.pcx.xinventories.testkit.SourceScan
import java.io.File
import java.util.regex.Pattern

/** The kit's messages contract on xInventories' message files and the code that sends them. */
@DisplayName("Messages contract")
class MessagesContractTest : MessagesContract() {

    /** xInventories' placeholders are `{name}`; `<red>` and the like are MiniMessage colours, not placeholders. */
    override fun tag(): Pattern = Pattern.compile("\\{([a-z_]+)\\}")

    /** The `prefix` and every message under `messages` (the layout every xInventories message file has). */
    override fun messagesOf(fileText: String): YamlConfiguration {
        val file = BukkitYaml.parse(fileText)
        val out = YamlConfiguration()
        file.getString("prefix")?.let { out.set("prefix", it) }
        val messages = file.getConfigurationSection("messages") ?: return out
        for (key in messages.getKeys(false)) out.set(key, messages.get(key))
        return out
    }

    /** MessageService's calls that take a key: send, sendRaw, getFor, getRawFor, getWithPrefixFor, ... */
    override fun sendingCall(): Pattern = Pattern.compile(
        "(?:\\bsend|\\bsendRaw|\\bgetFor|\\bgetRaw|\\bgetRawFor|\\bgetWithPrefix|\\bgetWithPrefixFor|\\bbroadcastAll" +
            "|\\bNotice|messageService\\.get|messages\\.get|messageService\\.lines|messages\\.lines|\\bnameOf|\\bloreOf)\\(" +
            "(?:[^()\"]|\\([^()]*\\))*?\"([a-z][a-z0-9-]*)\"(\\s*\\+)?"
    )

    /** The menus are in `internal/gui` (and `gui/menu`). */
    override fun playerFacingPackages(): Set<String> = setOf("command", "listener", "menu", "gui")

    /**
     * Allowed with a reason: the admin commands and menus predate the standard and write their
     * English text into the code (about 850 lines in `command` and `gui`, listed in
     * [BASELINE]). Moving them into messages.yml and its three translations is a restructure the
     * owner decides on (pcx-plugin skill, systems.md section 16: report, do not restructure), so
     * this checks the contract's rule against that list instead: a line of player text the list
     * does not have fails (new code takes its text from messages.yml), and so does a listed line
     * that is gone (take it off the list, `TESTKIT_UPDATE_BASELINE=true ./gradlew test` rewrites it).
     */
    @Test
    override fun classesThatTalkToPlayersWriteNoTextOfTheirOwn() {
        val text = literalText()
        val found = SourceScan.shippedCode()
            .filter { line ->
                val path = line.file().toString().replace('\\', '/')
                playerFacingPackages().any { "/$it/" in path } &&
                    text.matcher(line.text()).find() && !line.text().contains(ALLOW_LITERAL)
            }
            .map { "${it.file().toString().replace('\\', '/')}\t${it.text().trim()}" }
            .sorted()
        val baseline = File(BASELINE)
        if (System.getenv("TESTKIT_UPDATE_BASELINE") == "true") {
            baseline.parentFile.mkdirs()
            baseline.writeText(found.joinToString("\n", postfix = "\n"))
        }
        val known = baseline.readLines().filter { it.isNotBlank() }
        assertEquals(emptyList<String>(), found - known.toSet(), "player-facing text written into code; put it in messages.yml")
        assertEquals(emptyList<String>(), known - found.toSet(), "listed in $BASELINE but no longer in the code: take it off the list")
    }

    private companion object {
        const val BASELINE = "src/test/resources/testkit/player-text-in-code.txt"
    }
}
