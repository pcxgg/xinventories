package sh.pcx.ashlar.inventories.internal.util

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage

/**
 * MiniMessage instance for text parsing.
 */
val miniMessage: MiniMessage = MiniMessage.miniMessage()

/**
 * Parses a MiniMessage string into a Component.
 */
fun String.toComponent(): Component = miniMessage.deserialize(this)

private val placeholderPattern = Regex("\\{([^{}\\s]+)}")

/**
 * [template] with every `{name}` from [placeholders] replaced by its value as plain text: tags in
 * a value are escaped, so a player name, lock reason or item name containing `<click:...>` or
 * `<red>` shows those characters and never becomes formatting or a click event. One pass, so a
 * value that contains another `{name}` is not substituted again. Unknown names stay as they are.
 */
fun applyPlaceholders(template: String, placeholders: Array<out Pair<String, String>>): String {
    if (placeholders.isEmpty()) return template
    val values = HashMap<String, String>(placeholders.size * 2)
    placeholders.forEach { (key, value) -> values.putIfAbsent(key, value) }
    return placeholderPattern.replace(template) { match ->
        values[match.groupValues[1]]?.let(::escapeMiniMessage) ?: match.value
    }
}

/**
 * [text] escaped so MiniMessage shows it as written: `<` and `\` get a backslash. (MiniMessage's
 * own escapeTags leaves a trailing backslash alone, which then escapes the template's next tag.)
 */
fun escapeMiniMessage(text: String): String {
    if (text.none { it == '<' || it == '\\' }) return text
    val out = StringBuilder(text.length + 8)
    for (c in text) {
        if (c == '<' || c == '\\') out.append('\\')
        out.append(c)
    }
    return out.toString()
}

/**
 * Parses a MiniMessage string with placeholders. The template is MiniMessage; placeholder values
 * are inserted as plain text (see [applyPlaceholders]).
 */
fun String.toComponent(vararg placeholders: Pair<String, String>): Component =
    miniMessage.deserialize(applyPlaceholders(this, placeholders))

/**
 * Converts bytes to a human-readable size string.
 */
fun Long.toReadableSize(): String {
    val units = arrayOf("B", "KB", "MB", "GB")
    var size = this.toDouble()
    var unitIndex = 0

    while (size >= 1024 && unitIndex < units.lastIndex) {
        size /= 1024
        unitIndex++
    }

    return "%.2f %s".format(size, units[unitIndex])
}

/**
 * Clamps a value between min and max.
 */
fun <T : Comparable<T>> T.clamp(min: T, max: T): T = when {
    this < min -> min
    this > max -> max
    else -> this
}

/**
 * Returns true if the string is a valid regex pattern.
 */
fun String.isValidRegex(): Boolean = try {
    Regex(this)
    true
} catch (e: Exception) {
    false
}
