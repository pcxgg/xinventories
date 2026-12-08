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
        putAll(xinvBulk())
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

    /** /xinv bulk. */
    private fun xinvBulk(): Map<String, String> = mapOf(
        "bulk-usage" to "<gold>Bulk Operations:\n<yellow>  /xinv bulk clear <group> [--confirm]\n<yellow>  /xinv bulk apply-template <group> <template> [--confirm]\n<yellow>  /xinv bulk reset-stats <group> [--confirm]\n<yellow>  /xinv bulk export <group> <file>\n<yellow>  /xinv bulk status\n<yellow>  /xinv bulk cancel <operation-id>",
        "bulk-unknown-operation" to "<red>Unknown bulk operation: {operation}",
        "bulk-progress" to "<gray>Progress: {processed}/{total} ({percent}%)",
        "bulk-result" to "<gray>  Processed: {players} players\n<green>  Success: {success}\n<red>  Failed: {failed}\n<gray>  Duration: {duration}ms",
        "bulk-group-not-found" to "<red>Group '{group}' not found.",
        "bulk-clear-usage" to "<red>Usage: /xinv bulk clear <group> [--confirm]",
        "bulk-clear-confirm" to "\n<red>WARNING: This will delete ALL inventory data for group '{group}'!\n<yellow>Run '/xinv bulk clear {group} --confirm' to proceed.\n<red>This cannot be undone!\n",
        "bulk-clear-starting" to "<yellow>Starting bulk clear operation for group '{group}'...",
        "bulk-clear-completed" to "<green>Bulk clear completed!",
        "bulk-clear-failed" to "<red>Bulk clear failed: {error}",
        "bulk-clear-cancelled" to "<yellow>Bulk clear was cancelled.",
        "bulk-template-usage" to "<red>Usage: /xinv bulk apply-template <group> <template> [--confirm]",
        "bulk-template-not-found" to "<red>Template '{template}' not found.",
        "bulk-template-confirm" to "\n<red>WARNING: This will apply template '{template}' to ALL players in group '{group}'!\n<yellow>Run '/xinv bulk apply-template {group} {template} --confirm' to proceed.\n",
        "bulk-template-starting" to "<yellow>Starting bulk template application for group '{group}'...",
        "bulk-template-completed" to "<green>Bulk template application completed!",
        "bulk-template-failed" to "<red>Bulk template application failed: {error}",
        "bulk-template-cancelled" to "<yellow>Bulk template application was cancelled.",
        "bulk-stats-usage" to "<red>Usage: /xinv bulk reset-stats <group> [--confirm]",
        "bulk-stats-confirm" to "\n<red>WARNING: This will reset health, hunger, XP for ALL players in group '{group}'!\n<yellow>Run '/xinv bulk reset-stats {group} --confirm' to proceed.\n",
        "bulk-stats-starting" to "<yellow>Starting bulk stats reset for group '{group}'...",
        "bulk-stats-completed" to "<green>Bulk stats reset completed!",
        "bulk-stats-failed" to "<red>Bulk stats reset failed: {error}",
        "bulk-stats-cancelled" to "<yellow>Bulk stats reset was cancelled.",
        "bulk-export-usage" to "<red>Usage: /xinv bulk export <group> <file>",
        "bulk-export-starting" to "<yellow>Starting bulk export for group '{group}'...",
        "bulk-export-completed" to "<green>Bulk export completed!\n<gray>  Exported: {players} players\n<gray>  File: {file}\n<gray>  Duration: {duration}ms",
        "bulk-export-failed" to "<red>Bulk export failed: {error}",
        "bulk-export-cancelled" to "<yellow>Bulk export was cancelled.",
        "bulk-status-none" to "<gray>No bulk operations currently running.",
        "bulk-status-header" to "<gold>Active Bulk Operations:",
        "bulk-status-entry" to "<yellow>  {id}: {operation} on '{group}'\n<gray>    Progress: {processed}/{total} ({percent}%)",
        "bulk-cancel-usage" to "<red>Usage: /xinv bulk cancel <operation-id>",
        "bulk-cancelled" to "<green>Operation '{id}' cancelled.",
        "bulk-cancel-not-found" to "<red>Operation '{id}' not found or already completed.",
    )
}
