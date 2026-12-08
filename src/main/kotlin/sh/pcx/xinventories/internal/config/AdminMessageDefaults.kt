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
        putAll(xinvSync())
        putAll(xinvDebug())
        putAll(xinvAudit())
        putAll(xinvGui())
        putAll(xinvImportjson())
        putAll(xinvLock())
        putAll(xinvBalance())
        putAll(xinvStats())
        putAll(xinvItemformat())
        putAll(xinvExportAndMerge())
        putAll(xinvWhoami())
        putAll(xinvConditions())
        putAll(xinvConvertReloadUnlockAndVault())
        putAll(menuMain())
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

    /** /xinv sync. */
    private fun xinvSync(): Map<String, String> = mapOf(
        "sync-not-enabled" to "<red>Network sync is not enabled or not connected.\n<gray>Enable sync in config.yml under the 'sync' section.",
        "sync-unknown-action" to "<red>Unknown action: {action}\n<gray>Usage: {usage}",
        "sync-holder-this-server" to "<green>{server} (this server)",
        "sync-holder-other" to "<yellow>{server}",
        "sync-holder-unknown" to "unknown",
        "sync-status" to "<gold><bold>=== xInventories Sync Status ===</bold></gold>\n\n<gray>Server ID: <white>{server}\n<gray>Status: <green>Connected\n<gray>Connected Servers: <white>{servers}\n<gray>Messages Sent: <white>{sent}\n<gray>Messages Received: <white>{received}\n<gray>Lock Conflicts: <white>{conflicts}",
        "sync-last-heartbeat" to "<gray>Last Heartbeat: <white>{time}",
        "sync-status-config" to "\n<gray>Redis: <white>{host}:{port}\n<gray>Channel: <white>{channel}\n<gray>Heartbeat Interval: <white>{interval}s",
        "sync-servers-header" to "<gold><bold>=== Connected Servers ({count}) ===</bold></gold>\n",
        "sync-servers-none" to "<gray>No other servers detected.\n<gray>(This server: {server})",
        "sync-servers-this" to "<green>• {server} <gray>(this server)",
        "sync-servers-healthy" to "<green>• {server} <gray>- {players} players, last seen {seen}",
        "sync-servers-unhealthy" to "<red>✗ {server} <gray>- {players} players, last seen {seen}",
        "sync-seconds-ago" to "{count}s ago",
        "sync-minutes-ago" to "{count}m ago",
        "sync-hours-ago" to "{count}h ago",
        "sync-locks-header" to "<gold><bold>=== Active Player Locks ===</bold></gold>\n",
        "sync-locks-none" to "<gray>No players are currently locked.",
        "sync-locks-entry" to "<gray>• {player} - locked by ",
        "sync-lock-usage" to "<red>Usage: /xinv sync lock <player>",
        "sync-player-not-found" to "<red>Player '{player}' not found.",
        "sync-lock-status-locked" to "<gold><bold>=== Lock Status: {player} ===</bold></gold>\n\n<gray>UUID: <white>{uuid}\n<gray>Locked: <green>Yes",
        "sync-lock-status-unlocked" to "<gold><bold>=== Lock Status: {player} ===</bold></gold>\n\n<gray>UUID: <white>{uuid}\n<gray>Locked: <red>No",
        "sync-lock-held-by" to "<gray>Held by: ",
        "sync-unlock-no-permission" to "<red>You don't have permission to force unlock players.",
        "sync-unlock-usage" to "<red>Usage: /xinv sync unlock <player>",
        "sync-unavailable" to "<red>Sync service is not available.",
        "sync-unlock-not-locked" to "<gray>Player {player} is not locked.",
        "sync-unlocked" to "<green>Force released lock for {player} ({uuid})",
        "sync-invalidate-usage" to "<red>Usage: /xinv sync invalidate <player>",
        "sync-invalidated" to "<green>Invalidated cache for {player} ({uuid}) across all servers",
        "sync-stats" to "<gold><bold>=== Sync Statistics ===</bold></gold>\n\n<gray>Messages Published: <white>{published}\n<gray>Messages Received: <white>{received}\n<gray>Locks Acquired: <white>{acquired}\n<gray>Locks Released: <white>{released}\n<gray>Lock Conflicts: <white>{conflicts}\n<gray>Connected Servers: <white>{servers}",
    )

    /** /xinv debug. */
    private fun xinvDebug(): Map<String, String> = mapOf(
        "debug-info-header" to "<gold><bold>=== xInventories Debug Info ===",
        "debug-version" to "<gray>Version: <white>{version}",
        "debug-storage-type" to "<gray>Storage Type: <white>{type}",
        "debug-cache-enabled" to "<gray>Cache Enabled: <white>{enabled}",
        "debug-groups" to "<gray>Groups: <white>{count}",
        "debug-default-group" to "<gray>Default Group: <white>{group}",
        "debug-online-players" to "<gray>Online Players: <white>{count}",
        "debug-cache-size" to "<gray>Cache Size: <white>{size}/{max}",
        "debug-cache-hit-rate" to "<gray>Cache Hit Rate: <white>{rate}%",
        "debug-storage-entries" to "<gray>Storage Entries: <white>{count}",
        "debug-storage-size" to "<gray>Storage Size: <white>{size}",
        "debug-storage-healthy" to "<gray>Storage Health: <green>Healthy",
        "debug-storage-unhealthy" to "<gray>Storage Health: <red>Unhealthy",
        "debug-specify-player" to "<red>Specify a player name.",
        "debug-player-not-found" to "<red>Player not found.",
        "debug-player-header" to "<gold><bold>=== Player Debug: {player} ===",
        "debug-uuid" to "<gray>UUID: <white>{uuid}",
        "debug-world" to "<gray>World: <white>{world}",
        "debug-gamemode" to "<gray>GameMode: <white>{gamemode}",
        "debug-current-group" to "<gray>Current Group: <white>{group}",
        "debug-bypass" to "<gray>Has Bypass: <white>{bypass}",
        "debug-snapshot-group" to "<gray>Snapshot Group: <white>{group}",
        "debug-snapshot-gamemode" to "<gray>Snapshot GameMode: <white>{gamemode}",
        "debug-snapshot-items" to "<gray>Snapshot Items: <white>{count}",
        "debug-snapshot-time" to "<gray>Snapshot Time: <white>{time}",
        "debug-snapshot-none" to "<gray>Active Snapshot: <red>none",
        "debug-world-group" to "<gray>World Group: <white>{group}",
        "debug-separate-gamemodes" to "<gray>Separate GM Inventories: <white>{value}",
        "debug-storage-header" to "<gold><bold>=== Storage Debug Info ===",
        "debug-type" to "<gray>Type: <white>{type}",
        "debug-location" to "<gray>Location: <white>{path}",
        "debug-file" to "<gray>File: <white>{file}",
        "debug-table-prefix" to "<gray>Table prefix: <white>{prefix}",
        "debug-host" to "<gray>Host: <white>{host}:{port}",
        "debug-database" to "<gray>Database: <white>{database}",
        "debug-pool-size" to "<gray>Pool Size: <white>{size}",
        "debug-total-entries" to "<gray>Total Entries: <white>{count}",
        "debug-unique-players" to "<gray>Unique Players: <white>{count}",
        "debug-health-healthy" to "<gray>Health: <green>Healthy",
        "debug-health-unhealthy" to "<gray>Health: <red>Unhealthy",
        "debug-dirty-entries" to "<gray>Cache Dirty Entries: <white>{count}",
    )

    /** /xinv audit. */
    private fun xinvAudit(): Map<String, String> = mapOf(
        "audit-disabled" to "<red>Audit logging is not enabled.",
        "audit-usage" to "<gold>Audit Commands:\n<yellow>  /xinv audit <player> [--limit 50]\n<gray>    View audit log for a player\n<yellow>  /xinv audit search <action> [--from date] [--to date]\n<gray>    Search by action type\n<yellow>  /xinv audit export <file> [--from date] [--to date]\n<gray>    Export audit log to CSV\n<yellow>  /xinv audit stats\n<gray>    View audit log statistics",
        "audit-player-not-found" to "<red>Player '{player}' not found.",
        "audit-player-none" to "<gray>No audit entries found for {player}.",
        "audit-player-header" to "<gold>Audit Log for {player} ({count} entries):",
        "audit-search-usage" to "<red>Usage: /xinv audit search <action> [--from date] [--to date]\n<gray>Actions: {actions}",
        "audit-unknown-action" to "<red>Unknown action: {action}\n<gray>Valid actions: {actions}",
        "audit-search-none" to "<gray>No audit entries found for action {action}.",
        "audit-search-header" to "<gold>Search Results for {action} ({count} entries):",
        "audit-export-usage" to "<red>Usage: /xinv audit export <file> [--from date] [--to date]",
        "audit-export-no-permission" to "<red>You don't have permission to export audit logs.",
        "audit-export-none" to "<gray>No audit entries found in the specified range.",
        "audit-exported" to "<green>Exported {count} audit entries to {file}",
        "audit-export-failed" to "<red>Failed to export audit log.",
        "audit-enabled" to "enabled",
        "audit-disabled-word" to "disabled",
        "audit-stats" to "<gold>Audit Log Statistics:\n<gray>  Total entries: {count}\n<gray>  Storage size: {size}\n<gray>  Retention: {days} days\n<gray>  Log views: {views}\n<gray>  Log saves: {saves}",
        "audit-entry" to "<gray>[{time}] <yellow>{actor}</yellow> <green>{action}</green> <aqua>{target}",
        "audit-entry-destructive" to "<gray>[{time}] <yellow>{actor}</yellow> <red>{action}</red> <aqua>{target}",
        "audit-entry-group" to "<gray> in <white>{group}",
    )

    /** /xinv gui. */
    private fun xinvGui(): Map<String, String> = mapOf(
        "guicmd-players-only" to "This command can only be used by players.",
        "guicmd-unknown-subcommand" to "<red>Unknown subcommand: {sub}",
        "guicmd-usage" to "<gray>Usage: {usage}",
        "guicmd-available" to "<gray>Available: {list}",
        "guicmd-no-permission-templates" to "<red>You don't have permission to manage templates.",
        "guicmd-no-permission-groups" to "<red>You don't have permission to browse groups.",
        "guicmd-no-permission-bulk" to "<red>You don't have permission to use bulk operations.",
        "guicmd-no-permission-search" to "<red>You don't have permission to search inventories.",
        "guicmd-search-name-usage" to "<red>Usage: /xinv gui search name <text>",
        "guicmd-search-material-usage" to "<red>Usage: /xinv gui search material <material>",
        "guicmd-unknown-material" to "<red>Unknown material: {material}",
        "guicmd-search-enchantment-usage" to "<red>Usage: /xinv gui search enchantment <enchantment>",
        "guicmd-unknown-enchantment" to "<red>Unknown enchantment: {enchantment}",
        "guicmd-unknown-search-type" to "<red>Unknown search type: {type}",
        "guicmd-search-types" to "<gray>Available: name, material, enchantment",
        "guicmd-no-permission-editor" to "<red>You don't have permission to edit inventories.",
        "guicmd-editor-usage" to "<red>Usage: /xinv gui editor <player> [group]",
        "guicmd-player-not-found" to "<red>Player '{player}' not found.",
        "guicmd-group-not-found" to "<red>Group '{group}' not found.",
        "guicmd-no-permission-versions" to "<red>You don't have permission to view versions.",
        "guicmd-versions-usage" to "<red>Usage: /xinv gui versions <player> [group]",
        "guicmd-no-permission-deaths" to "<red>You don't have permission to view death records.",
        "guicmd-deaths-usage" to "<red>Usage: /xinv gui deaths <player>",
        "guicmd-no-permission-compare" to "<red>You don't have permission to compare inventories.",
        "guicmd-compare-usage" to "<red>Usage: /xinv gui compare <player1> <player2>",
    )

    /** /xinv importjson. */
    private fun xinvImportjson(): Map<String, String> = mapOf(
        "importjson-version" to "  Version: {version}",
        "importjson-players" to "  Players: {count}",
        "importjson-group" to "  Group: {group}",
        "importjson-warnings" to "Warnings:",
        "importjson-list-entry" to "  - {text}",
        "importjson-valid" to "File is valid and ready for import.",
        "importjson-errors" to "Errors:",
        "importjson-errors-count" to "Errors ({count}):",
        "importjson-errors-more" to "  ... and {count} more",
        "importjson-help" to "Import inventory data from JSON:\n\n  /xinv importjson <player> <file> [group] [--overwrite]\n    Import data for a specific player\n    Use --overwrite to replace existing data\n\n  /xinv importjson bulk <file> [group] [--overwrite]\n    Import a bulk export file (multiple players)\n\n  /xinv importjson validate <file>\n    Validate a file without importing\n\nFiles are read from: plugins/xInventories/exports/\nOr specify an absolute path",
    )

    /** /xinv lock. */
    private fun xinvLock(): Map<String, String> = mapOf(
        "lock-disabled" to "<red>Inventory locking is disabled in config.",
        "lock-list-none" to "<yellow>No players are currently locked.",
        "lock-list-header" to "<dark_gray>=== <gold><bold>Locked Players ({count})</bold></gold> ===",
        "lock-by-system" to "System",
        "lock-list-entry" to "<dark_gray>  - <white>{player}</white><gray> by <aqua>{by}</aqua> (<yellow>{time}</yellow>)",
        "lock-list-reason" to "<dark_gray>    Reason: <gray>{reason}",
        "lock-player-not-found" to "<red>Player '{player}' not found.",
        "lock-status-unlocked" to "<white>{player}<green> is not locked.",
        "lock-status-locked" to "<white>{player}<gray> is <red><bold>LOCKED</bold></red>\n<gray>  Locked by: <aqua>{by}\n<gray>  Expires: <yellow>{time}\n<gray>  Scope: <white>{scope}",
        "lock-reason" to "<gray>  Reason: <white>{reason}",
        "lock-already-locked" to "<white>{player}<red> is already locked.",
        "lock-failed" to "<red>Failed to lock inventory (may have been cancelled).",
        "lock-locked" to "<green>Locked inventory for <white><bold>{player}</bold></white>\n<gray>  Duration: <yellow>{time}",
    )

    /** /xinv balance. */
    private fun xinvBalance(): Map<String, String> = mapOf(
        "balance-usage" to "Usage: {usage}",
        "balance-set-usage" to "Usage: /xinv balance set <player> <group> <amount>",
        "balance-transfer-usage" to "Usage: /xinv balance transfer <player> <from> <to> <amount>",
        "balance-player-set-usage" to "Usage: /xinv balance <player> set <group> <amount>",
        "balance-player-transfer-usage" to "Usage: /xinv balance <player> transfer <from> <to> <amount>",
        "balance-own-group" to "{amount} in group '{group}'",
        "balance-player-group" to "{player}'s balance in '{group}': {amount}",
        "balance-none" to "No balances found.",
        "balance-own-header" to "Your balances:",
        "balance-player-header" to "{player}'s balances:",
        "balance-entry" to "  {group}: {amount}",
        "balance-total" to "  Total: {amount}",
        "balance-invalid-amount" to "Invalid amount. Must be a positive number.",
        "balance-set" to "Set {player}'s balance in '{group}' to {amount}",
        "balance-set-failed" to "Failed to set balance.",
        "balance-transferred" to "Transferred {amount} from '{from}' to '{to}' for {player}",
        "balance-transfer-failed" to "Failed to transfer. Insufficient funds or invalid groups.",
    )

    /** /xinv stats. */
    private fun xinvStats(): Map<String, String> = mapOf(
        "stats-header" to "<aqua><bold>  xInventories </bold></aqua><white>Statistics",
        "stats-heading-general" to "<gold><bold>General",
        "stats-heading-storage" to "<gold><bold>Storage",
        "stats-heading-cache" to "<gold><bold>Cache",
        "stats-heading-performance" to "<gold><bold>Performance",
        "stats-heading-sync" to "<gold><bold>Sync",
        "stats-heading-audit" to "<gold><bold>Audit",
        "stats-details-hint" to "<gray>Use /xinv stats <cache|storage|performance> for details",
        "stats-heading-cache-statistics" to "<gold><bold>Cache Statistics",
        "stats-heading-cache-is-disabled" to "<red>Cache is disabled",
        "stats-heading-storage-statistics" to "<gold><bold>Storage Statistics",
        "stats-heading-performance-metrics" to "<gold><bold>Performance Metrics",
        "stats-heading-save-operations" to "<yellow>Save Operations",
        "stats-heading-load-operations" to "<yellow>Load Operations",
        "stats-heading-errors" to "<yellow>Errors",
        "stats-heading-throughput" to "<yellow>Throughput",
        "stats-enabled" to "Enabled",
        "stats-healthy" to "Healthy",
        "stats-unhealthy" to "Unhealthy",
        "stats-uptime" to "Uptime",
        "stats-online-players" to "Online Players",
        "stats-players-with-data" to "Players with Data",
        "stats-type" to "Type",
        "stats-size" to "Size",
        "stats-entries" to "Entries",
        "stats-hit-rate" to "Hit Rate",
        "stats-avg-save" to "Avg Save",
        "stats-avg-load" to "Avg Load",
        "stats-saves-min" to "Saves/min",
        "stats-loads-min" to "Loads/min",
        "stats-status" to "Status",
        "stats-server-id" to "Server ID",
        "stats-fill" to "Fill %",
        "stats-hit-count" to "Hit Count",
        "stats-miss-count" to "Miss Count",
        "stats-evictions" to "Evictions",
        "stats-dirty-entries" to "Dirty Entries",
        "stats-write-behind-delay" to "Write-Behind Delay",
        "stats-players" to "Players",
        "stats-groups" to "Groups",
        "stats-avg-entries-player" to "Avg Entries/Player",
        "stats-total" to "Total",
        "stats-per-minute" to "Per Minute",
        "stats-avg-time" to "Avg Time",
        "stats-min-time" to "Min Time",
        "stats-max-time" to "Max Time",
        "stats-total-errors" to "Total Errors",
        "stats-error-rate" to "Error Rate",
        "stats-ops-minute" to "Ops/Minute",
    )

    /** /xinv itemformat. */
    private fun xinvItemformat(): Map<String, String> = mapOf(
        "itemformat-verify-reading" to "Reading every stored record...",
        "itemformat-verify-records" to "Records: {count}",
        "itemformat-verify-format" to "  {format}: {count}",
        "itemformat-verify-partly" to "  with items that cannot be read: {count}",
        "itemformat-verify-unreadable" to "  not readable on this server: {count} (see the console)",
        "itemformat-unknown-format" to "Unknown format '{format}'. Usage: {usage}",
        "itemformat-cannot-write" to "{platform} cannot write the {format} format.",
        "itemformat-migrating" to "Backing up the stored records, then converting them to {format}...",
        "itemformat-not-converted" to "Not converted: {error}",
        "itemformat-backup" to "Backup: {backup}",
        "itemformat-migrated" to "Converted {converted}, already {format} {already}, saved meanwhile {meanwhile}, of {total}.",
        "itemformat-left" to "{count} record(s) left as they are; see the console.",
        "itemformat-new-saves" to "New saves still use {current}: set storage.item-format to {format} and reload to keep them in {format}.",
        "itemformat-usage" to "Usage: {usage}",
        "itemformat-status-setting" to "Item format (storage.item-format): {format}",
        "itemformat-status-written" to "New records are written as: {format}",
        "itemformat-status-none" to "No conversion on record.",
        "itemformat-status-converted" to ", {count} converted",
        "itemformat-status-left" to ", {count} left as they were",
        "itemformat-status-last" to "Last conversion: to {format} at {time}{converted}{left}",
        "itemformat-status-hint" to "/xinv itemformat verify reads every record; /xinv itemformat migrate converts them.",
    )

    /** /xinv export and merge. */
    private fun xinvExportAndMerge(): Map<String, String> = mapOf(
        "export-list-more" to "... and {count} more files",
        "export-directory" to "Export directory: {path}",
        "export-help" to "Export inventory data to JSON:\n\n  /xinv export <player> [group] [file]\n    Export a single player's inventory\n    Group defaults to player's current group if online\n\n  /xinv export all <group> [file]\n    Export all players in a group\n\n  /xinv export list\n    List available export files\n\nFiles are saved to: plugins/xInventories/exports/",
        "merge-help" to "Merge inventories between groups:\n\n  /xinv merge <player> <source> <target> [strategy] [--preview]\n    Merge player's inventory from source group to target group\n\n  Strategies:\n    combine     - Add items, stack where possible (default)\n    replace     - Replace target with source\n    keep_higher - Keep item with higher count per slot\n    manual      - Resolve conflicts manually via GUI\n\n  /xinv merge confirm\n    Confirm a pending merge operation\n\n  /xinv merge cancel\n    Cancel a pending merge operation\n\n  /xinv merge gui\n    Open merge preview GUI for manual resolution",
    )

    /** /xinv whoami. */
    private fun xinvWhoami(): Map<String, String> = mapOf(
        "whoami-status" to "<dark_gray>=== <gold><bold>Inventory Status</bold></gold> ===\n<gray>World: <white>{world}\n<gray>Group: <green><bold>{group}</bold></green>\n<gray>GameMode: <white>{gamemode}\n<gray>Reason: <aqua>{reason}",
        "whoami-conditions" to "\n<yellow>Condition Details:",
        "whoami-conditions-matched" to "<green>  Matched: <white>{conditions}",
        "whoami-conditions-failed" to "<red>  Failed: <white>{conditions}",
        "whoami-other-groups" to "\n<gray>Other matching groups (lower priority):",
        "whoami-other-group" to "<dark_gray>  - <yellow>{group}</yellow> (priority: {priority})",
        "whoami-locked" to "\n<red><bold>Inventory Locked: </bold><white>{reason}\n<gray>  Expires: <yellow>{time}",
        "whoami-no-reason" to "No reason given",
    )

    /** /xinv conditions. */
    private fun xinvConditions(): Map<String, String> = mapOf(
        "conditions-header" to "<gray>Conditions for group <gold><bold>{group}",
        "conditions-none" to "<yellow>  No conditions defined\n<gray>  Group uses world/pattern matching only",
        "conditions-logic-all" to "<gray>  Logic: <aqua>AND (all must match)",
        "conditions-logic-any" to "<gray>  Logic: <aqua>OR (any can match)",
        "conditions-permission" to "<gray>  Permission: <green>{permission}",
        "conditions-schedule" to "<gray>  Schedule:",
        "conditions-schedule-entry" to "<dark_gray>    {index}. <yellow>{start} - {end}",
        "conditions-schedule-entry-active" to "<dark_gray>    {index}. <yellow>{start} - {end}<green> (ACTIVE)",
        "conditions-cron" to "<gray>  Cron: <yellow>{cron}",
        "conditions-placeholders" to "<gray>  Placeholders:",
        "conditions-placeholder" to "<dark_gray>    - <light_purple>{condition}",
    )

    /** /xinv convert, reload, unlock and vault. */
    private fun xinvConvertReloadUnlockAndVault(): Map<String, String> = mapOf(
        "convert-types" to "Available types: {types}",
        "convert-same-type" to "Source and target storage types cannot be the same.",
        "convert-invalid-from" to "Invalid {type} configuration: {error}",
        "convert-invalid-to" to "Invalid {type} configuration: {error}",
        "convert-errors" to "{count} errors occurred during migration. Check console for details.",
        "convert-error" to "Error: {error}",
        "reload-storage-switched" to "Storage backend switched: {previous} -> {configured}",
        "reload-storage-switch-failed" to "Could not switch the storage backend: {error}",
        "vault-claimed-for" to "<green>Claimed {count} confiscated items for {player}",
        "vault-claimed" to "<green>Claimed {count} confiscated items",
        "vault-nothing" to "<yellow>You have no confiscated items to claim",
        "vault-count-self" to "<gold>You have {count} confiscated items",
        "vault-count-other" to "<gold>{player} has {count} confiscated items",
        "reload-problem" to "- {problem}",
        "unlock-not-locked" to "<white>{player}<yellow> is not locked.",
        "unlock-unlocked" to "<green>Unlocked inventory for <white><bold>{player}",
        "unlock-notify" to "<green>Your inventory has been unlocked.",
        "unlock-failed" to "<red>Failed to unlock inventory.",
    )

    /** Menu: main. */
    private fun menuMain(): Map<String, String> = mapOf(
        "gui-main-manage-groups" to "<aqua>Manage Groups",
        "gui-main-manage-groups-lore" to "View and edit inventory groups\n\nClick to open group management",
        "gui-main-manage-worlds" to "<green>Manage Worlds",
        "gui-main-manage-worlds-lore" to "Assign worlds to groups\n\nClick to open world management",
        "gui-main-player-management" to "<aqua>Player Management",
        "gui-main-player-management-lore" to "View and manage player inventories\n\nClick to browse players",
        "gui-main-storage-info" to "<light_purple>Storage Info",
        "gui-main-storage-info-lore" to "View storage statistics\nand system information",
        "gui-main-template-manager" to "<gold>Template Manager",
        "gui-main-template-manager-lore" to "Create and manage inventory templates\n\nTemplates can be applied to\nplayers or entire groups\n\nClick to open",
        "gui-main-group-browser" to "<yellow>Group Browser",
        "gui-main-group-browser-lore" to "Browse groups with player counts\n\nQuick actions for groups\nlike clear or apply templates\n\nClick to open",
        "gui-main-bulk-operations" to "<light_purple>Bulk Operations",
        "gui-main-bulk-operations-lore" to "Perform operations on all\nplayers in a group\n\nClear, apply templates,\nreset stats, or export\n\nClick to open",
        "gui-main-inventory-search" to "<aqua>Inventory Search",
        "gui-main-inventory-search-lore" to "Search for items across\nall player inventories\n\nFind by material, name,\nor enchantment\n\nClick to open",
        "gui-main-xinventories" to "<gold>xInventories",
        "gui-main-xinventories-lore" to "Per-world inventory management\n\nUse /xinv help for commands",
        "gui-main-tool-click" to "\nClick to open",
        "gui-main-title" to "<dark_aqua>xInventories Admin",
        "gui-main-lock-manager" to "<red>Lock Manager",
        "gui-main-lock-manager-lore" to "View, add and remove\ninventory locks",
        "gui-main-economy-overview" to "<gold>Economy Overview",
        "gui-main-economy-overview-lore" to "Balances per group\nand player",
        "gui-main-statistics" to "<yellow>Statistics",
        "gui-main-statistics-lore" to "Storage, cache and timing\nstatistics, and the audit log",
        "gui-main-backups" to "<blue>Backups",
        "gui-main-backups-lore" to "Create, restore and\ndelete backups",
        "gui-main-import" to "<green>Import",
        "gui-main-import-lore" to "Import from another\ninventory plugin",
        "gui-main-export" to "<aqua>Export",
        "gui-main-export-lore" to "Export player data\nto JSON files",
        "gui-main-shared-slots" to "<dark_green>Shared Slots",
        "gui-main-shared-slots-lore" to "Slots kept the same\nin every group",
        "gui-main-no-permission" to "<red>You don't have permission to open {menu}.",
        "gui-main-storage-info-chat" to "<gold>=== Storage Info ===\n<gray>Type: {type}\n<gray>Cache: {size}/{max}\n<gray>Hit Rate: {rate}%",
    )
}
