package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.LabelSource
import sh.pcx.ashlar.inventories.internal.util.Localized
import sh.pcx.ashlar.inventories.internal.util.applyPlaceholders
import sh.pcx.ashlar.inventories.internal.util.miniMessage
import sh.pcx.ashlar.inventories.internal.util.toComponent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.platform.sendMessage
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform

/**
 * Service for handling message formatting and sending using MiniMessage.
 *
 * Messages sent to someone ([send], [sendRaw], [broadcast], the admin notices) are in that
 * recipient's language when per-player-language is on and a translation exists for their client's
 * language; otherwise, and for text built without a recipient ([get]), in the configured
 * `language`. See [sh.pcx.ashlar.inventories.internal.config.MessagesConfig] for the fallback order.
 */
class MessageService(private val plugin: PluginContext) : LabelSource<String> {

    private val config get() = plugin.configManager.messagesConfig

    /**
     * Gets the configured prefix.
     */
    val prefix: Component get() = config.prefixFor(null).toComponent()

    /**
     * Gets a raw message string by key.
     */
    override fun getRaw(key: String): String = config.getMessage(key)

    override fun asIs(text: String): String = text

    /** The raw text of [key] in [recipient]'s language. */
    fun getRawFor(recipient: CommandSender?, key: String): String = config.getMessage(key, localeOf(recipient))

    /**
     * The client language of [recipient] when messages follow it (a player, per-player-language
     * on), null otherwise. Read on the recipient's thread, as sending to them is.
     */
    fun localeOf(recipient: CommandSender?): String? {
        if (recipient !is Player || !config.perPlayer) return null
        return try {
            ServerPlatform.bridge.locale(recipient)
        } catch (e: RuntimeException) {
            null
        }
    }

    /** [key] with [placeholders], in [recipient]'s language. */
    fun getFor(recipient: CommandSender?, key: String, vararg placeholders: Pair<String, String>): Component =
        format(config.getMessage(key, localeOf(recipient)), placeholders)

    /** [getFor] with the prefix of [recipient]'s language. */
    fun getWithPrefixFor(recipient: CommandSender?, key: String, vararg placeholders: Pair<String, String>): Component {
        val locale = localeOf(recipient)
        return Component.text()
            .append(config.prefixFor(locale).toComponent())
            .append(format(config.getMessage(key, locale), placeholders))
            .build()
    }

    /** [text] is MiniMessage from the messages files; placeholder values are plain text. */
    private fun format(text: String, placeholders: Array<out Pair<String, String>>): Component =
        miniMessage.deserialize(applyPlaceholders(text, placeholders))

    /**
     * Gets a formatted message component.
     *
     * @param key Message key
     * @param placeholders Placeholder replacements
     * @return Formatted Component
     */
    fun get(key: String, vararg placeholders: Pair<String, String>): Component =
        format(config.getMessage(key), placeholders)

    /**
     * [key] as lines, split where its text has a line break, each with [placeholders]: the lore
     * of a menu item. In the configured `language`, as menus are built before they have a viewer.
     */
    fun lines(key: String, vararg placeholders: Pair<String, String>): List<Component> =
        config.getMessage(key).split('\n').map { format(it, placeholders) }

    /**
     * Gets a formatted message with prefix.
     */
    fun getWithPrefix(key: String, vararg placeholders: Pair<String, String>): Component {
        return getWithPrefixFor(null, key, *placeholders)
    }

    /**
     * Sends a message to a CommandSender.
     *
     * @param sender The recipient
     * @param key Message key
     * @param placeholders Placeholder replacements
     */
    fun send(sender: CommandSender, key: String, vararg placeholders: Pair<String, String>) {
        sender.sendMessage(getWithPrefixFor(sender, key, *placeholders))
    }

    /**
     * Sends a message without prefix, one chat message per line: where the text of [key] has a
     * line break the next line is sent on its own, as with [lines]. Placeholder values are not split.
     */
    fun sendRaw(sender: CommandSender, key: String, vararg placeholders: Pair<String, String>) {
        config.getMessage(key, localeOf(sender)).split('\n').forEach { line ->
            sender.sendMessage(format(line, placeholders))
        }
    }

    /** One text of a line made of several: its key and what goes into it. */
    class TextPart(val key: String, vararg val placeholders: Pair<String, String>)

    /** [parts] as one chat line; with [hover], that plain text shows while the mouse is on it. */
    fun sendJoined(sender: CommandSender, parts: List<TextPart>, hover: String? = null) {
        val line = Component.text().append(parts.map { getFor(sender, it.key, *it.placeholders) })
        if (hover != null) line.hoverEvent(HoverEvent.showText(Component.text(hover)))
        sender.sendMessage(line.build())
    }

    /** A figure and its name: [style] is the key of the line, [label] that of the name. */
    fun sendFigure(sender: CommandSender, style: String, label: String, value: String) =
        sendRaw(sender, style, "label" to stripTags(getRawFor(sender, label)), "value" to value)

    /** An empty chat line, between parts of a longer answer. */
    fun blank(sender: CommandSender) = sender.sendMessage(Component.empty())

    /**
     * Broadcasts a message to all online players with a specific permission.
     */
    fun broadcast(permission: String, key: String, vararg placeholders: Pair<String, String>) {
        plugin.plugin.server.onlinePlayers
            .filter { it.hasPermission(permission) }
            .forEach { it.sendMessage(getWithPrefixFor(it, key, *placeholders)) }
    }

    /**
     * Broadcasts a message to all online players.
     */
    fun broadcastAll(key: String, vararg placeholders: Pair<String, String>) {
        plugin.plugin.server.onlinePlayers.forEach { it.sendMessage(getWithPrefixFor(it, key, *placeholders)) }
    }

    /**
     * Sends the message [key] to every online admin (`ashlar.inventories.admin`), each in their own
     * language. Callers decide whether the notification is wanted (admin-notifications and the like).
     */
    fun alertAdmins(key: String, vararg placeholders: Pair<String, String>) {
        plugin.plugin.server.onlinePlayers
            .filter { it.hasPermission("ashlar.inventories.admin") }
            .forEach { it.sendMessage(getWithPrefixFor(it, key, *placeholders)) }
    }

    /**
     * Sends an error notification to admins.
     */
    fun notifyAdmins(message: String) {
        if (!plugin.configManager.mainConfig.features.adminNotifications) return

        plugin.plugin.server.onlinePlayers
            .filter { it.hasPermission("ashlar.inventories.admin") }
            .forEach { it.sendMessage(getFor(it, "admin-error", "message" to message)) }
    }

    /**
     * [error] as one line of plain text for [recipient], to put into a message's `{error}`: a
     * [Localized] failure in the recipient's language, anything else by its own message (or
     * `error-unknown` when it has none). Null [error] reads as unknown too.
     */
    fun describe(recipient: CommandSender?, error: Throwable?): String = when {
        error is Localized ->
            PlainTextComponentSerializer.plainText().serialize(getFor(recipient, error.key, *error.placeholders))
        error?.message != null -> error.message!!
        else -> getRawFor(recipient, "error-unknown")
    }

    /**
     * Parses a MiniMessage string to Component.
     */
    fun parse(message: String): Component = miniMessage.deserialize(message)

    /**
     * Parses a MiniMessage string with placeholders, whose values are inserted as plain text.
     */
    fun parse(message: String, vararg placeholders: Pair<String, String>): Component = format(message, placeholders)

    /**
     * Strips MiniMessage tags from a string.
     */
    fun stripTags(message: String): String = miniMessage.stripTags(message)
}
