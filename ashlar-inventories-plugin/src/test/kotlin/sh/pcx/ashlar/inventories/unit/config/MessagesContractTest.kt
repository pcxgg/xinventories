package sh.pcx.ashlar.inventories.unit.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testkit.BukkitYaml
import sh.pcx.ashlar.inventories.testkit.MessagesContract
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

    /**
     * MessageService's calls that take a key (send, sendRaw, getFor, getRawFor, getWithPrefixFor,
     * ...) and a [sh.pcx.ashlar.inventories.internal.util.LocalizedException], whose key is shown later.
     */
    override fun sendingCall(): Pattern = Pattern.compile(
        "(?:\\bsend|\\bsendRaw|\\bgetFor|\\bgetRaw|\\bgetRawFor|\\bgetWithPrefix|\\bgetWithPrefixFor|\\bbroadcastAll|\\balertAdmins" +
            "|\\bNotice|\\bLocalized(?:Argument)?Exception|messageService\\.get|messages\\.get|messageService\\.lines|messages\\.lines|\\bnameOf|\\bloreOf)\\(" +
            "(?:[^()\"]|\\([^()]*\\))*?\"([a-z][a-z0-9-]*)\"(\\s*\\+)?"
    )

    /** The menus are in `internal/gui` (and `gui/menu`). */
    override fun playerFacingPackages(): Set<String> = setOf("command", "listener", "menu", "gui")

    /**
     * The kit's calls that put text in front of a player, plus the menus' item builder: a
     * `name("…")` or `lore("…")` with words in it is text the message files should hold.
     */
    override fun literalText(): Pattern = Pattern.compile(
        super.literalText().pattern().replace("|setDisplayName|", "|setDisplayName|name|lore|")
    )

    @Test
    fun `the literal text check finds a menu item's own words`() {
        val text = literalText()
        assertTrue(text.matcher(".name(\"Manage Groups\", NamedTextColor.AQUA)").find())
        assertTrue(text.matcher(".lore(\"Click to open\")").find())
        assertFalse(text.matcher(".name(messages.get(\"gui-main-manage-groups\"))").find(), "a key is no text")
        assertFalse(text.matcher(".lore(messages.lines(\"gui-main-manage-groups-lore\"))").find(), "a key is no text")
    }
}
