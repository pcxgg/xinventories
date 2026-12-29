package sh.pcx.ashlar.inventories.internal.util

/**
 * A failure whose text reaches a player or an admin, in chat or in a menu: the message [key] in the
 * messages files and its [placeholders], so the reader sees it in their own language
 * ([sh.pcx.ashlar.inventories.internal.service.MessageService.describe]). The exception's message stays
 * the English text, for the console and for API callers, who get it from a failed [Result].
 */
interface Localized {
    val key: String
    val placeholders: Array<out Pair<String, String>>
}

/** A [Localized] failure of state (a player gone offline, a merge that expired), as [IllegalStateException]. */
class LocalizedException(
    override val key: String,
    english: String,
    override vararg val placeholders: Pair<String, String>,
    cause: Throwable? = null
) : IllegalStateException(english, cause), Localized

/** A [Localized] failure of what was asked for (an unknown group, a bad pattern), as [IllegalArgumentException]. */
class LocalizedArgumentException(
    override val key: String,
    english: String,
    override vararg val placeholders: Pair<String, String>,
    cause: Throwable? = null
) : IllegalArgumentException(english, cause), Localized
