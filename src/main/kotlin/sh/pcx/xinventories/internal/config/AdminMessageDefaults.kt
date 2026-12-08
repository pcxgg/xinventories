package sh.pcx.xinventories.internal.config

/**
 * The built-in English text of the admin commands and menus, the same as their sections of
 * messages.yml: used when messages.yml lacks a key. [MessagesConfig.defaultMessages] adds these
 * to the player messages. A section per command or menu keeps each method small.
 */
internal object AdminMessageDefaults {

    fun all(): Map<String, String> = buildMap {
        putAll(menusSharedButtons())
        putAll(commandHelpXinvHelp())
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

    /** Command help (/xinv help). */
    private fun commandHelpXinvHelp(): Map<String, String> = mapOf(
        "help-header" to "<color:#5e4fa2>  ◆ <bold>x</bold></color><bold><color:#9e7bb5>Inventories</color></bold><gray> Commands",
        "help-category-core" to "Core",
        "help-category-management" to "Management",
        "help-category-data" to "Data",
        "help-category-groups" to "Groups",
        "help-category-utilities" to "Utilities",
        "help-category-import-export" to "Import/Export",
        "help-category-admin" to "Admin",
        "help-category-service" to "PCX Service",
        "help-category-other" to "Other",
        "help-previous" to "< Prev",
        "help-next" to "Next >",
        "help-go-to-page" to "Go to page {page}",
        "help-page" to "Page {page}/{pages}",
        "help-tip" to "<gray>  Tip: <color:#5dade2><underlined>Click</underlined></color> commands to use them",
        "help-permission" to "<dark_gray>Permission: <gray>{permission}",
        "help-click-to-run" to "<green>▶ Click to run",
    )
}
