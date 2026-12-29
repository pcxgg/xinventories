package sh.pcx.ashlar.inventories.internal.config

/**
 * Messages configuration model: messages.yml (English, [messages] and [prefix]) plus the
 * translations in messages_<code>.yml ([languages], by lower-case code such as "de" or "pt_br").
 *
 * A message is looked up in the recipient's language (when [perPlayer] is on), then in
 * [defaultLanguage], then in English; a translation that lacks a key falls back that way, and a key
 * missing everywhere shows a visible marker.
 */
data class MessagesConfig(
    val prefix: String = "<gradient:#5e4fa2:#9e7bb5><bold>xInventories</bold></gradient> <dark_gray>\u00bb</dark_gray> ",
    val messages: Map<String, String> = defaultMessages(),
    val languages: Map<String, Language> = emptyMap(),
    val defaultLanguage: String = ENGLISH,
    val perPlayer: Boolean = false
) {
    /** One messages_<code>.yml: its prefix (null = English's) and messages. */
    data class Language(val prefix: String?, val messages: Map<String, String>)

    /** The file read for each language code ([files]) and the files that name a language already read ([ignored]). */
    data class LanguageFileChoice(val files: Map<String, String>, val ignored: List<String>)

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
            add(code)
            add(code.substringBefore('_'))
        }
        add(defaultLanguage)
        add(defaultLanguage.substringBefore('_'))
        return chain
    }

    companion object {
        /** messages.yml's language. */
        const val ENGLISH = "en"

        /** "de_DE", "de-DE" -> "de_de". */
        fun normalize(code: String): String = code.trim().replace('-', '_').lowercase(java.util.Locale.ROOT)

        /** A translation's file name: `messages_<code>.yml`, any spelling of [code] read as `de_de`. */
        val LANGUAGE_FILE = Regex("messages_([A-Za-z]{2,3}(?:[_-][A-Za-z0-9]{2,8})?)\\.yml")

        /** The one file name a language is saved under: "pt-BR" -> "messages_pt_br.yml". */
        fun fileName(code: String): String = "messages_${normalize(code)}.yml"

        /** The language a file name holds ("messages_pt-BR.yml" -> "pt_br"), null when it is not a translation. */
        fun codeOf(fileName: String): String? = LANGUAGE_FILE.matchEntire(fileName)?.let { normalize(it.groupValues[1]) }

        /**
         * Which file to read for each language among [fileNames]. When more than one file claims a
         * language (messages_pt-br.yml and messages_pt_br.yml), the one named by [fileName] wins,
         * else the first by name; the others are returned in [LanguageFileChoice.ignored].
         */
        fun chooseLanguageFiles(fileNames: Collection<String>): LanguageFileChoice {
            val chosen = linkedMapOf<String, String>()
            val ignored = mutableListOf<String>()
            fileNames.mapNotNull { name -> codeOf(name)?.let { it to name } }
                .groupBy({ it.first }, { it.second })
                .toSortedMap()
                .forEach { (code, names) ->
                    val sorted = names.sorted()
                    val winner = sorted.firstOrNull { it == fileName(code) } ?: sorted.first()
                    chosen[code] = winner
                    sorted.filter { it != winner }.forEach { ignored += it }
                }
            return LanguageFileChoice(chosen, ignored)
        }

        fun defaultMessages(): Map<String, String> = mapOf(
            // General
            "no-permission" to "<red>You don't have permission to do this.",
            "player-not-found" to "<red>Player <aqua>{player}</aqua> not found.",
            "player-not-online" to "<red>Player <aqua>{player}</aqua> is not online.",
            "invalid-syntax" to "<red>Invalid syntax. Usage: <aqua>{usage}</aqua>",
            "player-only" to "<red>This command can only be run by players.",
            "world-not-found" to "<red>World <aqua>{world}</aqua> not found.",
            "reloaded" to "<green>Configuration reloaded successfully!",
            "reload-failed" to "<red>Failed to reload configuration. Check console for errors.",
            "unknown-command" to "<red>Unknown command: <aqua>{command}</aqua>. Use <aqua>/xinv</aqua> for help.",
            "command-error" to "<red>An error occurred while executing the command.",

            // Inventory Operations
            "inventory-saved" to "<green>Inventory saved for <aqua>{player}</aqua>.",
            "inventory-saved-self" to "<green>Your inventory has been saved.",
            "inventory-loaded" to "<green>Inventory loaded for <aqua>{player}</aqua>.",
            "inventory-save-failed" to "<red>Failed to save inventory for <aqua>{player}</aqua>.",
            "inventory-load-failed" to "<red>Failed to load inventory for <aqua>{player}</aqua>.",
            "inventory-locked-elsewhere" to "<red>Your inventory is still being saved by another server. Please rejoin in a few seconds.",
            "reset-wrong-group" to "<red>You can only reset the inventory of the group you are in (<aqua>{current}</aqua>), not <aqua>{group}</aqua>.",
            "inventory-unreadable" to "<red>Your <aqua>{group}</aqua> inventory could not be read, so it was not loaded and nothing will be saved over it. Staff have been notified.",
            "inventory-items-unreadable" to "<yellow>{count} item(s) in your <aqua>{group}</aqua> inventory could not be read and were left out. Staff have been notified; a copy was kept.",
            "storage-unavailable-join" to "<yellow>Inventory storage cannot be reached right now. You keep what you carry, and your inventories are not switched until it is back.",
            "storage-unavailable-switch" to "<yellow>Inventory storage cannot be reached right now, so your inventory was not switched. It is switched as soon as storage is back.",
            "storage-restored" to "<green>Inventory storage is back; your inventory is up to date.",
            "storage-unavailable-admin" to "<red>xInventories cannot reach its storage (<white>{reason}</white>). Inventories are not switched, loaded or saved over until it is back; it is retried in the background. See <aqua>/xinv status</aqua>.",
            "storage-unavailable-command" to "<red>Inventory storage cannot be reached right now (<white>{reason}</white>), so this cannot be done: nothing was read, changed or deleted. Try again once <aqua>/xinv status</aqua> shows it connected.",
            "placeholder-unavailable" to "unavailable",
            "storage-restored-admin" to "<green>xInventories reached its storage again; waiting saves are written and online players are brought up to date.",
            "status-header" to "<gold><bold>xInventories status</bold></gold>",
            "status-storage-connected" to "<gray>Storage: <white>{type}</white>, <green>connected</green>",
            "status-storage-connecting" to "<gray>Storage: <white>{type}</white>, <red>not connected since the start</red> <gray>({since} s, {attempts} attempt(s) so far, next in {next} s)",
            "status-storage-lost" to "<gray>Storage: <white>{type}</white>, <red>connection lost</red> <gray>({since} s ago, {attempts} attempt(s) so far, next in {next} s)",
            "status-storage-error" to "<gray>Last error: <white>{error}",
            "status-protected" to "<yellow>Protected mode: inventories are not switched, loaded or saved over until storage is back.",
            "status-pending" to "<gray>Saves waiting for storage: <white>{count}",
            "status-awaiting" to "<gray>Online players not loaded yet (joined while storage was unavailable): <white>{count}",
            "inventory-switched" to "<gray>Inventory switched: <aqua>{from_group}</aqua> \u2192 <green>{to_group}</green>",
            "location-unsafe" to "<yellow>Your last location in <aqua>{group}</aqua> is not safe, so you stay where you arrived.",
            "return-success" to "<green>Back at your last location in <aqua>{group}</aqua>.",
            "return-no-location" to "<red>There is no saved location for you in <aqua>{group}</aqua>.",
            "return-unsafe" to "<red>Your last location in <aqua>{group}</aqua> is not safe to return to.",
            "return-same-group" to "<red>You are already in <aqua>{group}</aqua>.",
            "return-no-previous" to "<red>You have not been in another group since you joined. Use <aqua>/xinv return <group></aqua>.",
            "return-failed" to "<red>Could not take you back to <aqua>{group}</aqua>.",

            // Self-service (/xinv mine)
            "self-service-disabled" to "<red>This is turned off on this server.",
            "self-view-usage" to "<gray>Use <aqua>/xinv mine view <group></aqua> to look at your inventory in another group, or <aqua>/xinv mine death</aqua> to get back what you lost at your last death.",
            "self-view-groups" to "<gray>Your other groups: <white>{groups}</white>",
            "self-view-current" to "<red>You are in <aqua>{group}</aqua>: that inventory is the one you are carrying.",
            "self-view-creative" to "<red>Leave creative mode to look at your inventories in other groups.",
            "self-view-title" to "<dark_aqua>Your {group} inventory",
            "self-view-empty" to "<gray>You have nothing stored in <aqua>{group}</aqua>.",
            "self-view-unreadable" to "<red>Your <aqua>{group}</aqua> inventory could not be read. Staff can see why in the console.",
            "self-death-restored" to "<green>{count} item stack(s) you lost at your last death are back in your inventory.",
            "self-death-paid" to "<gray>That cost <aqua>{cost}</aqua>.",
            "self-death-none" to "<red>There is nothing to restore from your last death.",
            "self-death-too-old" to "<red>Your last death was too long ago to restore.",
            "self-death-other-group" to "<red>You died in <aqua>{group}</aqua>; go back there to restore what you lost.",
            "self-death-cooldown" to "<red>You can restore a death again in <aqua>{seconds}</aqua> seconds.",
            "self-death-no-space" to "<red>Make room for <aqua>{count}</aqua> item stack(s) in your inventory first.",
            "self-death-no-economy" to "<red>Restoring costs money, but there is no economy plugin to pay with. Please tell the staff.",
            "self-death-cannot-pay" to "<red>Restoring costs <aqua>{cost}</aqua>, which you cannot pay.",
            "self-death-nothing-left" to "<gray>Everything you dropped was picked up again; there is nothing to restore.",

            // Group Management
            "group-created" to "<green>Group <aqua>{group}</aqua> created successfully.",
            "group-deleted" to "<green>Group <aqua>{group}</aqua> deleted.",
            "group-not-found" to "<red>Group <aqua>{group}</aqua> not found.",
            "group-already-exists" to "<red>Group <aqua>{group}</aqua> already exists.",
            "group-cannot-delete-default" to "<red>Cannot delete the default group.",
            "group-list-header" to "<gold><bold>Inventory Groups</bold></gold>",
            "group-list-entry" to "<gray>\u2022 <aqua>{group}</aqua> <gray>({count} worlds)</gray>",
            "group-list-empty" to "<gray>No groups configured.",
            "group-info-header" to "<gold><bold>Group: {group}</bold></gold>",
            "group-info-worlds" to "<gray>Worlds: <white>{worlds}</white>",
            "group-info-patterns" to "<gray>Patterns: <white>{patterns}</white>",
            "group-info-priority" to "<gray>Priority: <white>{priority}</white>",
            "group-info-parent" to "<gray>Parent: <white>{parent}</white>",

            // World Management
            "world-assigned" to "<green>World <aqua>{world}</aqua> assigned to group <aqua>{group}</aqua>.",
            "world-unassigned" to "<green>World <aqua>{world}</aqua> unassigned from group <aqua>{group}</aqua>.",
            "world-list-header" to "<gold><bold>World Assignments</bold></gold>",
            "world-list-entry" to "<gray>\u2022 <aqua>{world}</aqua> \u2192 <green>{group}</green>",
            "world-list-pattern" to "<gray>\u2022 <aqua>{world}</aqua> \u2192 <green>{group}</green> <gray>(pattern)</gray>",
            "world-list-default" to "<gray>\u2022 <aqua>{world}</aqua> \u2192 <green>{group}</green> <gray>(default)</gray>",

            // Pattern Management
            "pattern-added" to "<green>Pattern <aqua>{pattern}</aqua> added to group <aqua>{group}</aqua>.",
            "pattern-removed" to "<green>Pattern <aqua>{pattern}</aqua> removed from group <aqua>{group}</aqua>.",
            "pattern-not-found" to "<red>Pattern <aqua>{pattern}</aqua> not found in group <aqua>{group}</aqua>.",
            "pattern-invalid" to "<red>Invalid regex pattern: <aqua>{pattern}</aqua>",
            "pattern-already-exists" to "<red>Pattern <aqua>{pattern}</aqua> already exists in group <aqua>{group}</aqua>.",
            "pattern-list-header" to "<gold><bold>Patterns for {group}</bold></gold>",
            "pattern-list-entry" to "<gray>\u2022 <aqua>{pattern}</aqua>",
            "pattern-list-empty" to "<gray>No patterns configured for this group.",

            // Cache Management
            "cache-cleared" to "<green>Cache cleared. <aqua>{count}</aqua> entries removed.",
            "cache-player-cleared" to "<green>Cache cleared for player <aqua>{player}</aqua>.",
            "cache-stats-header" to "<gold><bold>Cache Statistics</bold></gold>",
            "cache-stats-size" to "<gray>Entries: <white>{size}/{max}</white>",
            "cache-stats-hits" to "<gray>Hits: <green>{hits}</green> <gray>({rate}%)</gray>",
            "cache-stats-misses" to "<gray>Misses: <red>{misses}</red>",
            "cache-stats-evictions" to "<gray>Evictions: <aqua>{evictions}</aqua>",

            // Backup Management
            "backup-created" to "<green>Backup created: <aqua>{name}</aqua>",
            "backup-create-failed" to "<red>Failed to create backup. Check console for errors.",
            "backup-restored" to "<green>Backup <aqua>{name}</aqua> restored successfully.",
            "backup-restore-failed" to "<red>Failed to restore backup. Check console for errors.",
            "backup-deleted" to "<green>Backup <aqua>{name}</aqua> deleted.",
            "backup-not-found" to "<red>Backup <aqua>{name}</aqua> not found.",
            "backup-list-header" to "<gold><bold>Available Backups</bold></gold>",
            "backup-list-entry" to "<gray>\u2022 <aqua>{name}</aqua> <gray>({time}, {size})</gray>",
            "backup-list-empty" to "<gray>No backups available.",
            "backup-in-progress" to "<gray>Backup in progress... Please wait.",
            "backup-restore-confirm" to "<red>Warning: This will overwrite current data! Use <aqua>/xinv backup restore {name} confirm</aqua> to proceed.",

            // Conversion
            "convert-started" to "<gray>Starting conversion from <white>{source}</white>...",
            "convert-complete" to "<green>Conversion complete! <aqua>{count}</aqua> players migrated.",
            "convert-failed" to "<red>Conversion failed. Check console for errors.",
            "convert-in-progress" to "<gray>Conversion already in progress.",

            // Templates
            "template-list-header" to "<gold><bold>Inventory Templates</bold></gold>",
            "template-list-empty" to "<gray>No templates available.",
            "template-list-entry" to "<gray>\u2022 <aqua>{name}</aqua> <gray>({display}) - by {creator} on {created}</gray>",
            "template-not-found" to "<red>Template <aqua>{name}</aqua> not found.",
            "template-already-exists" to "<red>Template <aqua>{name}</aqua> already exists.",
            "template-created" to "<green>Template <aqua>{name}</aqua> created from <aqua>{player}</aqua>'s inventory.",
            "template-create-failed" to "<red>Failed to create template: {error}",
            "template-applied" to "<green>Template <aqua>{name}</aqua> applied to <aqua>{player}</aqua>.",
            "template-applied-target" to "<gray>Template <aqua>{name}</aqua> has been applied to your inventory.",
            "template-apply-failed" to "<red>Failed to apply template <aqua>{name}</aqua>.",
            "template-deleted" to "<green>Template <aqua>{name}</aqua> deleted.",
            "template-delete-failed" to "<red>Failed to delete template <aqua>{name}</aqua>.",
            "template-view-header" to "<gold><bold>Template: {name}</bold></gold>",
            "template-view-display" to "<gray>Display Name: <white>{value}</white>",
            "template-view-description" to "<gray>Description: <white>{value}</white>",
            "template-view-creator" to "<gray>Created By: <white>{value}</white>",
            "template-view-created" to "<gray>Created: <white>{value}</white>",
            "template-view-items" to "<gray>Items: <white>{count}</white>",
            "template-view-level" to "<gray>Level: <white>{level}</white>",
            "template-view-effects" to "<gray>Effects: <white>{count}</white>",
            "template-view-gui-hint" to "<gray>Use the GUI to view template contents.",
            "templates-reloaded" to "<green>Reloaded <aqua>{count}</aqua> templates.",
            "no-template-for-group" to "<red>Group <aqua>{group}</aqua> does not have a template configured.",
            "reset-not-allowed" to "<red>Reset is not allowed for group <aqua>{group}</aqua>.",
            "inventory-reset" to "<green>Your inventory has been reset to the <aqua>{template}</aqua> template.",
            "reset-failed" to "<red>Failed to reset inventory.",

            // Item Restrictions
            "restriction-list-header" to "<gold><bold>Restrictions for {group}</bold></gold>",
            "restriction-list-mode" to "<gray>Mode: <white>{mode}</white>",
            "restriction-list-action" to "<gray>On Violation: <white>{action}</white>",
            "restriction-list-empty" to "<gray>No patterns configured.",
            "restriction-list-patterns-header" to "<gray>Patterns:",
            "restriction-list-pattern-entry" to "<gray>  \u2022 <aqua>{pattern}</aqua>{status}",
            "restriction-list-strip-header" to "<gray>Strip on Exit:",
            "restriction-added" to "<green>Pattern <aqua>{pattern}</aqua> added to {mode} for group <aqua>{group}</aqua>.",
            "restriction-pattern-removed" to "<green>Pattern <aqua>{pattern}</aqua> removed from group <aqua>{group}</aqua>.",
            "restriction-not-found" to "<red>Pattern <aqua>{pattern}</aqua> not found.",
            "restriction-mode-set" to "<green>Restriction mode set to <aqua>{mode}</aqua> for group <aqua>{group}</aqua>.",
            "restriction-mode-none" to "<red>Restriction mode is NONE. Set a mode first with /xinv restrict <group> mode <blacklist|whitelist>.",
            "invalid-pattern" to "<red>Invalid pattern <aqua>{pattern}</aqua>: {error}",
            "invalid-mode" to "<red>Invalid mode <aqua>{mode}</aqua>. Use blacklist, whitelist, or none.",
            "hold-item-to-test" to "<red>Hold an item in your main hand to test.",
            "item-is-restricted" to "<red>Item <aqua>{item}</aqua> is restricted by pattern <aqua>{pattern}</aqua> in group <aqua>{group}</aqua>.",
            "item-not-restricted" to "<green>Item <aqua>{item}</aqua> is not restricted in group <aqua>{group}</aqua>.",
            "strip-pattern-added" to "<green>Strip-on-exit pattern <aqua>{pattern}</aqua> added to group <aqua>{group}</aqua>.",
            "strip-pattern-removed" to "<green>Strip-on-exit pattern <aqua>{pattern}</aqua> removed from group <aqua>{group}</aqua>.",
            "restriction-blocked" to "<red>You cannot enter this area with restricted items: {items}",
            "restriction-removed" to "<yellow>The following items were removed due to restrictions: {items}",
            "player-required" to "<red>A player must be specified or run this command as a player.",

            // Economy
            "economy-disabled" to "<red>Economy integration is not enabled.",

            // Error Messages
            "admin-error" to "<dark_red>[xInventories Error]</dark_red> <red>{message}</red>",
            "admin-warning" to "<gold>[xInventories Warning]</gold> <gray>{message}</gray>",
            "export-text-no-data" to "No data found for the player in group '{group}'",
            "export-text-exported" to "Exported to {file}",
            "export-text-failed" to "Export failed: {error}",
            "export-text-no-players" to "No players found in group '{group}'",
            "export-text-exported-players" to "Exported {count} players to {file}",
            "export-text-file-not-found" to "File not found: {file}",
            "export-text-invalid-json" to "Invalid JSON format: {error}",
            "export-text-validation-failed" to "Validation failed: {error}",
            "export-text-import-file-not-found" to "Import failed: file not found",
            "export-text-import-invalid-json" to "Import failed: invalid JSON format",
            "export-text-import-failed" to "Import failed: {error}",
            "export-text-invalid-uuid" to "Invalid player UUID: {uuid}",
            "export-text-version-warning" to "Export version {version} may not be fully compatible",
            "export-text-no-items" to "Export contains no items",
            "export-text-no-players-in-file" to "Export contains no players",
            "export-text-invalid-uuids" to "{count} player(s) have invalid UUIDs",
            "export-text-import-invalid-uuid" to "Import failed: invalid player UUID",
            "export-text-not-imported" to "Not imported: {error}",
            "export-text-import-unreadable" to "Import failed: the stored data of {player} could not be read and was left as it is",
            "export-text-skipped-exists" to "Skipped: data already exists for the player (use --overwrite to replace it)",
            "export-text-imported-player" to "Imported player {player}",
            "export-text-save-failed" to "Failed to save player data",
            "export-text-import-save-failed" to "Import failed: could not save player data",
            "export-text-save-failed-player" to "Failed to save: {player}",
            "export-text-import-error-player" to "Error importing {player}: {error}",
            "export-text-bulk-summary" to "Imported {imported} player(s), skipped {skipped}, failed {failed}",
            "history-age-now" to "just now",
            "history-date-time" to "yyyy-MM-dd HH:mm:ss z",
            "history-date-time-title" to "yyyy-MM-dd HH:mm:ss",
            "label-action-inventory-save" to "Inventory saved",
            "label-action-inventory-load" to "Inventory loaded",
            "label-action-inventory-clear" to "Inventory cleared",
            "label-action-item-add" to "Items added",
            "label-action-item-remove" to "Items removed",
            "label-action-item-modify" to "Items changed",
            "label-action-version-restore" to "Version restored",
            "label-action-death-restore" to "Death restored",
            "label-action-template-apply" to "Template applied",
            "label-action-bulk-operation" to "Bulk operation",
            "label-action-bulk-clear" to "Bulk clear",
            "label-action-bulk-export" to "Bulk export",
            "label-action-bulk-reset-stats" to "Bulk stats reset",
            "label-action-lock-apply" to "Inventory locked",
            "label-action-lock-remove" to "Inventory unlocked",
            "label-action-admin-edit" to "Staff edit",
            "label-action-admin-view" to "Staff view",
            "label-action-group-change" to "Group changed",
            "label-actor-system" to "Server",
            "label-actor-console" to "Console",
            "label-target-bulk" to "Every player in the group",
            "label-gamemode-survival" to "Survival",
            "label-gamemode-creative" to "Creative",
            "label-gamemode-adventure" to "Adventure",
            "label-gamemode-spectator" to "Spectator",
            "label-lock-scope-all" to "Every group",
            "label-lock-scope-group" to "Some groups",
            "label-lock-scope-slots" to "Some slots",
            "label-slot-mode-preserve" to "Keep",
            "label-slot-mode-lock" to "Locked",
            "label-slot-mode-sync" to "Synced",
            "label-operator-equals" to "is",
            "label-operator-not-equals" to "is not",
            "label-operator-greater-than" to "is more than",
            "label-operator-less-than" to "is less than",
            "label-operator-greater-or-equal" to "is at least",
            "label-operator-less-or-equal" to "is at most",
            "label-operator-contains" to "contains",
            "label-bulk-clear" to "Clear",
            "label-bulk-apply-template" to "Apply Template",
            "label-bulk-reset-stats" to "Reset Stats",
            "label-bulk-export" to "Export",
            "label-merge-strategy-combine" to "Combine",
            "label-merge-strategy-replace" to "Replace",
            "label-merge-strategy-keep-higher" to "Keep higher",
            "label-merge-strategy-manual" to "Manual",
            "label-violation-remove" to "Delete",
            "label-violation-drop" to "Drop",
            "label-violation-prevent" to "Block the switch",
            "label-violation-vault" to "Move to vault",
            "history-age-minutes" to "{count} minutes ago",
            "history-age-hours" to "{count} hours ago",
            "history-age-days" to "{count} days ago",
            "history-age-weeks" to "{count} weeks ago",
            "history-contents-items" to "{count} items",
            "history-contents-armor" to "{count} armor",
            "history-contents-offhand" to "off hand",
            "history-contents-ender" to "{count} ender chest",
            "history-contents-empty" to "empty",
            "history-death-by-player" to "Killed by player {killer}",
            "history-death-by" to "Killed by {killer}",
            "history-death-unknown" to "Unknown cause",
            "error-unknown" to "Unknown error",
            "name-unknown" to "Unknown",
            "value-none" to "N/A",
            "language-not-a-code" to "not a language code (such as de or pt_br)",
            "admin-switch-save-failed" to "<red>Could not save <white>{player}</white>'s <aqua>{group}</aqua> inventory; they keep it and stay in that group. See the console.",
            "admin-locked-elsewhere" to "<red><white>{player}</white> was disconnected: another server still held their inventory lock. See the console.",
            "admin-inventory-unreadable" to "<red>Could not read <white>{player}</white>'s <aqua>{group}</aqua> inventory (<white>{error}</white>). Nothing was applied or saved over it; see the console.",
            "admin-items-unreadable" to "<yellow>{count} item(s) of <white>{player}</white>'s <aqua>{group}</aqua> inventory could not be read and were left out. A copy of the original record was kept; see the console.",
            "admin-restriction-blocked" to "<yellow><white>{player}</white> had {count} restricted item(s) blocked in group <aqua>{group}</aqua>.",
            "admin-restriction-removed" to "<yellow><white>{player}</white> had {count} restricted item(s) removed in group <aqua>{group}</aqua>.",
            "admin-dupe-detected" to "<red>Possible duplication: <white>{player}</white> - {type} ({severity})",

            // Versioning, death recovery, merge, export and import
            "versioning-disabled" to "<red>Inventory versioning is disabled.",
            "manual-snapshots-disabled" to "<red>Manual snapshots are disabled in the configuration.",
            "player-must-be-online" to "<red>Player <aqua>{player}</aqua> must be online for this action.",
            "no-versions-found" to "<gray>No inventory versions found for <aqua>{player}</aqua> in group <aqua>{group}</aqua>.",
            "version-history-header" to "<gold><bold>Inventory History for {player}</bold></gold> <gray>({count} versions)</gray>",
            "version-history-entry" to "<gray>{index}. <aqua>{id}</aqua> - {group} ({trigger}) - {relative_time}",
            "version-history-footer" to "<gray>Use <aqua>{restore_usage}</aqua> to restore a version.",
            "version-not-found" to "<red>Version <aqua>{version}</aqua> not found.",
            "version-restored" to "<green>Restored version <aqua>{version}</aqua> for <aqua>{player}</aqua>.",
            "version-restore-failed" to "<red>Failed to restore version for <aqua>{player}</aqua>: {error}",
            "your-inventory-restored" to "<green>Your inventory has been restored to a previous version.",
            "snapshot-created" to "<green>Created snapshot <aqua>{version}</aqua> for <aqua>{player}</aqua> in group <aqua>{group}</aqua>.",
            "snapshot-failed" to "<red>Failed to create snapshot for <aqua>{player}</aqua>.",
            "death-recovery-disabled" to "<red>Death recovery is disabled.",
            "no-deaths-found" to "<gray>No death records found for <aqua>{player}</aqua>.",
            "death-history-header" to "<gold><bold>Death History for {player}</bold></gold> <gray>({count} deaths)</gray>",
            "death-history-entry" to "<gray>{index}. <aqua>{id}</aqua> - {location} - {cause} - {relative_time}",
            "death-history-footer" to "<gray>Use <aqua>{restore_usage}</aqua> to restore a death inventory.",
            "death-record-not-found" to "<red>Death record <aqua>{death_id}</aqua> not found.",
            "death-record-detail-header" to "<gold><bold>Death Record for {player}</bold></gold>",
            "death-record-detail-id" to "<gray>ID: <white>{id}</white>",
            "death-record-detail-time" to "<gray>Time: <white>{time}</white> ({relative_time})",
            "death-record-detail-location" to "<gray>Location: <white>{location}</white>",
            "death-record-detail-cause" to "<gray>Cause: <white>{cause}</white>",
            "death-record-detail-items" to "<gray>Items: <white>{items}</white>",
            "death-inventory-restored" to "<green>Restored death inventory <aqua>{death_id}</aqua> for <aqua>{player}</aqua>.",
            "death-restore-failed" to "<red>Failed to restore death inventory for <aqua>{player}</aqua>: {error}",
            "your-death-inventory-restored" to "<green>Your death inventory has been restored.",
            "merge-no-pending" to "<gray>No pending merge operation. Use <aqua>/xinv merge</aqua> to start one.",
            "merge-unresolved-conflicts" to "<red>{count} conflict(s) still unresolved. Use the GUI or resolve all conflicts before confirming.",
            "merge-confirmed" to "<green>Merge completed! <aqua>{player}</aqua>'s inventory merged from <aqua>{source}</aqua> to <aqua>{target}</aqua>.",
            "merge-overflow-warning" to "<yellow>Warning: <aqua>{count}</aqua> item(s) could not fit and were dropped.",
            "merge-failed" to "<red>Merge failed: {error}",
            "merge-cancelled" to "<gray>Merge operation cancelled.",
            "merge-same-group" to "<red>Source and target groups cannot be the same.",
            "merge-preview-header" to "<gold><bold>Merge Preview</bold></gold> <gray>({player})</gray>",
            "merge-conflicts-found" to "<yellow>Conflicts found: <aqua>{count}</aqua>",
            "merge-overflow-preview" to "<yellow>Items that won't fit: <aqua>{count}</aqua>",
            "merge-use-gui" to "<gray>Use <aqua>/xinv merge gui</aqua> to resolve conflicts manually.",
            "merge-confirm-prompt" to "<gray>Use <aqua>/xinv merge confirm</aqua> to execute the merge, or <aqua>/xinv merge cancel</aqua> to cancel.",
            "export-list-header" to "<gold><bold>Available Exports</bold></gold>",
            "export-list-empty" to "<gray>No export files found.",
            "export-list-entry" to "<gray>\u2022 <aqua>{name}</aqua> <gray>({time}, {size})</gray>",
            "export-in-progress" to "<gray>Exporting {target}...",
            "export-success" to "<green>Export complete! <aqua>{count}</aqua> player(s) exported.",
            "export-player-success" to "<green>Exported <aqua>{player}</aqua> (group: <aqua>{group}</aqua>) to file.",
            "export-failed" to "<red>Export failed: {error}",
            "export-group-required" to "<red>Player is offline. Please specify a group: <aqua>/xinv export <player> <group></aqua>",
            "import-validating" to "<gray>Validating file: <aqua>{file}</aqua>...",
            "import-validation-success" to "<green>File is valid!",
            "import-validation-failed" to "<red>File validation failed.",
            "import-in-progress" to "<gray>Importing from <aqua>{file}</aqua>...",
            "import-success" to "<green>Import complete! Imported: <aqua>{imported}</aqua>, Skipped: <aqua>{skipped}</aqua>, Failed: <aqua>{failed}</aqua>",
            "import-failed" to "<red>Import failed: {error}",
            "import-player-in-progress" to "<gray>Importing <aqua>{player}</aqua> from <aqua>{file}</aqua>...",
            "import-player-success" to "<green>Successfully imported <aqua>{player}</aqua> to group <aqua>{group}</aqua>.",
            "import-player-skipped" to "<yellow>Skipped <aqua>{player}</aqua> (data already exists, use --overwrite to replace).",

            // Data Expiration
            "expiration-status-header" to "<gold><bold>Data Expiration</bold></gold>",
            "expiration-status-enabled" to "<gray>Status: <white>{enabled}</white>",
            "expiration-status-days" to "<gray>Inactive for: <white>{days}</white> days",
            "expiration-status-permission" to "<gray>Exempt permission: <white>{permission}</white>",
            "expiration-status-backup" to "<gray>Backup before deleting: <white>{backup}</white>",
            "expiration-status-schedule" to "<gray>Schedule: <white>{schedule}</white>",
            "expiration-status-excluded" to "<gray>Excluded players: <white>{count}</white>",
            "expiration-status-next-run" to "<gray>Next run: <white>{time}</white>",
            "expiration-preview-scanning" to "<gray>Looking for inactive players...",
            "expiration-preview-none" to "<green>No player data has expired.",
            "expiration-preview-header" to "<gold><bold>{count} player(s) inactive for {days}+ days</bold></gold>",
            "expiration-preview-entry" to "<gray>• <aqua>{name}</aqua> <dark_gray>({uuid})</dark_gray> <gray>- {days} days, {groups} group(s)",
            "expiration-preview-more" to "<gray>... and {count} more",
            "expiration-preview-summary" to "<yellow>{players} player(s), {entries} group record(s) would be deleted.",
            "expiration-run-confirm" to "<yellow>This deletes {players} player(s), {entries} group record(s). Run <aqua>/xinv expiration run --confirm</aqua> to delete, or <aqua>--dry-run</aqua> to test.",
            "expiration-run-start" to "<yellow>Deleting expired player data...",
            "expiration-run-dryrun-start" to "<gray>Dry run: nothing will be deleted...",
            "expiration-run-complete" to "<green>Deleted the data of {players} player(s), {entries} group record(s) in {duration}.",
            "expiration-run-dryrun-complete" to "<green>Dry run finished: {players} player(s), {entries} group record(s) would be deleted ({duration}).",
            "expiration-run-backup" to "<gray>Backup made first: <aqua>{name}</aqua>",
            "expiration-run-errors" to "<red>The cleanup failed with {count} error(s):",
            "expiration-run-error-entry" to "<red>  • {error}",
            "expiration-excluded" to "<green><aqua>{player}</aqua>'s data will never expire.",
            "expiration-already-excluded" to "<yellow><aqua>{player}</aqua> is already excluded from expiration.",
            "expiration-unexcluded" to "<green><aqua>{player}</aqua>'s data can expire again.",
            "expiration-not-excluded" to "<yellow><aqua>{player}</aqua> is not excluded from expiration.",
            "expiration-excluded-none" to "<gray>No players are excluded from expiration.",
            "expiration-excluded-header" to "<gold><bold>Excluded from expiration ({count})</bold></gold>",
            "expiration-excluded-entry" to "<gray>• <aqua>{name}</aqua> <dark_gray>({uuid})</dark_gray>",

            // Temporary Groups
            "tempgroup-assigned" to "<yellow>You are in the temporary group <aqua>{group}</aqua> for <aqua>{duration}</aqua>.",
            "tempgroup-extended" to "<yellow>Your time in <aqua>{group}</aqua> was extended: <aqua>{duration}</aqua> left.",
            "tempgroup-removed" to "<yellow>Your time in the temporary group <aqua>{group}</aqua> has ended.",
            "tempgroup-active" to "<yellow>You are still in the temporary group <aqua>{group}</aqua> (<aqua>{remaining}</aqua> left).",
            "tempgroup-invalid-duration" to "<red>Invalid duration <aqua>{input}</aqua>. Use for example 30m, 2h or 1d.",
            "tempgroup-assign-success" to "<green>Put <aqua>{player}</aqua> in <aqua>{group}</aqua> for <aqua>{duration}</aqua>.",
            "tempgroup-assign-failed" to "<red>Could not assign the temporary group: {error}",
            "tempgroup-not-assigned" to "<red><aqua>{player}</aqua> is not in a temporary group.",
            "tempgroup-remove-success" to "<green>Took <aqua>{player}</aqua> out of the temporary group <aqua>{group}</aqua>.",
            "tempgroup-remove-failed" to "<red>Could not take <aqua>{player}</aqua> out of their temporary group.",
            "tempgroup-list-empty" to "<gray>No players are in a temporary group.",
            "tempgroup-list-header" to "<gold><bold>Temporary groups ({count})</bold></gold>",
            "tempgroup-list-entry" to "<gray>• <aqua>{player}</aqua> <gray>in <aqua>{group}</aqua> <gray>- {remaining} left",
            "tempgroup-extend-success" to "<green>Extended <aqua>{player}</aqua>'s temporary group by <aqua>{extension}</aqua>: <aqua>{remaining}</aqua> left.",
            "tempgroup-extend-failed" to "<red>Could not extend the temporary group: {error}",
            "tempgroup-info-header" to "<gold><bold>Temporary group of {player}</bold></gold>",
            "tempgroup-info-group" to "<gray>Group: <aqua>{group}</aqua>",
            "tempgroup-info-original" to "<gray>Returns to: <aqua>{group}</aqua>",
            "tempgroup-info-remaining" to "<gray>Time left: <white>{time}</white>",
            "tempgroup-info-assigned-by" to "<gray>Assigned by: <white>{by}</white>",
            "tempgroup-info-assigned-at" to "<gray>Assigned at: <white>{time}</white>",
            "tempgroup-info-expires-at" to "<gray>Ends at: <white>{time}</white>",
            "tempgroup-info-reason" to "<gray>Reason: <white>{reason}</white>",

            // Item Filter
            "nbt-filter-removed" to "<yellow>The item filter of group <aqua>{group}</aqua> took <aqua>{count}</aqua> item(s) out of your inventory.",

            // PCX service (update notice, announcements, changelog, translations, reports)
            "update-available" to "<gold>xInventories <white>{latest}</white> is available; this server runs {version}. <gray>{url}",
            "service-announcement" to "<gold>xInventories news:</gold> <white>{text}</white> <gray>{url}",
            "service-announcement-critical" to "<red><bold>xInventories warning:</bold></red> <white>{text}</white> <gray>{url}",
            "service-incompatible" to "<red>xInventories {version} does not support Minecraft {minecraft}; {required} or newer does. <gray>{url}",
            "service-unsafe" to "<red>xInventories {version} has a known problem: {reason}. Update to {fixed}. <gray>{url}",
            "service-unsafe-unfixed" to "<red>xInventories {version} has a known problem: {reason}. There is no fix yet. <gray>{url}",
            "service-unreachable" to "<red>The PCX service could not be reached ({error}); try again later.",
            "service-off" to "<red>This needs the PCX service, which is switched off in config.yml ({setting}).",
            "changelog-header" to "<gold><bold>xInventories</bold> releases</gold> <gray>(this server runs {version})",
            "changelog-release" to "<yellow>{version}</yellow> <gray>{date}",
            "changelog-note" to "<gray> - {note}",
            "changelog-empty" to "<gray>No releases are listed yet.",
            "language-downloading" to "<gray>Downloading the <white>{code}</white> messages...",
            "language-saved" to "<green>Saved <white>{file}</white>. To use it, set <white>language: \"{code}\"</white> in config.yml and run <white>/xinv reload</white>.",
            "language-saved-current" to "<green>Saved <white>{file}</white>. Run <white>/xinv reload</white> to use it.",
            "language-backup" to "<yellow>The file had been edited; your copy is kept as <white>{backup}</white>.",
            "language-unchanged" to "<gray>{file} is already up to date.",
            "language-duplicate-removed" to "<yellow>Removed <white>{file}</white>, another file for the same language; <white>{kept}</white> holds it now.",
            "language-english" to "<yellow>English is built in; there is nothing to download.",
            "language-failed" to "<red>The <white>{code}</white> messages could not be downloaded: {error}",
            "report-header" to "<gold>This error report would be sent to the xInventories author:",
            "report-summary" to "<gray>{plugin} {version} on {platform}, Minecraft {minecraft}, Java {java}",
            "report-error" to "<gray>Error: <white>{error}</white> ({lines} lines)",
            "report-config" to "<gray>config.yml: <white>{lines}</white> lines, with passwords, addresses and links stripped",
            "report-notes" to "<gray>Your notes: <white>{notes}",
            "report-file" to "<gray>Every line that would be sent is in <white>{file}</white>.",
            "report-confirm" to "<yellow>Run <white>/xinv report confirm</white> within 5 minutes to send it. Nothing is sent otherwise.",
            "report-nothing-pending" to "<red>No report is waiting; run <white>/xinv report [notes]</white> first.",
            "report-sending" to "<gray>Sending the report...",
            "report-sent" to "<green>Report sent: <white>{url}</white> (kept 30 days; anyone with the link can read it).",
            "report-rate-limited" to "<red>Too many reports are being sent right now; try again in {seconds} seconds.",
            "report-failed" to "<red>The report could not be sent: {error}",
        ) + AdminMessageDefaults.all()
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
}
