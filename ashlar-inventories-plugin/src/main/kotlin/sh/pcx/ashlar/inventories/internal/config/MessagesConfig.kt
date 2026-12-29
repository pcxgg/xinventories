package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.mortar.core.lang.Languages
import java.util.Locale

/**
 * Every message by key, in every language there is, with placeholders written `{from_group}`: what
 * [sh.pcx.ashlar.inventories.internal.service.MessageService] reads until its callers use
 * [sh.pcx.ashlar.inventories.internal.lang.Lang]. Made from Mortar's language files by [from].
 *
 * @property messages the English texts
 * @property languages the other languages
 * @property defaultLanguage the language of everyone whose own is not shown
 * @property perPlayer whether players see their client's language
 */
data class MessagesConfig(
    val prefix: String = DEFAULT_PREFIX,
    val messages: Map<String, String> = defaultMessages(),
    val languages: Map<String, Language> = emptyMap(),
    val defaultLanguage: String = ENGLISH,
    val perPlayer: Boolean = false
) {
    /** One translation: its prefix (null = English's) and messages. */
    data class Language(val prefix: String?, val messages: Map<String, String>)

    /**
     * The languages to try for a recipient whose client is set to [locale] ("de_de"), most
     * specific first: "de_de", "de", then the default language. English is always last and not listed.
     */
    fun languageChain(locale: String?): List<String> {
        val chain = ArrayList<String>(4)
        fun add(code: String) {
            if (code != ENGLISH && code !in chain && code in languages) chain += code
        }
        if (perPlayer && !locale.isNullOrBlank()) {
            val code = normalize(locale)
            // A player whose client is in English reads English, whatever the server's language is.
            if (code.substringBefore('_') == ENGLISH) return chain
            add(code)
            add(code.substringBefore('_'))
        }
        add(defaultLanguage)
        add(defaultLanguage.substringBefore('_'))
        return chain
    }

    /** The text of [key] for a recipient whose client is set to [locale] (null: the default language). */
    fun getMessage(key: String, locale: String? = null): String {
        for (code in languageChain(locale)) languages[code]?.messages?.get(key)?.let { return it }
        return messages[key] ?: "<red>Missing message: $key"
    }

    /** The prefix for a recipient whose client is set to [locale]. */
    fun prefixFor(locale: String? = null): String {
        for (code in languageChain(locale)) languages[code]?.prefix?.let { return it }
        return prefix
    }

    companion object {
        /** The language of the generated messages. */
        const val ENGLISH = "en"

        /** The translations that ship in the jar (`lang/<code>.yml`). */
        val BUNDLED_LANGUAGES = listOf("de", "es", "fr")

        private val index by lazy { LangGen.BUNDLE.bundleSpec().index() }

        /** The prefix as it ships. */
        val DEFAULT_PREFIX: String by lazy { index.prefix() }

        private val defaults: Map<String, String> by lazy {
            index.messages().mapValues { (key, entry) -> toBraces(entry.text(), placeholders(key)) }
        }

        /** "pt-BR" as "pt_br". */
        fun normalize(code: String): String = code.trim().replace('-', '_').lowercase(Locale.ROOT)

        /** The generated English texts. */
        fun defaultMessages(): Map<String, String> = defaults

        /** The placeholders of the message [key] as Mortar writes them (`from-group`); empty for an unknown key. */
        internal fun placeholders(key: String): Set<String> =
            index.messages()[key]?.placeholders()?.mapTo(LinkedHashSet()) { it.name() } ?: emptySet()

        /** Whether the plugin has a message [key] today. */
        internal fun isKey(key: String): Boolean = key in index.messages()

        /** The messages of [languages], Mortar's language files with the bundled translations. */
        fun from(languages: Languages): MessagesConfig {
            val codes = (languages.report().languages() + BUNDLED_LANGUAGES).filter { it != ENGLISH }.toSortedSet()
            fun texts(code: String): Map<String, String> = index.messages().keys.associateWith { key ->
                toBraces(languages.text(key, code) ?: "", placeholders(key))
            }
            return MessagesConfig(
                prefix = languages.text("prefix", ENGLISH) ?: DEFAULT_PREFIX,
                messages = texts(ENGLISH),
                languages = codes.associateWith { Language(languages.text("prefix", it), texts(it)) },
                defaultLanguage = languages.serverLanguage(),
                perPlayer = languages.perPlayer()
            )
        }

        private val tag = Regex("""(\\?)<([a-z0-9][a-z0-9-]*)>""")

        /**
         * A Mortar text as the old code reads it: `<from-group>` as `{from_group}`, and the
         * backslash of a `\<player>` that is only shown (a usage line) gone, since MiniMessage
         * shows a tag it does not know as it is written and some callers use the text itself.
         */
        fun toBraces(text: String, placeholders: Set<String>): String = tag.replace(text) { match ->
            val name = match.groupValues[2]
            when {
                match.groupValues[1].isEmpty() && name in placeholders -> "{" + name.replace('-', '_') + "}"
                match.groupValues[1].isNotEmpty() && name !in sh.pcx.mortar.model.lang.MiniTags.STANDARD -> "<$name>"
                else -> match.value
            }
        }

        private val anyTag = Regex("""(?<!\\)<(/?)([!?]?[#a-zA-Z0-9_-]+)((?::[^<>]*)?)>""")
        private val braces = Regex("""\{([a-z0-9_-]+)}""")

        /** A text of a messages.yml file in Mortar's form; the reverse of [toBraces]. */
        fun fromBraces(text: String, placeholders: Set<String>): String {
            val escaped = anyTag.replace(text) { match ->
                val name = match.groupValues[2].trimStart('!', '?').lowercase(Locale.ROOT)
                if (name.startsWith("#") || name in sh.pcx.mortar.model.lang.MiniTags.STANDARD) match.value else "\\" + match.value
            }
            return braces.replace(escaped) { match ->
                val name = match.groupValues[1].replace('_', '-')
                if (name in placeholders) "<$name>" else match.value
            }
        }
    }
}
