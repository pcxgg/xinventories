package sh.pcx.ashlar.inventories.internal.gui

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffectType
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.platform.messageLine
import sh.pcx.ashlar.inventories.internal.platform.sendMessage
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import sh.pcx.ashlar.inventories.internal.util.LabelSource
import sh.pcx.mortar.menus.Text
import java.time.Instant
import java.time.ZonedDateTime

/** The colours a menu gives a name or a value that has none of its own. */
enum class Shade {
    WHITE, GRAY, DARK_GRAY, RED, GOLD, YELLOW, GREEN, AQUA, BLUE, LIGHT_PURPLE, DARK_PURPLE;

    internal val tag: String = "<${name.lowercase()}>"
}

/**
 * Words of a menu, written out when it is shown: in the language of whoever [on] writes for
 * (`per-player-language`), as MiniMessage in which every value (a player's name, a world, a
 * number) is a tag of its own, so a value can never format anything. May hold line breaks.
 */
fun interface Words {

    fun write(on: Writing): String

    /** These words in [shade] where they have no colour of their own. */
    infix fun or(shade: Shade): Words = Words { on -> write(on).split('\n').joinToString("\n") { shade.tag + it } }

    /** These words and then [next], on the same line. */
    operator fun plus(next: Words): Words = Words { on -> write(on) + "<reset>" + next.write(on) }

    /** These words and then [next], on lines below. */
    fun below(next: Words): Words = Words { on -> write(on) + "\n" + next.write(on) }

    /** These words in lower case. */
    fun lowercase(): Words = Words { write(it).lowercase() }

    /** These words with every [token] left in their text replaced by Minecraft's name of [material], or [empty] without one. */
    fun withItem(material: Material?, empty: Any = "", token: String = "{item}"): Words = Words { on ->
        val shown = if (material == null || material.isAir) on.any(empty) else item(material).write(on)
        write(on).replace(token, shown)
    }

    companion object {
        /** The message [key], its `{placeholders}` filled in. A value is text, a number or other [Words]. */
        fun of(key: String, vararg values: Pair<String, Any?>): Words = Words { it.message(key, values) }

        /** [text] as it is: a name, never formatting. */
        fun plain(text: String): Words = Words { it.value(text) }

        /** No words: an empty line or name. */
        val none: Words = Words { "" }

        /** Minecraft's name of [material], which the client shows in its own language. */
        @Suppress("DEPRECATION") // getTranslationKey: the form every supported server has
        fun item(material: Material): Words = Words { "<lang:${material.translationKey}>" }

        /** Minecraft's name of a potion effect, in the viewer's language. */
        @Suppress("DEPRECATION")
        fun effect(type: PotionEffectType): Words = Words { "<lang:${type.translationKey}>" }

        /** When [time] was, for a menu's title (see [HistoryText.stamp]). */
        fun stamp(time: Instant): Words = Words { it.value(HistoryText.stamp(it.messages, time)) }
    }
}

/** One text of a menu being written for [reader] (null: in the configured language). */
class Writing(val messages: MessageService, val reader: Player?) {

    private val values = LinkedHashMap<String, String>()

    /** Puts [plain] into the text as it is; returns the tag that stands for it. */
    fun value(plain: String): String {
        val name = "v${values.size}"
        values[name] = plain
        return "<$name>"
    }

    internal fun any(value: Any?): String = if (value is Words) value.write(this) else value(value.toString())

    internal fun message(key: String, given: Array<out Pair<String, Any?>>): String {
        val text = messages.getRawFor(reader, key)
        if (given.isEmpty()) return text
        val written = HashMap<String, String>()
        return PLACEHOLDER.replace(text) { match ->
            val (_, value) = given.firstOrNull { it.first == match.groupValues[1] } ?: return@replace match.value
            written.getOrPut(match.groupValues[1]) { any(value) }
        }
    }

    /** [line] as Mortar's menus take it. */
    internal fun text(line: String): Text = Text.Mini(line, values.filterKeys { "<$it>" in line })

    /** [words] as one text; a line break in them becomes a space. */
    fun text(words: Words): Text = text(words.write(this).replace('\n', ' '))

    /** [words] as lines, one for each line of their text. */
    fun lines(words: Words): List<Text> = words.write(this).split('\n').map(::text)

    /** [words] without formatting, for a value in a chat message. */
    internal fun plain(words: Words): String {
        val text = messages.stripTags(words.write(this))
        return VALUE.replace(text) { values[it.groupValues[1]] ?: it.value }
    }

    internal fun say(player: Player, words: Words) = player.sendMessage(messageLine(text(words)))

    private companion object {
        val PLACEHOLDER = Regex("\\{([A-Za-z0-9_-]+)}")
        val VALUE = Regex("<(v\\d+)>")
    }
}

/** The messages a menu writes with: [Words] for its items, and chat lines to the player who clicked. */
class MenuMessages(private val service: MessageService) : LabelSource<Words> {

    fun get(key: String, vararg values: Pair<String, Any?>): Words = Words.of(key, *values)

    override fun getRaw(key: String): Words = Words.of(key)

    override fun asIs(text: String): Words = Words.plain(text)

    /** [key] as item lore: one line for each line of its text. */
    fun lines(key: String, vararg values: Pair<String, Any?>): Words = Words.of(key, *values)

    fun dateTime(time: Instant): Words = Words { it.value(HistoryText.dateTime(it.messages, it.reader, time)) }

    fun dateTime(time: ZonedDateTime): Words = Words { it.value(HistoryText.dateTime(it.messages, it.reader, time)) }

    fun age(time: Instant): Words = Words { it.value(HistoryText.age(it.messages, it.reader, time)) }

    fun contents(data: PlayerData): Words = Words { it.value(HistoryText.contents(it.messages, it.reader, data)) }

    fun deathCause(record: DeathRecord): Words = Words { it.value(HistoryText.deathCause(it.messages, it.reader, record)) }

    /** The message [key] in [player]'s chat, one line for each line of its text. */
    fun sendRaw(player: Player, key: String, vararg values: Pair<String, Any?>) {
        service.sendRaw(player, key, *Array(values.size) { i ->
            val (name, value) = values[i]
            name to if (value is Words) Writing(service, player).plain(value) else value.toString()
        })
    }

    /** [words] in the configured language, without formatting: for a file. */
    fun plain(words: Words): String = Writing(service, null).plain(words)

    /** The message [key] as [player] reads it, without formatting. */
    fun text(player: Player, key: String): String = Writing(service, player).plain(Words.of(key))

    /** [words] as one line in [player]'s chat. */
    fun say(player: Player, words: Words) = Writing(service, player).say(player, words)

    fun describe(player: Player, error: Throwable?): String = service.describe(player, error)
}
