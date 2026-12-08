package sh.pcx.xinventories.internal.config

/**
 * The built-in English text of the admin commands and menus, the same as their sections of
 * messages.yml: used when messages.yml lacks a key. [MessagesConfig.defaultMessages] adds these
 * to the player messages. A section per command or menu keeps each method small.
 */
internal object AdminMessageDefaults {

    fun all(): Map<String, String> = buildMap {
        putAll(menusSharedButtons())
    }

    /** Menus: shared buttons. */
    private fun menusSharedButtons(): Map<String, String> = mapOf(
        "gui-load-failed" to "<red>Could not load this menu; see the console.",
        "gui-back" to "<red>Back",
        "gui-close" to "<red>Close",
        "gui-previous-page" to "<yellow>Previous Page",
        "gui-next-page" to "<yellow>Next Page",
        "gui-current-page" to "Current page: {page}",
        "gui-confirm" to "<green>Confirm",
        "gui-cancel" to "<red>Cancel",
    )
}
