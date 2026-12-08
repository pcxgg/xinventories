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
        putAll(xinvImport())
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

    /** /xinv import. */
    private fun xinvImport(): Map<String, String> = mapOf(
        "import-mapping-usage" to "Usage: /xinv import mapping <plugin>",
        "import-help" to "Import data from other inventory plugins:\n\n  /xinv import detect\n    Detect available import sources\n\n  /xinv import preview <plugin>\n    Preview what will be imported (dry run)\n\n  /xinv import <plugin> [--confirm]\n    Import data from a plugin\n    Use --confirm to skip confirmation prompt\n\n  /xinv import mapping <plugin>\n    View or edit group mappings\n\n  /xinv import report\n    View last import report\n\nSupported plugins: {sources}",
        "import-available" to "Available: {sources}",
        "import-unknown-source" to "Unknown import source: {source}",
        "import-detect-none" to "No importable data sources detected.\nChecked for: {sources}",
        "import-detect-header" to "Detected import sources:\n",
        "import-detect-api" to "API available",
        "import-detect-files" to "File-based only",
        "import-detect-source" to "  {name} ({id})\n    Status: {status}\n    Players: {players}\n    Groups: {groups}",
        "import-detect-warnings" to "    Warnings:",
        "import-detect-warning" to "      - {warning}",
        "import-detect-footer" to "Use '/xinv import preview <plugin>' to preview an import",
        "import-preview-usage" to "Usage: /xinv import preview <plugin>",
        "import-source-no-data" to "Import source '{source}' is not available (no data found)",
        "import-source-unavailable" to "Import source '{source}' is not available",
        "import-preview-generating" to "Generating import preview for {source}...",
        "import-preview-failed" to "Failed to generate preview",
        "import-preview-next" to "\nTo import, run: /xinv import {source} --confirm\nTo edit mappings: /xinv import mapping {source}",
        "import-confirm-preview" to "\nImport Preview:\n  Source: {source}\n  Players to import: {players}\n  Players to skip: {skipped}\n  Groups: {groups}\n",
        "import-warnings-header" to "Warnings:",
        "import-list-entry" to "  - {text}",
        "import-confirm-hint" to "Add --confirm to execute the import:\n  /xinv import {source} --confirm",
        "import-starting" to "Starting import from {source}...\nThis may take a while for large datasets.",
        "import-complete" to "\nImport Complete!\n  Players imported: {imported}\n  Players skipped: {skipped}\n  Players failed: {failed}\n  Duration: {duration}ms",
        "import-errors-header" to "Errors ({count}):",
        "import-errors-more" to "  ... and {count} more errors",
        "import-warnings-count" to "Warnings ({count}):",
        "import-report-hint" to "Use '/xinv import report' for full details",
        "import-mapping-header" to "Group Mappings for {source}:",
        "import-mapping-columns" to "Source Group -> Target Group",
        "import-mapping-entry" to "  {group}{worlds} -> {target}",
        "import-mapping-file" to "\nEdit mappings in: plugins/xInventories/import-mapping.yml\n\nExample mapping file:\n  source: {source}\n  mappings:",
        "import-mapping-file-entry" to "    {group}: {group}",
        "import-mapping-file-options" to "  options:\n    overwriteExisting: false\n    importBalances: true",
        "import-mapping-created" to "Default mapping file created.",
        "import-report-none" to "No import has been run yet.",
    )
}
