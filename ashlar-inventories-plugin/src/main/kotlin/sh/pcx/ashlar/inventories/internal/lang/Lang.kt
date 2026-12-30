package sh.pcx.ashlar.inventories.internal.lang

import sh.pcx.mortar.lang.MessageBundle
import sh.pcx.mortar.lang.Msg
import sh.pcx.mortar.model.lang.Message

/**
 * Every message, in English; the translations are resources (`lang/de.yml` and the others).
 *
 * Made once from messages.yml of xInventories 1.3.1 and edited here since. The menus and commands
 * that have not moved onto Mortar yet read these texts by key through
 * [sh.pcx.ashlar.inventories.internal.service.MessageService]; new code calls the methods.
 *
 * One interface, because Mortar generates one language file from one bundle and does not read
 * inherited functions; the families are kept together by their key's first word.
 */
@Suppress("TooManyFunctions", "LargeClass")
@MessageBundle(prefix = "<gradient:#5e4fa2:#9e7bb5><bold>Ashlar Inventories</bold></gradient> <dark_gray>»</dark_gray> ")
interface Lang {

    // ---- general -------------------------------------------------------------------------

    @Msg("<red>You don't have permission to do this.")
    fun noPermission(): Message

    /** Mortar's refusal, in the same words. */
    @Msg(value = "<red>You don't have permission to do this.", key = "mortar.command.no-permission")
    fun commandNoPermission(): Message

    @Msg("<gray>No inventory versions found for <aqua><player></aqua> in group <aqua><group></aqua>.")
    fun noVersionsFound(player: String, group: String): Message

    @Msg("<gray>No death records found for <aqua><player></aqua>.")
    fun noDeathsFound(player: String): Message

    @Msg("<red>Group <aqua><group></aqua> does not have a template configured.")
    fun noTemplateForGroup(group: String): Message

    @Msg("<red>Player <aqua><player></aqua> not found.")
    fun playerNotFound(player: String): Message

    @Msg("<red>Player <aqua><player></aqua> is not online.")
    fun playerNotOnline(player: String): Message

    @Msg("<red>This command can only be run by players.")
    fun playerOnly(): Message

    @Msg("<red>Player <aqua><player></aqua> must be online for this action.")
    fun playerMustBeOnline(player: String): Message

    @Msg("<red>A player must be specified or run this command as a player.")
    fun playerRequired(): Message

    @Msg("<red>Invalid syntax. Usage: <aqua><usage></aqua>")
    fun invalidSyntax(usage: String): Message

    @Msg("<red>Invalid pattern <aqua><pattern></aqua>: <error>")
    fun invalidPattern(pattern: String, error: String): Message

    @Msg("<red>Invalid mode <aqua><mode></aqua>. Use blacklist, whitelist, or none.")
    fun invalidMode(mode: String): Message

    @Msg("<red>World <aqua><world></aqua> not found.")
    fun worldNotFound(world: String): Message

    @Msg("<green>World <aqua><world></aqua> assigned to group <aqua><group></aqua>.")
    fun worldAssigned(world: String, group: String): Message

    @Msg("<green>World <aqua><world></aqua> unassigned from group <aqua><group></aqua>.")
    fun worldUnassigned(world: String, group: String): Message

    @Msg(value = "<gold><bold>World Assignments</bold></gold>", prefixed = false)
    fun worldListHeader(): Message

    @Msg(value = "<gray>• <aqua><world></aqua> → <green><group></green>", prefixed = false)
    fun worldListEntry(world: String, group: String): Message

    @Msg(value = "<gray>• <aqua><world></aqua> → <green><group></green> <gray>(pattern)</gray>", prefixed = false)
    fun worldListPattern(world: String, group: String): Message

    @Msg(value = "<gray>• <aqua><world></aqua> → <green><group></green> <gray>(default)</gray>", prefixed = false)
    fun worldListDefault(world: String, group: String): Message

    @Msg("<green>Configuration reloaded successfully!")
    fun reloaded(): Message

    @Msg("<red>Failed to reload configuration. Check console for errors.")
    fun reloadFailed(): Message

    @Msg(value = "Storage backend switched: <previous> -> <configured>", prefixed = false)
    fun reloadStorageSwitched(previous: String, configured: String): Message

    @Msg(value = "Could not switch the storage backend: <error>", prefixed = false)
    fun reloadStorageSwitchFailed(error: String): Message

    @Msg(value = "- <problem>", prefixed = false)
    fun reloadProblem(problem: String): Message

    @Msg("<red>Unknown command: <aqua><command></aqua>. Use <aqua>/ashinv</aqua> for help.")
    fun unknownCommand(command: String): Message

    @Msg("<red>An error occurred while executing the command.")
    fun commandError(): Message

    @Msg("<red>You can only reset the inventory of the group you are in (<aqua><current></aqua>), not <aqua><group></aqua>.")
    fun resetWrongGroup(current: String, group: String): Message

    @Msg("<red>Reset is not allowed for group <aqua><group></aqua>.")
    fun resetNotAllowed(group: String): Message

    @Msg("<red>Failed to reset inventory.")
    fun resetFailed(): Message

    @Msg("<yellow>Inventory storage cannot be reached right now. You keep what you carry, and your inventories are not switched until it is back.")
    fun storageUnavailableJoin(): Message

    @Msg("<yellow>Inventory storage cannot be reached right now, so your inventory was not switched. It is switched as soon as storage is back.")
    fun storageUnavailableSwitch(): Message

    @Msg("<green>Inventory storage is back; your inventory is up to date.")
    fun storageRestored(): Message

    @Msg("<red>Ashlar Inventories cannot reach its storage (<white><reason></white>). Inventories are not switched, loaded or saved over until it is back; it is retried in the background. See <aqua>/ashinv status</aqua>.")
    fun storageUnavailableAdmin(reason: String): Message

    @Msg("<red>Inventory storage cannot be reached right now (<white><reason></white>), so this cannot be done: nothing was read, changed or deleted. Try again once <aqua>/ashinv status</aqua> shows it connected.")
    fun storageUnavailableCommand(reason: String): Message

    @Msg("<green>Ashlar Inventories reached its storage again; waiting saves are written and online players are brought up to date.")
    fun storageRestoredAdmin(): Message

    @Msg(value = "unavailable", prefixed = false)
    fun placeholderUnavailable(): Message

    @Msg("<yellow>Your last location in <aqua><group></aqua> is not safe, so you stay where you arrived.")
    fun locationUnsafe(group: String): Message

    @Msg("<green>Back at your last location in <aqua><group></aqua>.")
    fun returnSuccess(group: String): Message

    @Msg("<red>There is no saved location for you in <aqua><group></aqua>.")
    fun returnNoLocation(group: String): Message

    @Msg("<red>Your last location in <aqua><group></aqua> is not safe to return to.")
    fun returnUnsafe(group: String): Message

    @Msg("<red>You are already in <aqua><group></aqua>.")
    fun returnSameGroup(group: String): Message

    @Msg("<red>You have not been in another group since you joined. Use <aqua>/ashinv return \\<group></aqua>.")
    fun returnNoPrevious(): Message

    @Msg("<red>Could not take you back to <aqua><group></aqua>.")
    fun returnFailed(group: String): Message

    @Msg("<green>Cache cleared. <aqua><count></aqua> entries removed.")
    fun cacheCleared(count: String): Message

    @Msg("<green>Cache cleared for player <aqua><player></aqua>.")
    fun cachePlayerCleared(player: String): Message

    @Msg(value = "<gold><bold>Cache Statistics</bold></gold>", prefixed = false)
    fun cacheStatsHeader(): Message

    @Msg(value = "<gray>Entries: <white><size>/<max></white>", prefixed = false)
    fun cacheStatsSize(size: String, max: String): Message

    @Msg(value = "<gray>Hits: <green><hits></green> <gray>(<rate>%)</gray>", prefixed = false)
    fun cacheStatsHits(hits: String, rate: String): Message

    @Msg(value = "<gray>Misses: <red><misses></red>", prefixed = false)
    fun cacheStatsMisses(misses: String): Message

    @Msg(value = "<gray>Evictions: <aqua><evictions></aqua>", prefixed = false)
    fun cacheStatsEvictions(evictions: String): Message

    @Msg(value = "Unknown error", prefixed = false)
    fun errorUnknown(): Message

    @Msg(value = "Unknown", prefixed = false)
    fun nameUnknown(): Message

    @Msg(value = "N/A", prefixed = false)
    fun valueNone(): Message

    @Msg("<red>Inventory versioning is disabled.")
    fun versioningDisabled(): Message

    @Msg("<red>Manual snapshots are disabled in the configuration.")
    fun manualSnapshotsDisabled(): Message

    @Msg("<gold><bold>Inventory History for <player></bold></gold> <gray>(<count> versions)</gray>")
    fun versionHistoryHeader(player: String, count: String): Message

    @Msg("<gray><index>. <aqua><id></aqua> - <group> (<trigger>) - <relative-time>")
    fun versionHistoryEntry(index: String, id: String, group: String, trigger: String, relativeTime: String): Message

    @Msg("<gray>Use <aqua><restore-usage></aqua> to restore a version.")
    fun versionHistoryFooter(restoreUsage: String): Message

    @Msg("<red>Version <aqua><version></aqua> not found.")
    fun versionNotFound(version: String): Message

    @Msg("<green>Restored version <aqua><version></aqua> for <aqua><player></aqua>.")
    fun versionRestored(version: String, player: String): Message

    @Msg("<red>Failed to restore version for <aqua><player></aqua>: <error>")
    fun versionRestoreFailed(player: String, error: String): Message

    @Msg("<green>Your inventory has been restored to a previous version.")
    fun yourInventoryRestored(): Message

    @Msg("<green>Your death inventory has been restored.")
    fun yourDeathInventoryRestored(): Message

    @Msg("<green>Created snapshot <aqua><version></aqua> for <aqua><player></aqua> in group <aqua><group></aqua>.")
    fun snapshotCreated(version: String, player: String, group: String): Message

    @Msg("<red>Failed to create snapshot for <aqua><player></aqua>.")
    fun snapshotFailed(player: String): Message

    @Msg("<green>Reloaded <aqua><count></aqua> templates.")
    fun templatesReloaded(count: String): Message

    @Msg("<red>Hold an item in your main hand to test.")
    fun holdItemToTest(): Message

    @Msg("<red>Item <aqua><item></aqua> is restricted by pattern <aqua><pattern></aqua> in group <aqua><group></aqua>.")
    fun itemIsRestricted(item: String, pattern: String, group: String): Message

    @Msg("<green>Item <aqua><item></aqua> is not restricted in group <aqua><group></aqua>.")
    fun itemNotRestricted(item: String, group: String): Message

    @Msg("<green>Strip-on-exit pattern <aqua><pattern></aqua> added to group <aqua><group></aqua>.")
    fun stripPatternAdded(pattern: String, group: String): Message

    @Msg("<green>Strip-on-exit pattern <aqua><pattern></aqua> removed from group <aqua><group></aqua>.")
    fun stripPatternRemoved(pattern: String, group: String): Message

    @Msg("<red>Economy integration is not enabled.")
    fun economyDisabled(): Message

    @Msg(value = "<gold>Ashlar Inventories <white><latest></white> is available; this server runs <version>. <gray><url>", prefixed = false)
    fun updateAvailable(latest: String, version: String, url: String): Message

    @Msg(value = "<gold>Ashlar Inventories news:</gold> <white><text></white> <gray><url>", prefixed = false)
    fun serviceAnnouncement(text: String, url: String): Message

    @Msg(value = "<red><bold>Ashlar Inventories warning:</bold></red> <white><text></white> <gray><url>", prefixed = false)
    fun serviceAnnouncementCritical(text: String, url: String): Message

    @Msg(value = "<red>Ashlar Inventories <version> does not support Minecraft <minecraft>; <required> or newer does. <gray><url>", prefixed = false)
    fun serviceIncompatible(version: String, minecraft: String, required: String, url: String): Message

    @Msg(value = "<red>Ashlar Inventories <version> has a known problem: <reason>. Update to <fixed>. <gray><url>", prefixed = false)
    fun serviceUnsafe(version: String, reason: String, fixed: String, url: String): Message

    @Msg(value = "<red>Ashlar Inventories <version> has a known problem: <reason>. There is no fix yet. <gray><url>", prefixed = false)
    fun serviceUnsafeUnfixed(version: String, reason: String, url: String): Message

    @Msg("<red>The PCX service could not be reached (<error>); try again later.")
    fun serviceUnreachable(error: String): Message

    @Msg("<gold><bold>Ashlar Inventories</bold> releases</gold> <gray>(this server runs <version>)")
    fun changelogHeader(version: String): Message

    @Msg(value = "<yellow><version></yellow> <gray><date>", prefixed = false)
    fun changelogRelease(version: String, date: String): Message

    @Msg(value = "<gray> - <note>", prefixed = false)
    fun changelogNote(note: String): Message

    @Msg("<gray>No releases are listed yet.")
    fun changelogEmpty(): Message

    @Msg(value = "<green>Claimed <count> confiscated items for <player>", prefixed = false)
    fun vaultClaimedFor(count: String, player: String): Message

    @Msg(value = "<green>Claimed <count> confiscated items", prefixed = false)
    fun vaultClaimed(count: String): Message

    @Msg(value = "<yellow>You have no confiscated items to claim", prefixed = false)
    fun vaultNothing(): Message

    @Msg(value = "<yellow><count> items stay in the vault: they do not fit or cannot be read.", prefixed = false)
    fun vaultKept(count: String): Message

    @Msg(value = "<red>Items cannot be claimed right now. They are still in the vault.", prefixed = false)
    fun vaultNotNow(): Message

    @Msg(value = "<gold>You have <count> confiscated items", prefixed = false)
    fun vaultCountSelf(count: String): Message

    @Msg(value = "<gold><player> has <count> confiscated items", prefixed = false)
    fun vaultCountOther(player: String, count: String): Message

    @Msg(value = "<white><player><yellow> is not locked.", prefixed = false)
    fun unlockNotLocked(player: String): Message

    @Msg(value = "<green>Unlocked inventory for <white><bold><player>", prefixed = false)
    fun unlockUnlocked(player: String): Message

    @Msg(value = "<green>Your inventory has been unlocked.", prefixed = false)
    fun unlockNotify(): Message

    @Msg(value = "<red>Failed to unlock inventory.", prefixed = false)
    fun unlockFailed(): Message

    // ---- inventory -----------------------------------------------------------------------

    @Msg("<green>Inventory saved for <aqua><player></aqua>.")
    fun inventorySaved(player: String): Message

    @Msg("<green>Your inventory has been saved.")
    fun inventorySavedSelf(): Message

    @Msg("<green>Inventory loaded for <aqua><player></aqua>.")
    fun inventoryLoaded(player: String): Message

    @Msg("<red>Failed to save inventory for <aqua><player></aqua>.")
    fun inventorySaveFailed(player: String): Message

    @Msg("<red>Failed to load inventory for <aqua><player></aqua>.")
    fun inventoryLoadFailed(player: String): Message

    @Msg("<red>Your inventory is still being saved by another server. Please rejoin in a few seconds.")
    fun inventoryLockedElsewhere(): Message

    @Msg("<red>Your <aqua><group></aqua> inventory could not be read, so it was not loaded and nothing will be saved over it. Staff have been notified.")
    fun inventoryUnreadable(group: String): Message

    @Msg("<yellow><count> item(s) in your <aqua><group></aqua> inventory could not be read and were left out. Staff have been notified; a copy was kept.")
    fun inventoryItemsUnreadable(count: String, group: String): Message

    @Msg("<gray>Inventory switched: <aqua><from-group></aqua> → <green><to-group></green>")
    fun inventorySwitched(fromGroup: String, toGroup: String): Message

    @Msg("<green>Your inventory has been reset to the <aqua><template></aqua> template.")
    fun inventoryReset(template: String): Message

    // ---- status --------------------------------------------------------------------------

    @Msg(value = "<gold><bold>Ashlar Inventories status</bold></gold>", prefixed = false)
    fun statusHeader(): Message

    @Msg(value = "<gray>Storage: <white><type></white>, <green>connected</green>", prefixed = false)
    fun statusStorageConnected(type: String): Message

    @Msg(value = "<gray>Storage: <white><type></white>, <red>not connected since the start</red> <gray>(<since> s, <attempts> attempt(s) so far, next in <next> s)", prefixed = false)
    fun statusStorageConnecting(type: String, since: String, attempts: String, next: String): Message

    @Msg(value = "<gray>Storage: <white><type></white>, <red>connection lost</red> <gray>(<since> s ago, <attempts> attempt(s) so far, next in <next> s)", prefixed = false)
    fun statusStorageLost(type: String, since: String, attempts: String, next: String): Message

    @Msg(value = "<gray>Last error: <white><error>", prefixed = false)
    fun statusStorageError(error: String): Message

    @Msg(value = "<yellow>Protected mode: inventories are not switched, loaded or saved over until storage is back.", prefixed = false)
    fun statusProtected(): Message

    @Msg(value = "<gray>Saves waiting for storage: <white><count>", prefixed = false)
    fun statusPending(count: String): Message

    @Msg(value = "<gray>Online players not loaded yet (joined while storage was unavailable): <white><count>", prefixed = false)
    fun statusAwaiting(count: String): Message

    // ---- self ----------------------------------------------------------------------------

    @Msg("<red>This is turned off on this server.")
    fun selfServiceDisabled(): Message

    @Msg("<gray>Use <aqua>/ashinv mine view \\<group></aqua> to look at your inventory in another group, or <aqua>/ashinv mine death</aqua> to get back what you lost at your last death.")
    fun selfViewUsage(): Message

    @Msg(value = "<gray>Your other groups: <white><groups></white>", prefixed = false)
    fun selfViewGroups(groups: String): Message

    @Msg("<red>You are in <aqua><group></aqua>: that inventory is the one you are carrying.")
    fun selfViewCurrent(group: String): Message

    @Msg("<red>Leave creative mode to look at your inventories in other groups.")
    fun selfViewCreative(): Message

    @Msg(value = "<dark_aqua>Your <group> inventory", prefixed = false)
    fun selfViewTitle(group: String): Message

    @Msg("<gray>You have nothing stored in <aqua><group></aqua>.")
    fun selfViewEmpty(group: String): Message

    @Msg("<red>Your <aqua><group></aqua> inventory could not be read. Staff can see why in the console.")
    fun selfViewUnreadable(group: String): Message

    @Msg("<green><count> item stack(s) you lost at your last death are back in your inventory.")
    fun selfDeathRestored(count: String): Message

    @Msg(value = "<gray>That cost <aqua><cost></aqua>.", prefixed = false)
    fun selfDeathPaid(cost: String): Message

    @Msg("<red>There is nothing to restore from your last death.")
    fun selfDeathNone(): Message

    @Msg("<red>Your last death was too long ago to restore.")
    fun selfDeathTooOld(): Message

    @Msg("<red>You died in <aqua><group></aqua>; go back there to restore what you lost.")
    fun selfDeathOtherGroup(group: String): Message

    @Msg("<red>You can restore a death again in <aqua><seconds></aqua> seconds.")
    fun selfDeathCooldown(seconds: String): Message

    @Msg("<red>Make room for <aqua><count></aqua> item stack(s) in your inventory first.")
    fun selfDeathNoSpace(count: String): Message

    @Msg("<red>Restoring costs money, but there is no economy plugin to pay with. Please tell the staff.")
    fun selfDeathNoEconomy(): Message

    @Msg("<red>Restoring costs <aqua><cost></aqua>, which you cannot pay.")
    fun selfDeathCannotPay(cost: String): Message

    @Msg("<gray>Everything you dropped was picked up again; there is nothing to restore.")
    fun selfDeathNothingLeft(): Message

    @Msg("<red>Your items could not be restored right now. Nothing was given or paid.")
    fun selfDeathNotRecorded(): Message

    // ---- group ---------------------------------------------------------------------------

    @Msg("<green>Group <aqua><group></aqua> created successfully.")
    fun groupCreated(group: String): Message

    @Msg("<green>Group <aqua><group></aqua> deleted.")
    fun groupDeleted(group: String): Message

    @Msg("<red>Group <aqua><group></aqua> not found.")
    fun groupNotFound(group: String): Message

    @Msg("<red>Group <aqua><group></aqua> already exists.")
    fun groupAlreadyExists(group: String): Message

    @Msg("<red>Cannot delete the default group.")
    fun groupCannotDeleteDefault(): Message

    @Msg(value = "<gold><bold>Inventory Groups</bold></gold>", prefixed = false)
    fun groupListHeader(): Message

    @Msg(value = "<gray>• <aqua><group></aqua> <gray>(<count> worlds)</gray>", prefixed = false)
    fun groupListEntry(group: String, count: String): Message

    @Msg(value = "<gray>No groups configured.", prefixed = false)
    fun groupListEmpty(): Message

    @Msg(value = "<gold><bold>Group: <group></bold></gold>", prefixed = false)
    fun groupInfoHeader(group: String): Message

    @Msg(value = "<gray>Worlds: <white><worlds></white>", prefixed = false)
    fun groupInfoWorlds(worlds: String): Message

    @Msg(value = "<gray>Patterns: <white><patterns></white>", prefixed = false)
    fun groupInfoPatterns(patterns: String): Message

    @Msg(value = "<gray>Priority: <white><priority></white>", prefixed = false)
    fun groupInfoPriority(priority: String): Message

    @Msg(value = "<gray>Parent: <white><parent></white>", prefixed = false)
    fun groupInfoParent(parent: String): Message

    @Msg("<red>Ashlar Worlds decides which worlds share an inventory. Change it there: <aqua>/ashworlds group</aqua>")
    fun worldsElsewhere(): Message

    @Msg(value = "<gray>Ashlar Worlds decides which worlds belong to a group <dark_gray>(/ashworlds group)</dark_gray>.", prefixed = false)
    fun worldsStateFollowing(): Message

    @Msg(value = "<yellow>Held: Ashlar Worlds set the world groups and is not running. Nobody's inventory is switched until it is back or an admin runs <aqua>/ashinv group confirm</aqua>.", prefixed = false)
    fun worldsStateHolding(): Message

    @Msg("<red>Ashlar Worlds set the world groups and is not running. Inventories are not switched until it is back. If it is gone for good, choose with <aqua>/ashinv group confirm</aqua> which groups count now.")
    fun worldsHeldAdmin(): Message

    @Msg(value = "<gray>• <aqua>/ashinv group confirm file</aqua>: groups.yml decides, as it is now\n<gray>• <aqua>/ashinv group confirm last</aqua>: the groups Ashlar Worlds set last are written into groups.yml", prefixed = false)
    fun worldsConfirmHow(): Message

    @Msg("<yellow>Nothing is held, so there is nothing to confirm.")
    fun worldsConfirmNothing(): Message

    @Msg("<green>groups.yml decides from now on which worlds share an inventory.")
    fun worldsConfirmedFile(): Message

    @Msg("<green>The last groups of Ashlar Worlds are in groups.yml, which decides from now on.")
    fun worldsConfirmedLast(): Message

    // ---- pattern -------------------------------------------------------------------------

    @Msg("<green>Pattern <aqua><pattern></aqua> added to group <aqua><group></aqua>.")
    fun patternAdded(pattern: String, group: String): Message

    @Msg("<green>Pattern <aqua><pattern></aqua> removed from group <aqua><group></aqua>.")
    fun patternRemoved(pattern: String, group: String): Message

    @Msg("<red>Pattern <aqua><pattern></aqua> not found in group <aqua><group></aqua>.")
    fun patternNotFound(pattern: String, group: String): Message

    @Msg("<red>Invalid regex pattern: <aqua><pattern></aqua>")
    fun patternInvalid(pattern: String): Message

    @Msg("<red>Pattern <aqua><pattern></aqua> already exists in group <aqua><group></aqua>.")
    fun patternAlreadyExists(pattern: String, group: String): Message

    @Msg(value = "<gold><bold>Patterns for <group></bold></gold>", prefixed = false)
    fun patternListHeader(group: String): Message

    @Msg(value = "<gray>• <aqua><pattern></aqua>", prefixed = false)
    fun patternListEntry(pattern: String): Message

    @Msg(value = "<gray>No patterns configured for this group.", prefixed = false)
    fun patternListEmpty(): Message

    // ---- backup --------------------------------------------------------------------------

    @Msg("<green>Backup created: <aqua><name></aqua>")
    fun backupCreated(name: String): Message

    @Msg("<red>Failed to create backup. Check console for errors.")
    fun backupCreateFailed(): Message

    @Msg("<green>Backup <aqua><name></aqua> restored successfully.")
    fun backupRestored(name: String): Message

    @Msg("<yellow>Not restored for <aqua><count></aqua> player(s) who are online. Restore it again when they are off the network; the console lists them.")
    fun backupRestoreSkipped(count: String): Message

    @Msg("<red>Failed to restore backup. Check console for errors.")
    fun backupRestoreFailed(): Message

    @Msg("<green>Backup <aqua><name></aqua> deleted.")
    fun backupDeleted(name: String): Message

    @Msg("<red>Backup <aqua><name></aqua> not found.")
    fun backupNotFound(name: String): Message

    @Msg(value = "<gold><bold>Available Backups</bold></gold>", prefixed = false)
    fun backupListHeader(): Message

    @Msg(value = "<gray>• <aqua><name></aqua> <gray>(<time>, <size>)</gray>", prefixed = false)
    fun backupListEntry(name: String, time: String, size: String): Message

    @Msg(value = "<gray>No backups available.", prefixed = false)
    fun backupListEmpty(): Message

    @Msg("<gray>Backup in progress... Please wait.")
    fun backupInProgress(): Message

    @Msg("<red>Warning: This will overwrite current data! Use <aqua>/ashinv backup restore <name> confirm</aqua> to proceed.")
    fun backupRestoreConfirm(name: String): Message

    // ---- convert -------------------------------------------------------------------------

    @Msg("<gray>Starting conversion from <white><source></white>...")
    fun convertStarted(source: String): Message

    @Msg("<green>Conversion complete! <aqua><count></aqua> players migrated.")
    fun convertComplete(count: String): Message

    @Msg("<red>Conversion failed. Check console for errors.")
    fun convertFailed(): Message

    @Msg("<gray>Conversion already in progress.")
    fun convertInProgress(): Message

    @Msg(value = "Available types: <types>", prefixed = false)
    fun convertTypes(types: String): Message

    @Msg(value = "Source and target storage types cannot be the same.", prefixed = false)
    fun convertSameType(): Message

    @Msg(value = "Invalid <type> configuration: <error>", prefixed = false)
    fun convertInvalidFrom(type: String, error: String): Message

    @Msg(value = "Invalid <type> configuration: <error>", prefixed = false)
    fun convertInvalidTo(type: String, error: String): Message

    @Msg(value = "<count> errors occurred during migration. Check console for details.", prefixed = false)
    fun convertErrors(count: String): Message

    @Msg(value = "Error: <error>", prefixed = false)
    fun convertError(error: String): Message

    // ---- admin ---------------------------------------------------------------------------

    @Msg(value = "<dark_red>[Ashlar Inventories Error]</dark_red> <red><message></red>", prefixed = false)
    fun adminError(message: String): Message

    @Msg("<red>Could not save <white><player></white>'s <aqua><group></aqua> inventory; they keep it and stay in that group. See the console.")
    fun adminSwitchSaveFailed(player: String, group: String): Message

    @Msg("<red><white><player></white> was disconnected: another server still held their inventory lock. See the console.")
    fun adminLockedElsewhere(player: String): Message

    @Msg("<red>Could not read <white><player></white>'s <aqua><group></aqua> inventory (<white><error></white>). Nothing was applied or saved over it; see the console.")
    fun adminInventoryUnreadable(player: String, group: String, error: String): Message

    @Msg("<yellow><count> item(s) of <white><player></white>'s <aqua><group></aqua> inventory could not be read and were left out. A copy of the original record was kept; see the console.")
    fun adminItemsUnreadable(count: String, player: String, group: String): Message

    @Msg("<yellow><white><player></white> had <count> restricted item(s) blocked in group <aqua><group></aqua>.")
    fun adminRestrictionBlocked(player: String, count: String, group: String): Message

    @Msg("<yellow><white><player></white> had <count> restricted item(s) removed in group <aqua><group></aqua>.")
    fun adminRestrictionRemoved(player: String, count: String, group: String): Message

    @Msg("<red>Possible duplication: <white><player></white> - <type> (<severity>)")
    fun adminDupeDetected(player: String, type: String, severity: String): Message

    // ---- export --------------------------------------------------------------------------

    @Msg(value = "No data found for the player in group '<group>'", prefixed = false)
    fun exportTextNoData(group: String): Message

    @Msg(value = "Exported to <file>", prefixed = false)
    fun exportTextExported(file: String): Message

    @Msg(value = "Export failed: <error>", prefixed = false)
    fun exportTextFailed(error: String): Message

    @Msg(value = "No players found in group '<group>'", prefixed = false)
    fun exportTextNoPlayers(group: String): Message

    @Msg(value = "Exported <count> players to <file>", prefixed = false)
    fun exportTextExportedPlayers(count: String, file: String): Message

    @Msg(value = "File not found: <file>", prefixed = false)
    fun exportTextFileNotFound(file: String): Message

    @Msg(value = "Invalid JSON format: <error>", prefixed = false)
    fun exportTextInvalidJson(error: String): Message

    @Msg(value = "Validation failed: <error>", prefixed = false)
    fun exportTextValidationFailed(error: String): Message

    @Msg(value = "Import failed: file not found", prefixed = false)
    fun exportTextImportFileNotFound(): Message

    @Msg(value = "Import failed: invalid JSON format", prefixed = false)
    fun exportTextImportInvalidJson(): Message

    @Msg(value = "Import failed: <error>", prefixed = false)
    fun exportTextImportFailed(error: String): Message

    @Msg(value = "Invalid player UUID: <uuid>", prefixed = false)
    fun exportTextInvalidUuid(uuid: String): Message

    @Msg(value = "Export version <version> may not be fully compatible", prefixed = false)
    fun exportTextVersionWarning(version: String): Message

    @Msg(value = "Export contains no items", prefixed = false)
    fun exportTextNoItems(): Message

    @Msg(value = "Export contains no players", prefixed = false)
    fun exportTextNoPlayersInFile(): Message

    @Msg(value = "<count> player(s) have invalid UUIDs", prefixed = false)
    fun exportTextInvalidUuids(count: String): Message

    @Msg(value = "Import failed: invalid player UUID", prefixed = false)
    fun exportTextImportInvalidUuid(): Message

    @Msg(value = "Not imported: <error>", prefixed = false)
    fun exportTextNotImported(error: String): Message

    @Msg(value = "Import failed: the stored data of <player> could not be read and was left as it is", prefixed = false)
    fun exportTextImportUnreadable(player: String): Message

    @Msg(value = "Skipped: data already exists for the player (use --overwrite to replace it)", prefixed = false)
    fun exportTextSkippedExists(): Message

    @Msg(value = "Imported player <player>", prefixed = false)
    fun exportTextImportedPlayer(player: String): Message

    @Msg(value = "Failed to save player data", prefixed = false)
    fun exportTextSaveFailed(): Message

    @Msg(value = "Import failed: could not save player data", prefixed = false)
    fun exportTextImportSaveFailed(): Message

    @Msg(value = "Failed to save: <player>", prefixed = false)
    fun exportTextSaveFailedPlayer(player: String): Message

    @Msg(value = "Error importing <player>: <error>", prefixed = false)
    fun exportTextImportErrorPlayer(player: String, error: String): Message

    @Msg(value = "Imported <imported> player(s), skipped <skipped>, failed <failed>", prefixed = false)
    fun exportTextBulkSummary(imported: String, skipped: String, failed: String): Message

    @Msg(value = "<gold><bold>Available Exports</bold></gold>", prefixed = false)
    fun exportListHeader(): Message

    @Msg(value = "<gray>No export files found.", prefixed = false)
    fun exportListEmpty(): Message

    @Msg(value = "<gray>• <aqua><name></aqua> <gray>(<time>, <size>)</gray>", prefixed = false)
    fun exportListEntry(name: String, time: String, size: String): Message

    @Msg(value = "<gray>Exporting <target>...", prefixed = false)
    fun exportInProgress(target: String): Message

    @Msg(value = "<green>Export complete! <aqua><count></aqua> player(s) exported.", prefixed = false)
    fun exportSuccess(count: String): Message

    @Msg(value = "<green>Exported <aqua><player></aqua> (group: <aqua><group></aqua>) to file.", prefixed = false)
    fun exportPlayerSuccess(player: String, group: String): Message

    @Msg(value = "<red>Export failed: <error>", prefixed = false)
    fun exportFailed(error: String): Message

    @Msg(value = "<red>Player is offline. Please specify a group: <aqua>/ashinv export \\<player> \\<group></aqua>", prefixed = false)
    fun exportGroupRequired(): Message

    @Msg(value = "... and <count> more files", prefixed = false)
    fun exportListMore(count: String): Message

    @Msg(value = "Export directory: <path>", prefixed = false)
    fun exportDirectory(path: String): Message

    @Msg(value = "Export inventory data to JSON:\n\n  /ashinv export \\<player> [group] [file]\n    Export a single player's inventory\n    Group defaults to player's current group if online\n\n  /ashinv export all \\<group> [file]\n    Export all players in a group\n\n  /ashinv export list\n    List available export files\n\nFiles are saved to: plugins/Ashlar-Inventories/exports/", prefixed = false)
    fun exportHelp(): Message

    // ---- history -------------------------------------------------------------------------

    @Msg(value = "just now", prefixed = false)
    fun historyAgeNow(): Message

    @Msg(value = "yyyy-MM-dd HH:mm:ss z", prefixed = false)
    fun historyDateTime(): Message

    @Msg(value = "yyyy-MM-dd HH:mm:ss", prefixed = false)
    fun historyDateTimeTitle(): Message

    @Msg(value = "<count> minutes ago", prefixed = false)
    fun historyAgeMinutes(count: String): Message

    @Msg(value = "<count> hours ago", prefixed = false)
    fun historyAgeHours(count: String): Message

    @Msg(value = "<count> days ago", prefixed = false)
    fun historyAgeDays(count: String): Message

    @Msg(value = "<count> weeks ago", prefixed = false)
    fun historyAgeWeeks(count: String): Message

    @Msg(value = "<count> items", prefixed = false)
    fun historyContentsItems(count: String): Message

    @Msg(value = "<count> armor", prefixed = false)
    fun historyContentsArmor(count: String): Message

    @Msg(value = "off hand", prefixed = false)
    fun historyContentsOffhand(): Message

    @Msg(value = "<count> ender chest", prefixed = false)
    fun historyContentsEnder(count: String): Message

    @Msg(value = "empty", prefixed = false)
    fun historyContentsEmpty(): Message

    @Msg(value = "Killed by player <killer>", prefixed = false)
    fun historyDeathByPlayer(killer: String): Message

    @Msg(value = "Killed by <killer>", prefixed = false)
    fun historyDeathBy(killer: String): Message

    @Msg(value = "Unknown cause", prefixed = false)
    fun historyDeathUnknown(): Message

    // ---- label ---------------------------------------------------------------------------

    @Msg(value = "Inventory saved", prefixed = false)
    fun labelActionInventorySave(): Message

    @Msg(value = "Inventory loaded", prefixed = false)
    fun labelActionInventoryLoad(): Message

    @Msg(value = "Inventory cleared", prefixed = false)
    fun labelActionInventoryClear(): Message

    @Msg(value = "Items added", prefixed = false)
    fun labelActionItemAdd(): Message

    @Msg(value = "Items removed", prefixed = false)
    fun labelActionItemRemove(): Message

    @Msg(value = "Items changed", prefixed = false)
    fun labelActionItemModify(): Message

    @Msg(value = "Version restored", prefixed = false)
    fun labelActionVersionRestore(): Message

    @Msg(value = "Death restored", prefixed = false)
    fun labelActionDeathRestore(): Message

    @Msg(value = "Template applied", prefixed = false)
    fun labelActionTemplateApply(): Message

    @Msg(value = "Bulk operation", prefixed = false)
    fun labelActionBulkOperation(): Message

    @Msg(value = "Bulk clear", prefixed = false)
    fun labelActionBulkClear(): Message

    @Msg(value = "Bulk export", prefixed = false)
    fun labelActionBulkExport(): Message

    @Msg(value = "Bulk stats reset", prefixed = false)
    fun labelActionBulkResetStats(): Message

    @Msg(value = "Inventory locked", prefixed = false)
    fun labelActionLockApply(): Message

    @Msg(value = "Inventory unlocked", prefixed = false)
    fun labelActionLockRemove(): Message

    @Msg(value = "Staff edit", prefixed = false)
    fun labelActionAdminEdit(): Message

    @Msg(value = "Staff view", prefixed = false)
    fun labelActionAdminView(): Message

    @Msg(value = "Group changed", prefixed = false)
    fun labelActionGroupChange(): Message

    @Msg(value = "Server", prefixed = false)
    fun labelActorSystem(): Message

    @Msg(value = "Console", prefixed = false)
    fun labelActorConsole(): Message

    @Msg(value = "Every player in the group", prefixed = false)
    fun labelTargetBulk(): Message

    @Msg(value = "Survival", prefixed = false)
    fun labelGamemodeSurvival(): Message

    @Msg(value = "Creative", prefixed = false)
    fun labelGamemodeCreative(): Message

    @Msg(value = "Adventure", prefixed = false)
    fun labelGamemodeAdventure(): Message

    @Msg(value = "Spectator", prefixed = false)
    fun labelGamemodeSpectator(): Message

    @Msg(value = "Every group", prefixed = false)
    fun labelLockScopeAll(): Message

    @Msg(value = "Some groups", prefixed = false)
    fun labelLockScopeGroup(): Message

    @Msg(value = "Some slots", prefixed = false)
    fun labelLockScopeSlots(): Message

    @Msg(value = "Keep", prefixed = false)
    fun labelSlotModePreserve(): Message

    @Msg(value = "Locked", prefixed = false)
    fun labelSlotModeLock(): Message

    @Msg(value = "Synced", prefixed = false)
    fun labelSlotModeSync(): Message

    @Msg(value = "is", prefixed = false)
    fun labelOperatorEquals(): Message

    @Msg(value = "is not", prefixed = false)
    fun labelOperatorNotEquals(): Message

    @Msg(value = "is more than", prefixed = false)
    fun labelOperatorGreaterThan(): Message

    @Msg(value = "is less than", prefixed = false)
    fun labelOperatorLessThan(): Message

    @Msg(value = "is at least", prefixed = false)
    fun labelOperatorGreaterOrEqual(): Message

    @Msg(value = "is at most", prefixed = false)
    fun labelOperatorLessOrEqual(): Message

    @Msg(value = "contains", prefixed = false)
    fun labelOperatorContains(): Message

    @Msg(value = "Combine", prefixed = false)
    fun labelMergeStrategyCombine(): Message

    @Msg(value = "Replace", prefixed = false)
    fun labelMergeStrategyReplace(): Message

    @Msg(value = "Keep higher", prefixed = false)
    fun labelMergeStrategyKeepHigher(): Message

    @Msg(value = "Manual", prefixed = false)
    fun labelMergeStrategyManual(): Message

    @Msg(value = "Delete", prefixed = false)
    fun labelViolationRemove(): Message

    @Msg(value = "Drop", prefixed = false)
    fun labelViolationDrop(): Message

    @Msg(value = "Block the switch", prefixed = false)
    fun labelViolationPrevent(): Message

    @Msg(value = "Move to vault", prefixed = false)
    fun labelViolationVault(): Message

    // ---- failure -------------------------------------------------------------------------

    @Msg(value = "Version <version> not found", prefixed = false)
    fun failureVersionNotFound(version: String): Message

    @Msg(value = "that version belongs to another player", prefixed = false)
    fun failureVersionOtherPlayer(): Message

    @Msg(value = "<player> is no longer online", prefixed = false)
    fun failurePlayerOffline(player: String): Message

    @Msg(value = "Death record <death> not found", prefixed = false)
    fun failureDeathNotFound(death: String): Message

    @Msg(value = "that death record belongs to another player", prefixed = false)
    fun failureDeathOtherPlayer(): Message

    @Msg(value = "source and target storage types are the same", prefixed = false)
    fun failureConvertSameType(): Message

    @Msg(value = "a storage conversion is already running", prefixed = false)
    fun failureConvertRunning(): Message

    @Msg(value = "no SQLite file is configured", prefixed = false)
    fun failureSqliteNoFile(): Message

    @Msg(value = "no <type> host is configured", prefixed = false)
    fun failureServerNoHost(type: String): Message

    @Msg(value = "no <type> database is configured", prefixed = false)
    fun failureServerNoDatabase(type: String): Message

    @Msg(value = "Template '<template>' already exists", prefixed = false)
    fun failureTemplateExists(template: String): Message

    @Msg(value = "Template '<template>' not found", prefixed = false)
    fun failureTemplateNotFound(template: String): Message

    @Msg(value = "the template could not be saved", prefixed = false)
    fun failureTemplateNotSaved(): Message

    @Msg(value = "Group '<group>' already exists", prefixed = false)
    fun failureGroupExists(group: String): Message

    @Msg(value = "a world pattern is not a valid regular expression", prefixed = false)
    fun failureGroupBadPattern(): Message

    @Msg(value = "the default group cannot be deleted", prefixed = false)
    fun failureGroupDefault(): Message

    @Msg(value = "Group '<group>' not found", prefixed = false)
    fun failureGroupNotFound(group: String): Message

    @Msg(value = "Ashlar Worlds decides which worlds are in which group; change it there", prefixed = false)
    fun failureWorldsElsewhere(): Message

    @Msg(value = "'<pattern>' is not a valid pattern, or the group has it already", prefixed = false)
    fun failurePatternInvalid(pattern: String): Message

    @Msg(value = "Pattern '<pattern>' not found", prefixed = false)
    fun failurePatternNotFound(pattern: String): Message

    @Msg(value = "Backup '<backup>' not found", prefixed = false)
    fun failureBackupNotFound(backup: String): Message

    @Msg(value = "the backup file could not be deleted", prefixed = false)
    fun failureBackupNotDeleted(): Message

    @Msg(value = "the player is already in the temporary group '<group>'", prefixed = false)
    fun failureTempgroupAlready(group: String): Message

    @Msg(value = "another plugin cancelled the temporary group", prefixed = false)
    fun failureTempgroupCancelled(): Message

    @Msg(value = "the player has no temporary group", prefixed = false)
    fun failureTempgroupNone(): Message

    @Msg(value = "the player's inventory is not loaded yet; try again in a moment", prefixed = false)
    fun failureTempgroupNotHeld(): Message

    @Msg(value = "the player could not be switched to '<group>'; nothing was changed", prefixed = false)
    fun failureTempgroupSwitch(group: String): Message

    @Msg(value = "the inventory of <player> in '<group>' is in use: they are online with it, or on another server", prefixed = false)
    fun failureRecordInUse(player: String, group: String): Message

    @Msg(value = "another plugin refused the change (<reason>)", prefixed = false)
    fun failureRecordRefused(reason: String): Message

    @Msg(value = "an item in the file cannot be read on this server (<item>)", prefixed = false)
    fun failureExportItem(item: String): Message

    @Msg(value = "the backup before the cleanup failed: <error>", prefixed = false)
    fun failureExpirationBackup(error: String): Message

    @Msg(value = "the data of <player> could not be deleted: <error>", prefixed = false)
    fun failureExpirationDelete(player: String, error: String): Message

    @Msg(value = "not a pattern: use MATERIAL, MATERIAL:* or MATERIAL:ENCHANTMENT:LEVEL", prefixed = false)
    fun failureItemPatternFormat(): Message

    @Msg(value = "unknown material: <material>", prefixed = false)
    fun failureItemPatternMaterial(material: String): Message

    @Msg(value = "not an enchantment level: <level>", prefixed = false)
    fun failureItemPatternLevel(level: String): Message

    @Msg(value = "unknown enchantment: <enchantment>", prefixed = false)
    fun failureItemPatternEnchantment(enchantment: String): Message

    // ---- merge ---------------------------------------------------------------------------

    @Msg(value = "no stored inventory of the player in group '<group>'", prefixed = false)
    fun mergeMsgNoSource(group: String): Message

    @Msg(value = "<gray>The target is empty; the source is copied as it is.", prefixed = false)
    fun mergeMsgTargetEmpty(): Message

    @Msg(value = "the merged inventory could not be saved", prefixed = false)
    fun mergeMsgSaveFailed(): Message

    @Msg(value = "<error>; nothing was changed", prefixed = false)
    fun mergeMsgRefused(error: String): Message

    @Msg(value = "no merge is waiting; use /ashinv merge to start one", prefixed = false)
    fun mergeMsgNoPending(): Message

    @Msg(value = "the merge waited too long; start it again", prefixed = false)
    fun mergeMsgExpired(): Message

    @Msg(value = "<gray>The target inventory is replaced with the source inventory.", prefixed = false)
    fun mergeMsgReplace(): Message

    @Msg(value = "<gray>Inventories combined.", prefixed = false)
    fun mergeMsgCombined(): Message

    @Msg(value = "<gray>Inventories combined. <count> item(s) do not fit and stay in the source group only.", prefixed = false)
    fun mergeMsgCombinedOverflow(count: String): Message

    @Msg(value = "<gray>Kept the higher count of each item.", prefixed = false)
    fun mergeMsgHigher(): Message

    @Msg(value = "<yellow><count> conflict(s) found. Resolve them in the merge menu before confirming.", prefixed = false)
    fun mergeMsgConflictsFound(count: String): Message

    @Msg(value = "<gray>No conflicts. Ready to merge.", prefixed = false)
    fun mergeMsgNoConflicts(): Message

    @Msg(value = "<count> conflict(s) still unresolved", prefixed = false)
    fun mergeMsgUnresolved(count: String): Message

    @Msg(value = "<gray>Merge done; every conflict resolved.", prefixed = false)
    fun mergeMsgResolved(): Message

    @Msg(value = "<gray>Merge done.", prefixed = false)
    fun mergeMsgDone(): Message

    @Msg(value = "<gray>No pending merge operation. Use <aqua>/ashinv merge</aqua> to start one.", prefixed = false)
    fun mergeNoPending(): Message

    @Msg(value = "<red><count> conflict(s) still unresolved. Use the GUI or resolve all conflicts before confirming.", prefixed = false)
    fun mergeUnresolvedConflicts(count: String): Message

    @Msg(value = "<green>Merge completed! <aqua><player></aqua>'s inventory merged from <aqua><source></aqua> to <aqua><target></aqua>.", prefixed = false)
    fun mergeConfirmed(player: String, source: String, target: String): Message

    @Msg(value = "<yellow>Warning: <aqua><count></aqua> item(s) did not fit and stay in the source group only.", prefixed = false)
    fun mergeOverflowWarning(count: String): Message

    @Msg(value = "<red>Merge failed: <error>", prefixed = false)
    fun mergeFailed(error: String): Message

    @Msg(value = "<gray>Merge operation cancelled.", prefixed = false)
    fun mergeCancelled(): Message

    @Msg(value = "<red>Source and target groups cannot be the same.", prefixed = false)
    fun mergeSameGroup(): Message

    @Msg(value = "<gold><bold>Merge Preview</bold></gold> <gray>(<player>)</gray>", prefixed = false)
    fun mergePreviewHeader(player: String): Message

    @Msg(value = "<yellow>Conflicts found: <aqua><count></aqua>", prefixed = false)
    fun mergeConflictsFound(count: String): Message

    @Msg(value = "<yellow>Items that won't fit: <aqua><count></aqua>", prefixed = false)
    fun mergeOverflowPreview(count: String): Message

    @Msg(value = "<gray>Use <aqua>/ashinv merge gui</aqua> to resolve conflicts manually.", prefixed = false)
    fun mergeUseGui(): Message

    @Msg(value = "<gray>Use <aqua>/ashinv merge confirm</aqua> to execute the merge, or <aqua>/ashinv merge cancel</aqua> to cancel.", prefixed = false)
    fun mergeConfirmPrompt(): Message

    @Msg(value = "Merge inventories between groups:\n\n  /ashinv merge \\<player> \\<source> \\<target> [strategy] [--preview]\n    Merge player's inventory from source group to target group\n\n  Strategies:\n    combine     - Add items, stack where possible (default)\n    replace     - Replace target with source\n    keep_higher - Keep item with higher count per slot\n    manual      - Resolve conflicts manually via GUI\n\n  /ashinv merge confirm\n    Confirm a pending merge operation\n\n  /ashinv merge cancel\n    Cancel a pending merge operation\n\n  /ashinv merge gui\n    Open merge preview GUI for manual resolution", prefixed = false)
    fun mergeHelp(): Message

    // ---- gui -----------------------------------------------------------------------------

    @Msg(value = "Matches the restriction <pattern>", prefixed = false)
    fun guiVaultReasonRestricted(pattern: String): Message

    @Msg(value = "Not allowed in this group", prefixed = false)
    fun guiVaultReasonRestrictedItem(): Message

    @Msg(value = "<red>Could not load this menu; see the console.", prefixed = false)
    fun guiLoadFailed(): Message

    @Msg(value = "<red>Back", prefixed = false)
    fun guiBack(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiClose(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiPreviousPage(): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiNextPage(): Message

    @Msg(value = "Current page: <page>", prefixed = false)
    fun guiCurrentPage(page: String): Message

    @Msg(value = "<green>Confirm", prefixed = false)
    fun guiConfirm(): Message

    @Msg(value = "<red>Cancel", prefixed = false)
    fun guiCancel(): Message

    @Msg(value = "Yes", prefixed = false)
    fun guiYes(): Message

    @Msg(value = "No", prefixed = false)
    fun guiNo(): Message

    @Msg(value = "<aqua>Manage Groups", prefixed = false)
    fun guiMainManageGroups(): Message

    @Msg(value = "View and edit inventory groups\n\nClick to open group management", prefixed = false)
    fun guiMainManageGroupsLore(): Message

    @Msg(value = "<green>Manage Worlds", prefixed = false)
    fun guiMainManageWorlds(): Message

    @Msg(value = "Assign worlds to groups\n\nClick to open world management", prefixed = false)
    fun guiMainManageWorldsLore(): Message

    @Msg(value = "<aqua>Player Management", prefixed = false)
    fun guiMainPlayerManagement(): Message

    @Msg(value = "View and manage player inventories\n\nClick to browse players", prefixed = false)
    fun guiMainPlayerManagementLore(): Message

    @Msg(value = "<light_purple>Storage Info", prefixed = false)
    fun guiMainStorageInfo(): Message

    @Msg(value = "View storage statistics\nand system information", prefixed = false)
    fun guiMainStorageInfoLore(): Message

    @Msg(value = "<gold>Template Manager", prefixed = false)
    fun guiMainTemplateManager(): Message

    @Msg(value = "Create and manage inventory templates\n\nTemplates can be applied to\nplayers or entire groups\n\nClick to open", prefixed = false)
    fun guiMainTemplateManagerLore(): Message

    @Msg(value = "<yellow>Group Browser", prefixed = false)
    fun guiMainGroupBrowser(): Message

    @Msg(value = "Browse groups with player counts\n\nQuick actions for groups\nlike clear or apply templates\n\nClick to open", prefixed = false)
    fun guiMainGroupBrowserLore(): Message

    @Msg(value = "<light_purple>Bulk Operations", prefixed = false)
    fun guiMainBulkOperations(): Message

    @Msg(value = "Perform operations on all\nplayers in a group\n\nClear, apply templates,\nreset stats, or export\n\nClick to open", prefixed = false)
    fun guiMainBulkOperationsLore(): Message

    @Msg(value = "<aqua>Inventory Search", prefixed = false)
    fun guiMainInventorySearch(): Message

    @Msg(value = "Search for items across\nall player inventories\n\nFind by material, name,\nor enchantment\n\nClick to open", prefixed = false)
    fun guiMainInventorySearchLore(): Message

    @Msg(value = "<gold>Ashlar Inventories", prefixed = false)
    fun guiMainXinventories(): Message

    @Msg(value = "Per-world inventory management\n\nUse /ashinv help for commands", prefixed = false)
    fun guiMainXinventoriesLore(): Message

    @Msg(value = "\nClick to open", prefixed = false)
    fun guiMainToolClick(): Message

    @Msg(value = "<dark_aqua>Ashlar Inventories Admin", prefixed = false)
    fun guiMainTitle(): Message

    @Msg(value = "<red>Lock Manager", prefixed = false)
    fun guiMainLockManager(): Message

    @Msg(value = "View, add and remove\ninventory locks", prefixed = false)
    fun guiMainLockManagerLore(): Message

    @Msg(value = "<gold>Economy Overview", prefixed = false)
    fun guiMainEconomyOverview(): Message

    @Msg(value = "Balances per group\nand player", prefixed = false)
    fun guiMainEconomyOverviewLore(): Message

    @Msg(value = "<yellow>Statistics", prefixed = false)
    fun guiMainStatistics(): Message

    @Msg(value = "Storage, cache and timing\nstatistics, and the audit log", prefixed = false)
    fun guiMainStatisticsLore(): Message

    @Msg(value = "<blue>Backups", prefixed = false)
    fun guiMainBackups(): Message

    @Msg(value = "Create, restore and\ndelete backups", prefixed = false)
    fun guiMainBackupsLore(): Message

    @Msg(value = "<green>Import", prefixed = false)
    fun guiMainImport(): Message

    @Msg(value = "Import from another\ninventory plugin", prefixed = false)
    fun guiMainImportLore(): Message

    @Msg(value = "<aqua>Export", prefixed = false)
    fun guiMainExport(): Message

    @Msg(value = "Export player data\nto JSON files", prefixed = false)
    fun guiMainExportLore(): Message

    @Msg(value = "<dark_green>Shared Slots", prefixed = false)
    fun guiMainSharedSlots(): Message

    @Msg(value = "Slots kept the same\nin every group", prefixed = false)
    fun guiMainSharedSlotsLore(): Message

    @Msg(value = "<red>You don't have permission to open <menu>.", prefixed = false)
    fun guiMainNoPermission(menu: String): Message

    @Msg(value = "<gold>=== Storage Info ===\n<gray>Type: <type>\n<gray>Cache: <size>/<max>\n<gray>Hit Rate: <rate>%", prefixed = false)
    fun guiMainStorageInfoChat(type: String, size: String, max: String, rate: String): Message

    @Msg(value = "<gold>Version History", prefixed = false)
    fun guiVersionsVersionHistory(): Message

    @Msg(value = "Player: <player>", prefixed = false)
    fun guiVersionsVersionHistoryLore(player: String): Message

    @Msg(value = "\nTotal versions: <versions>", key = "gui-versions-version-history-lore-2", prefixed = false)
    fun guiVersionsVersionHistoryLore2(versions: String): Message

    @Msg(value = "<red>No Versions", prefixed = false)
    fun guiVersionsNoVersions(): Message

    @Msg(value = "No saved versions found\n\nVersions are created on:\n- World changes\n- Disconnects\n- Manual snapshots", prefixed = false)
    fun guiVersionsNoVersionsLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiVersionsPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiVersionsPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiVersionsPage(page: String, pages: String): Message

    @Msg(value = "<versions> total versions", prefixed = false)
    fun guiVersionsPageLore(versions: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiVersionsNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiVersionsNextPageLore(page: String): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiVersionsBack(): Message

    @Msg(value = "Return to player details", prefixed = false)
    fun guiVersionsBackLore(): Message

    @Msg(value = "<aqua>Filter by Group", prefixed = false)
    fun guiVersionsFilterByGroup(): Message

    @Msg(value = "\nClick to toggle filter", prefixed = false)
    fun guiVersionsFilterByGroupLore(): Message

    @Msg(value = "<green>Create Snapshot", prefixed = false)
    fun guiVersionsCreateSnapshot(): Message

    @Msg(value = "Create a manual version snapshot\nof the player's current inventory", prefixed = false)
    fun guiVersionsCreateSnapshotLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiVersionsClose(): Message

    @Msg(value = "<gold>Version Info", prefixed = false)
    fun guiVersionsVersionInfo(): Message

    @Msg(value = "Created: <time>\nTrigger: <trigger>\nGroup: <group>", prefixed = false)
    fun guiVersionsVersionInfoLore(time: String, trigger: String, group: String): Message

    @Msg(value = "<green>Player Stats", prefixed = false)
    fun guiVersionsPlayerStats(): Message

    @Msg(value = "Level: <level>\nHealth: <health>/<max-health>\nFood: <food>", prefixed = false)
    fun guiVersionsPlayerStatsLore(level: String, health: String, maxHealth: String, food: String): Message

    @Msg(value = "<yellow>Changed Items", prefixed = false)
    fun guiVersionsChangedItems(): Message

    @Msg(value = "Items marked \"Changed since this version\"\nare different in the current inventory", prefixed = false)
    fun guiVersionsChangedItemsLore(): Message

    @Msg(value = "<gray>Back to Versions", prefixed = false)
    fun guiVersionsBackToVersions(): Message

    @Msg(value = "Return to version list", prefixed = false)
    fun guiVersionsBackToVersionsLore(): Message

    @Msg(value = "<green>Restore This Version", prefixed = false)
    fun guiVersionsRestoreThisVersion(): Message

    @Msg(value = "Click to restore this version\nto the player's inventory", prefixed = false)
    fun guiVersionsRestoreThisVersionLore(): Message

    @Msg(value = "<red>Close", key = "gui-versions-close-2", prefixed = false)
    fun guiVersionsClose2(): Message

    @Msg(value = "<red>Cannot restore: <player> is not online.", prefixed = false)
    fun guiVersionsRestoreOffline(player: String): Message

    @Msg(value = "<green>Successfully restored version from <time>!", prefixed = false)
    fun guiVersionsRestored(time: String): Message

    @Msg(value = "<yellow>Your inventory has been restored by <admin>.", prefixed = false)
    fun guiVersionsRestoredTarget(admin: String): Message

    @Msg(value = "<red>Failed to restore version: <error>", prefixed = false)
    fun guiVersionsRestoreFailed(error: String): Message

    @Msg(value = "<red>Error restoring version: <error>", prefixed = false)
    fun guiVersionsRestoreError(error: String): Message

    @Msg(value = "<green>Version deleted successfully.", prefixed = false)
    fun guiVersionsDeleted(): Message

    @Msg(value = "<red>Failed to delete version.", prefixed = false)
    fun guiVersionsDeleteFailed(): Message

    @Msg(value = "<red>Error deleting version: <error>", prefixed = false)
    fun guiVersionsDeleteError(error: String): Message

    @Msg(value = "<red>Player is no longer online.", prefixed = false)
    fun guiVersionsPlayerOffline(): Message

    @Msg(value = "<green>Created manual snapshot for <player>.", prefixed = false)
    fun guiVersionsSnapshotCreated(player: String): Message

    @Msg(value = "<red>Failed to create snapshot.", prefixed = false)
    fun guiVersionsSnapshotFailed(): Message

    @Msg(value = "<red>Error creating snapshot: <error>", prefixed = false)
    fun guiVersionsSnapshotError(error: String): Message

    @Msg(value = "<yellow>Use the version browser to restore. Right-click on the version.", prefixed = false)
    fun guiVersionsPreviewRestoreHint(): Message

    @Msg(value = "<dark_aqua>Versions: <player>", prefixed = false)
    fun guiVersionsTitle(player: String): Message

    @Msg(value = "Group: <group>", prefixed = false)
    fun guiVersionsFilterGroup(group: String): Message

    @Msg(value = "All groups", prefixed = false)
    fun guiVersionsFilterAll(): Message

    @Msg(value = "Current: <group>", prefixed = false)
    fun guiVersionsFilterCurrent(group: String): Message

    @Msg(value = "Showing all groups", prefixed = false)
    fun guiVersionsFilterShowingAll(): Message

    @Msg(value = "<gold>Version #<number>", prefixed = false)
    fun guiVersionsEntry(number: String): Message

    @Msg(value = "Time: <time>\n<dark_gray>(<relative>)\n", prefixed = false)
    fun guiVersionsEntryTime(time: String, relative: String): Message

    @Msg(value = "<white>Trigger: ", prefixed = false)
    fun guiVersionsEntryTrigger(): Message

    @Msg(value = "<aqua>World Change", prefixed = false)
    fun guiVersionsTriggerWorldChange(): Message

    @Msg(value = "<yellow>Disconnect", prefixed = false)
    fun guiVersionsTriggerDisconnect(): Message

    @Msg(value = "<green>Manual Snapshot", prefixed = false)
    fun guiVersionsTriggerManual(): Message

    @Msg(value = "<red>Death", prefixed = false)
    fun guiVersionsTriggerDeath(): Message

    @Msg(value = "<light_purple>Scheduled", prefixed = false)
    fun guiVersionsTriggerScheduled(): Message

    @Msg(value = "Group: <group>", prefixed = false)
    fun guiVersionsEntryGroup(group: String): Message

    @Msg(value = "Gamemode: <gamemode>", prefixed = false)
    fun guiVersionsEntryGamemode(gamemode: String): Message

    @Msg(value = "\n<aqua>Contents: <contents>", prefixed = false)
    fun guiVersionsEntryContents(contents: String): Message

    @Msg(value = "<dark_gray>World: <world>", prefixed = false)
    fun guiVersionsEntryWorld(world: String): Message

    @Msg(value = "<dark_gray>Reason: <reason>", prefixed = false)
    fun guiVersionsEntryReason(reason: String): Message

    @Msg(value = "\n<yellow>Left-click: Preview\n<green>Right-click: Restore\n<red>Shift-right: Delete", prefixed = false)
    fun guiVersionsEntryActions(): Message

    @Msg(value = "<dark_aqua>Restore Version?", prefixed = false)
    fun guiVersionsRestoreTitle(): Message

    @Msg(value = "Restore version from <time>", prefixed = false)
    fun guiVersionsRestoreLine1(time: String): Message

    @Msg(value = "This will overwrite their current inventory!", prefixed = false)
    fun guiVersionsRestoreLine2(): Message

    @Msg(value = "<dark_red>Delete Version?", prefixed = false)
    fun guiVersionsDeleteTitle(): Message

    @Msg(value = "Delete version from <time>", prefixed = false)
    fun guiVersionsDeleteLine1(time: String): Message

    @Msg(value = "This action cannot be undone!", prefixed = false)
    fun guiVersionsDeleteLine2(): Message

    @Msg(value = "<dark_aqua>Version: <time>", prefixed = false)
    fun guiVersionsPreviewTitle(time: String): Message

    @Msg(value = "<dark_gray>Empty Helmet Slot", prefixed = false)
    fun guiEmptyHelmet(): Message

    @Msg(value = "<dark_gray>Empty Chestplate Slot", prefixed = false)
    fun guiEmptyChestplate(): Message

    @Msg(value = "<dark_gray>Empty Leggings Slot", prefixed = false)
    fun guiEmptyLeggings(): Message

    @Msg(value = "<dark_gray>Empty Boots Slot", prefixed = false)
    fun guiEmptyBoots(): Message

    @Msg(value = "<dark_gray>Empty Offhand Slot", prefixed = false)
    fun guiEmptyOffhand(): Message

    @Msg(value = "<yellow>Changed since this version", prefixed = false)
    fun guiVersionsChanged(): Message

    @Msg(value = "<red>Currently: Empty", prefixed = false)
    fun guiVersionsCurrentlyEmpty(): Message

    @Msg(value = "Currently: <item> x<amount>", prefixed = false)
    fun guiVersionsCurrently(item: String, amount: String): Message

    @Msg(value = "<dark_gray>(unchanged)", prefixed = false)
    fun guiVersionsUnchanged(): Message

    @Msg(value = "<red>Item Added Since", prefixed = false)
    fun guiVersionsAddedSince(): Message

    @Msg(value = "This slot was empty in this version\n\n<aqua>Currently: <item> x<amount>", prefixed = false)
    fun guiVersionsAddedSinceLore(item: String, amount: String): Message

    @Msg(value = "<red>Death Recovery", prefixed = false)
    fun guiDeathsDeathRecovery(): Message

    @Msg(value = "Player: <player>\n\nTotal death records: <count>\n\nClick a death to view/restore", prefixed = false)
    fun guiDeathsDeathRecoveryLore(player: String, count: String): Message

    @Msg(value = "<green>No Deaths Recorded", prefixed = false)
    fun guiDeathsNoDeathsRecorded(): Message

    @Msg(value = "This player has no recorded deaths\n\nDeaths are recorded when:\n- Death recovery is enabled\n- Player dies in a tracked world", prefixed = false)
    fun guiDeathsNoDeathsRecordedLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiDeathsPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiDeathsPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiDeathsPage(page: String, pages: String): Message

    @Msg(value = "<count> total deaths", prefixed = false)
    fun guiDeathsPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiDeathsNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiDeathsNextPageLore(page: String): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiDeathsBack(): Message

    @Msg(value = "Return to player details", prefixed = false)
    fun guiDeathsBackLore(): Message

    @Msg(value = "<aqua>Death Statistics", prefixed = false)
    fun guiDeathsDeathStatistics(): Message

    @Msg(value = "Total deaths: <count>\n", prefixed = false)
    fun guiDeathsDeathStatisticsLore(count: String): Message

    @Msg(value = "<light_purple>Teleport to Death Location", prefixed = false)
    fun guiDeathsTeleportToDeathLocation(): Message

    @Msg(value = "Most recent death location:\n<location>\n\nClick to teleport", prefixed = false)
    fun guiDeathsTeleportToDeathLocationLore(location: String): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiDeathsClose(): Message

    @Msg(value = "<red>Death Info", prefixed = false)
    fun guiDeathsDeathInfo(): Message

    @Msg(value = "Time: <time>\nCause: <cause>\nLocation: <location>", prefixed = false)
    fun guiDeathsDeathInfoLore(time: String, cause: String, location: String): Message

    @Msg(value = "<green>Player Stats at Death", prefixed = false)
    fun guiDeathsPlayerStatsAtDeath(): Message

    @Msg(value = "Level: <level>\nXP Progress: <xp>%\nHealth: <health>\nFood: <food>", prefixed = false)
    fun guiDeathsPlayerStatsAtDeathLore(level: String, xp: String, health: String, food: String): Message

    @Msg(value = "<aqua>Inventory Contents", prefixed = false)
    fun guiDeathsInventoryContents(): Message

    @Msg(value = "Main inventory: <main> items\nArmor: <armor> pieces\nOffhand: <offhand>\n\nTotal: <total> items", prefixed = false)
    fun guiDeathsInventoryContentsLore(main: String, armor: String, offhand: String, total: String): Message

    @Msg(value = "<gray>Back to Deaths", prefixed = false)
    fun guiDeathsBackToDeaths(): Message

    @Msg(value = "Return to death list", prefixed = false)
    fun guiDeathsBackToDeathsLore(): Message

    @Msg(value = "<green>Restore This Death", prefixed = false)
    fun guiDeathsRestoreThisDeath(): Message

    @Msg(value = "Click to restore this death\ninventory to the player\n\nWarning: This will overwrite\ntheir current inventory!", prefixed = false)
    fun guiDeathsRestoreThisDeathLore(): Message

    @Msg(value = "<red>Close", key = "gui-deaths-close-2", prefixed = false)
    fun guiDeathsClose2(): Message

    @Msg(value = "<red>Cannot restore: <player> is not online.", prefixed = false)
    fun guiDeathsRestoreOffline(player: String): Message

    @Msg(value = "<green>Successfully restored death inventory from <time>!", prefixed = false)
    fun guiDeathsRestored(time: String): Message

    @Msg(value = "<yellow>Your death inventory has been restored by <admin>.", prefixed = false)
    fun guiDeathsRestoredTarget(admin: String): Message

    @Msg(value = "<red>Failed to restore death inventory: <error>", prefixed = false)
    fun guiDeathsRestoreFailed(error: String): Message

    @Msg(value = "<red>Error restoring death inventory: <error>", prefixed = false)
    fun guiDeathsRestoreError(error: String): Message

    @Msg(value = "<green>Death record deleted successfully.", prefixed = false)
    fun guiDeathsDeleted(): Message

    @Msg(value = "<red>Failed to delete death record.", prefixed = false)
    fun guiDeathsDeleteFailed(): Message

    @Msg(value = "<red>Error deleting death record: <error>", prefixed = false)
    fun guiDeathsDeleteError(error: String): Message

    @Msg(value = "<red>World '<world>' not found!", prefixed = false)
    fun guiDeathsWorldNotFound(world: String): Message

    @Msg(value = "Most recent: <time>", prefixed = false)
    fun guiDeathsMostRecent(time: String): Message

    @Msg(value = "No deaths recorded", prefixed = false)
    fun guiDeathsNoneRecorded(): Message

    @Msg(value = "<dark_aqua>Deaths: <player>", prefixed = false)
    fun guiDeathsTitle(player: String): Message

    @Msg(value = "<dark_aqua>Death: <time>", prefixed = false)
    fun guiDeathsPreviewTitle(time: String): Message

    @Msg(value = "<red>Death #<number>", prefixed = false)
    fun guiDeathsEntry(number: String): Message

    @Msg(value = "Time: <time>\n<dark_gray>(<relative>)\n\n<white>Cause: <cause>\nLocation: <location>\nGroup: <group>\n\n<aqua>Contents: <contents>\n\n<yellow>Left-click: Preview inventory\n<green>Right-click: Restore to player\n<red>Shift-right: Delete record", prefixed = false)
    fun guiDeathsEntryLore(time: String, relative: String, cause: String, location: String, group: String, contents: String): Message

    @Msg(value = "<dark_aqua>Restore Death Inventory?", prefixed = false)
    fun guiDeathsRestoreTitle(): Message

    @Msg(value = "Restore inventory from death <time>", prefixed = false)
    fun guiDeathsRestoreLine1(time: String): Message

    @Msg(value = "<dark_red>Delete Death Record?", prefixed = false)
    fun guiDeathsDeleteTitle(): Message

    @Msg(value = "Delete death record from <time>", prefixed = false)
    fun guiDeathsDeleteLine1(time: String): Message

    @Msg(value = "<green>Teleported to death location: <location>", prefixed = false)
    fun guiDeathsTeleported(location: String): Message

    @Msg(value = "<red>Unreadable Data", prefixed = false)
    fun guiEditorUnreadableData(): Message

    @Msg(value = "The stored inventory could not be read\nand is left as it is. See the console.", prefixed = false)
    fun guiEditorUnreadableDataLore(): Message

    @Msg(value = "<red>No Data", prefixed = false)
    fun guiEditorNoData(): Message

    @Msg(value = "No inventory data found for this group\nCannot edit non-existent data", prefixed = false)
    fun guiEditorNoDataLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiEditorBack(): Message

    @Msg(value = "Return to player details", prefixed = false)
    fun guiEditorBackLore(): Message

    @Msg(value = "<green>Save Changes", prefixed = false)
    fun guiEditorSaveChanges(): Message

    @Msg(value = "Click to save now\nChanges are also saved when you close\n", prefixed = false)
    fun guiEditorSaveChangesLore(): Message

    @Msg(value = "<gray>Back", key = "gui-editor-back-2", prefixed = false)
    fun guiEditorBack2(): Message

    @Msg(value = "Save and return to player details", key = "gui-editor-back-2-lore", prefixed = false)
    fun guiEditorBack2Lore(): Message

    @Msg(value = "<dark_red>Clear Inventory", prefixed = false)
    fun guiEditorClearInventory(): Message

    @Msg(value = "Remove all items from inventory\n\nShift-click to confirm", prefixed = false)
    fun guiEditorClearInventoryLore(): Message

    @Msg(value = "<aqua>Instructions", prefixed = false)
    fun guiEditorInstructions(): Message

    @Msg(value = "Move items like in a chest:\nClick, drag, split or shift-click them\nin and out of your own inventory.\nArmor and offhand are view only.\n\nChanges are saved when you close.", prefixed = false)
    fun guiEditorInstructionsLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiEditorClose(): Message

    @Msg(value = "Save and close", prefixed = false)
    fun guiEditorCloseLore(): Message

    @Msg(value = "<dark_aqua>Editing: <player>", prefixed = false)
    fun guiEditorTitle(player: String): Message

    @Msg(value = "You have unsaved changes!", prefixed = false)
    fun guiEditorUnsaved(): Message

    @Msg(value = "No changes to save", prefixed = false)
    fun guiEditorNothingToSave(): Message

    @Msg(value = "<yellow>No changes to save.", prefixed = false)
    fun guiEditorNoChangesChat(): Message

    @Msg(value = "<yellow>Inventory cleared. It is saved when you close the editor.", prefixed = false)
    fun guiEditorCleared(): Message

    @Msg(value = "<red>Shift-click to confirm clearing inventory.", prefixed = false)
    fun guiEditorClearConfirm(): Message

    @Msg(value = "<yellow>Unsaved Changes", prefixed = false)
    fun guiEditorUnsavedChanges(): Message

    @Msg(value = "Saved when you click Save or close", prefixed = false)
    fun guiEditorUnsavedChangesLore(): Message

    @Msg(value = "<green>No Changes", prefixed = false)
    fun guiEditorNoChanges(): Message

    @Msg(value = "All changes saved", prefixed = false)
    fun guiEditorNoChangesLore(): Message

    @Msg(value = "<player> carries this inventory:\nwhat you change reaches them on save.", prefixed = false)
    fun guiEditorInstructionsOnline(player: String): Message

    @Msg(value = "<dark_gray>View only", prefixed = false)
    fun guiEditorViewOnly(): Message

    @Msg(value = "<dark_gray>Helmet (View Only)", prefixed = false)
    fun guiEditorViewOnlyHelmet(): Message

    @Msg(value = "<dark_gray>Chestplate (View Only)", prefixed = false)
    fun guiEditorViewOnlyChestplate(): Message

    @Msg(value = "<dark_gray>Leggings (View Only)", prefixed = false)
    fun guiEditorViewOnlyLeggings(): Message

    @Msg(value = "<dark_gray>Boots (View Only)", prefixed = false)
    fun guiEditorViewOnlyBoots(): Message

    @Msg(value = "<dark_gray>Offhand (View Only)", prefixed = false)
    fun guiEditorViewOnlyOffhand(): Message

    @Msg(value = "Armor editing not supported", prefixed = false)
    fun guiEditorArmorNotEditable(): Message

    @Msg(value = "<green>Changes saved and applied to <player>.", prefixed = false)
    fun guiEditorSavedApplied(player: String): Message

    @Msg(value = "<green>Changes saved successfully!", prefixed = false)
    fun guiEditorSaved(): Message

    @Msg(value = "<red>Failed to save changes: <error>", prefixed = false)
    fun guiEditorSaveFailed(error: String): Message

    @Msg(value = "<red>Someone is already editing <player>'s inventory, or <player> is editing one.", prefixed = false)
    fun guiEditorBusy(player: String): Message

    @Msg(value = "<red>You carry this inventory: change it directly.", prefixed = false)
    fun guiEditorOwn(): Message

    @Msg(value = "<red><player>'s inventory cannot be changed right now. Try again in a moment.", prefixed = false)
    fun guiEditorNotNow(player: String): Message

    @Msg(value = "<red><player>'s inventory changed while you edited it. Nothing was saved, and your items are as before.", prefixed = false)
    fun guiEditorChanged(player: String): Message

    @Msg(value = "<yellow>Nothing was saved, and your items are as before.", prefixed = false)
    fun guiEditorReverted(): Message

    @Msg(value = "Click to view main inventory comparison", prefixed = false)
    fun guiCompareLoreClickToView(): Message

    @Msg(value = "Click to view armor comparison", key = "gui-compare-lore-click-to-view-2", prefixed = false)
    fun guiCompareLoreClickToView2(): Message

    @Msg(value = "Click to view ender chest comparison", key = "gui-compare-lore-click-to-view-3", prefixed = false)
    fun guiCompareLoreClickToView3(): Message

    @Msg(value = "<aqua>Gamemode: <gamemode>", prefixed = false)
    fun guiCompareGamemode(gamemode: String): Message

    @Msg(value = "Click to cycle game modes", prefixed = false)
    fun guiCompareGamemodeLore(): Message

    @Msg(value = "Group: <group>\nGamemode: <gamemode>", prefixed = false)
    fun guiCompareLoreGroupGamemode(group: String, gamemode: String): Message

    @Msg(value = "Other player has: <type>", prefixed = false)
    fun guiCompareLoreOtherPlayerHas(type: String): Message

    @Msg(value = "<gold>Stats Comparison", prefixed = false)
    fun guiCompareStatsComparison(): Message

    @Msg(value = "<dark_aqua>Compare: <player> vs <other>", prefixed = false)
    fun guiCompareTitle(player: String, other: String): Message

    @Msg(value = "Boots", prefixed = false)
    fun guiCompareSlotBoots(): Message

    @Msg(value = "Leggings", prefixed = false)
    fun guiCompareSlotLeggings(): Message

    @Msg(value = "Chestplate", prefixed = false)
    fun guiCompareSlotChestplate(): Message

    @Msg(value = "Helmet", prefixed = false)
    fun guiCompareSlotHelmet(): Message

    @Msg(value = "Offhand", prefixed = false)
    fun guiCompareSlotOffhand(): Message

    @Msg(value = "<gray>Main Inventory", prefixed = false)
    fun guiCompareViewMain(): Message

    @Msg(value = "<green>Main Inventory", prefixed = false)
    fun guiCompareViewMainActive(): Message

    @Msg(value = "<gray>Armor & Offhand", prefixed = false)
    fun guiCompareViewArmor(): Message

    @Msg(value = "<green>Armor & Offhand", prefixed = false)
    fun guiCompareViewArmorActive(): Message

    @Msg(value = "<gray>Ender Chest", prefixed = false)
    fun guiCompareViewEnder(): Message

    @Msg(value = "<green>Ender Chest", prefixed = false)
    fun guiCompareViewEnderActive(): Message

    @Msg(value = "Data loaded", prefixed = false)
    fun guiCompareDataLoaded(): Message

    @Msg(value = "No data found", prefixed = false)
    fun guiCompareNoData(): Message

    @Msg(value = "<red>Empty", prefixed = false)
    fun guiCompareEmpty(): Message

    @Msg(value = "<yellow>Other player has: <item>\nAmount: <amount>", prefixed = false)
    fun guiCompareOtherHas(item: String, amount: String): Message

    @Msg(value = "<dark_gray>Comparison", prefixed = false)
    fun guiCompareHeading(): Message

    @Msg(value = "<green>UNIQUE - Other player missing", prefixed = false)
    fun guiCompareUniqueMissing(): Message

    @Msg(value = "<aqua>MATCH - Identical", prefixed = false)
    fun guiCompareMatchIdentical(): Message

    @Msg(value = "<yellow>DIFFER - Amount: <difference>", prefixed = false)
    fun guiCompareDifferAmount(difference: String): Message

    @Msg(value = "<yellow>DIFFER - Different metadata", prefixed = false)
    fun guiCompareDifferMetadata(): Message

    @Msg(value = "<red>DIFFER - Other has: <item>", prefixed = false)
    fun guiCompareDifferType(item: String): Message

    @Msg(value = "<red>Empty <slot>", prefixed = false)
    fun guiCompareEmptySlotMissing(slot: String): Message

    @Msg(value = "<gray>Empty <slot>", prefixed = false)
    fun guiCompareEmptySlot(slot: String): Message

    @Msg(value = "<green>UNIQUE", prefixed = false)
    fun guiCompareUnique(): Message

    @Msg(value = "<aqua>MATCH", prefixed = false)
    fun guiCompareMatch(): Message

    @Msg(value = "<yellow>DIFFER", prefixed = false)
    fun guiCompareDiffer(): Message

    @Msg(value = "Health: <green><health></green><white> vs </white><red><other-health>\nFood: <green><food></green><white> vs </white><red><other-food>\nLevel: <green><level></green><white> vs </white><red><other-level>\nXP: <green><xp>%</green><white> vs </white><red><other-xp>%", prefixed = false)
    fun guiCompareStatsLore(health: String, otherHealth: String, food: String, otherFood: String, level: String, otherLevel: String, xp: String, otherXp: String): Message

    @Msg(value = "<aqua>Storage Statistics", prefixed = false)
    fun guiStatsStorageStatistics(): Message

    @Msg(value = "<aqua>Cache Performance", prefixed = false)
    fun guiStatsCachePerformance(): Message

    @Msg(value = "<aqua>Operation Metrics", prefixed = false)
    fun guiStatsOperationMetrics(): Message

    @Msg(value = "<aqua>Sync Status", prefixed = false)
    fun guiStatsSyncStatus(): Message

    @Msg(value = "<aqua>Uptime", prefixed = false)
    fun guiStatsUptime(): Message

    @Msg(value = "<aqua>Online Players", prefixed = false)
    fun guiStatsOnlinePlayers(): Message

    @Msg(value = "<yellow>Refresh", prefixed = false)
    fun guiStatsRefresh(): Message

    @Msg(value = "Click to refresh statistics", prefixed = false)
    fun guiStatsRefreshLore(): Message

    @Msg(value = "<yellow>View Audit Log", prefixed = false)
    fun guiStatsViewAuditLog(): Message

    @Msg(value = "Click to open audit log viewer", prefixed = false)
    fun guiStatsViewAuditLogLore(): Message

    @Msg(value = "<dark_aqua>Statistics Dashboard", prefixed = false)
    fun guiStatsTitle(): Message

    @Msg(value = "Unknown", prefixed = false)
    fun guiStatsUnknown(): Message

    @Msg(value = "<white>Backend: <backend>\n\nTotal Players: <players>\nTotal Entries: <entries>\nGroups: <groups>", prefixed = false)
    fun guiStatsStorageLore(backend: String, players: String, entries: String, groups: String): Message

    @Msg(value = "<white>Data Size", prefixed = false)
    fun guiStatsDataSize(): Message

    @Msg(value = "<size> MB", prefixed = false)
    fun guiStatsDataSizeMb(size: String): Message

    @Msg(value = "\n<dark_gray><bytes> bytes", prefixed = false)
    fun guiStatsDataSizeBytes(bytes: String): Message

    @Msg(value = "<white>Storage Health", prefixed = false)
    fun guiStatsStorageHealth(): Message

    @Msg(value = "<green>Healthy", prefixed = false)
    fun guiStatsHealthy(): Message

    @Msg(value = "<red>Unhealthy", prefixed = false)
    fun guiStatsUnhealthy(): Message

    @Msg(value = "<green>Status: Enabled\n\nSize: <size>/<max>\nDirty Entries: <dirty>", prefixed = false)
    fun guiStatsCacheEnabled(size: String, max: String, dirty: String): Message

    @Msg(value = "<red>Status: Disabled\n\nSize: <size>/<max>\nDirty Entries: <dirty>", prefixed = false)
    fun guiStatsCacheDisabled(size: String, max: String, dirty: String): Message

    @Msg(value = "<white>Cache Hit Rate", prefixed = false)
    fun guiStatsHitRate(): Message

    @Msg(value = "\nHits: <hits>\nMisses: <misses>", prefixed = false)
    fun guiStatsHitRateLore(hits: String, misses: String): Message

    @Msg(value = "<white>Cache Evictions", prefixed = false)
    fun guiStatsEvictions(): Message

    @Msg(value = "<yellow><count>\n\n<dark_gray>Write-behind delay: <delay>ms", prefixed = false)
    fun guiStatsEvictionsLore(count: String, delay: String): Message

    @Msg(value = "Saves/min: <saves>\nLoads/min: <loads>\n\n<dark_gray>Total Saves: <total-saves>\n<dark_gray>Total Loads: <total-loads>", prefixed = false)
    fun guiStatsOperationsLore(saves: String, loads: String, totalSaves: String, totalLoads: String): Message

    @Msg(value = "<white>Timing Statistics", prefixed = false)
    fun guiStatsTiming(): Message

    @Msg(value = "Avg Save: <time>ms", prefixed = false)
    fun guiStatsTimingSave(time: String): Message

    @Msg(value = "Avg Load: <load>ms\n\n<dark_gray>Min/Max Save: <min-save>/<max-save>ms\n<dark_gray>Min/Max Load: <min-load>/<max-load>ms", prefixed = false)
    fun guiStatsTimingLore(load: String, minSave: String, maxSave: String, minLoad: String, maxLoad: String): Message

    @Msg(value = "<white>Error Rate", prefixed = false)
    fun guiStatsErrorRate(): Message

    @Msg(value = "\n<dark_gray>Total Errors: <count>", prefixed = false)
    fun guiStatsErrorRateLore(count: String): Message

    @Msg(value = "<green>Status: Enabled\nServer ID: <server>", prefixed = false)
    fun guiStatsSyncEnabled(server: String): Message

    @Msg(value = "Status: Disabled", prefixed = false)
    fun guiStatsSyncDisabled(): Message

    @Msg(value = "<white><online> online\n<total> total with data", prefixed = false)
    fun guiStatsPlayersLore(online: String, total: String): Message

    @Msg(value = "<green>Create New Backup", prefixed = false)
    fun guiBackupsCreateNewBackup(): Message

    @Msg(value = "Click to create a backup now\n\nThis will save all player data\nto a compressed file.", prefixed = false)
    fun guiBackupsCreateNewBackupLore(): Message

    @Msg(value = "<aqua>Backup Statistics", prefixed = false)
    fun guiBackupsBackupStatistics(): Message

    @Msg(value = "<yellow>Old Backups", prefixed = false)
    fun guiBackupsCleanupOldBackups(): Message

    @Msg(value = "Only the newest <max> backups are kept:\nolder ones are deleted after\neach new backup.", prefixed = false)
    fun guiBackupsCleanupOldBackupsLore(max: String): Message

    @Msg(value = "<gray>No Backups Found", prefixed = false)
    fun guiBackupsNoBackupsFound(): Message

    @Msg(value = "Click 'Create New Backup' to get started", prefixed = false)
    fun guiBackupsNoBackupsFoundLore(): Message

    @Msg(value = "<gold>Restore Backup?", prefixed = false)
    fun guiBackupsRestoreBackup(): Message

    @Msg(value = "<red>Delete Backup?", prefixed = false)
    fun guiBackupsDeleteBackup(): Message

    @Msg(value = "<red>Delete", prefixed = false)
    fun guiBackupsDelete(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiBackupsPageOf(page: String, pages: String): Message

    @Msg(value = "<count> total backups", prefixed = false)
    fun guiBackupsPageOfLore(count: String): Message

    @Msg(value = "<yellow>Creating backup...", prefixed = false)
    fun guiBackupsCreating(): Message

    @Msg(value = "<red>Failed to create backup: <error>", prefixed = false)
    fun guiBackupsCreateFailed(error: String): Message

    @Msg(value = "<yellow>Restoring backup...", prefixed = false)
    fun guiBackupsRestoring(): Message

    @Msg(value = "<green>Backup restored successfully!", prefixed = false)
    fun guiBackupsRestored(): Message

    @Msg(value = "<red>Failed to restore backup: <error>", prefixed = false)
    fun guiBackupsRestoreFailed(error: String): Message

    @Msg(value = "<green>Backup deleted.", prefixed = false)
    fun guiBackupsDeleted(): Message

    @Msg(value = "<red>Failed to delete backup: <error>", prefixed = false)
    fun guiBackupsDeleteFailed(error: String): Message

    @Msg(value = "<dark_aqua>Backup Manager", prefixed = false)
    fun guiBackupsTitle(): Message

    @Msg(value = "Total Backups: <count>\nTotal Size: <size>\n\n<green>Auto-backup: Enabled", prefixed = false)
    fun guiBackupsStatisticsAuto(count: String, size: String): Message

    @Msg(value = "Total Backups: <count>\nTotal Size: <size>\n\nAuto-backup: Disabled", prefixed = false)
    fun guiBackupsStatisticsManual(count: String, size: String): Message

    @Msg(value = "Date: <date>\nSize: <size>\nPlayers: <players>\nCompressed: <compressed>\n\n<green>Left-click: Restore\n<red>Right-click: Delete", prefixed = false)
    fun guiBackupsEntryLore(date: String, size: String, players: String, compressed: String): Message

    @Msg(value = "Date: <date>\nSize: <size>\nCompressed: <compressed>\n\n<green>Left-click: Restore\n<red>Right-click: Delete", prefixed = false)
    fun guiBackupsEntryLoreNoCount(date: String, size: String, compressed: String): Message

    @Msg(value = "<white>Backup: <backup>\nDate: <date>\n\n<red>WARNING: This will overwrite\n<red>current player data!", prefixed = false)
    fun guiBackupsRestoreLore(backup: String, date: String): Message

    @Msg(value = "<white>Backup: <backup>\nDate: <date>\n\n<red>This action cannot be undone!", prefixed = false)
    fun guiBackupsDeleteConfirmLore(backup: String, date: String): Message

    @Msg(value = "<green>Backup created: <yellow><backup>", prefixed = false)
    fun guiBackupsCreated(backup: String): Message

    @Msg(value = "<red>Group Not Found", prefixed = false)
    fun guiConditionsGroupNotFound(): Message

    @Msg(value = "The group '<group>' does not exist", prefixed = false)
    fun guiConditionsGroupNotFoundLore(group: String): Message

    @Msg(value = "<gold>Permission Condition", prefixed = false)
    fun guiConditionsPermissionCondition(): Message

    @Msg(value = "\nLeft-click: Set permission\nRight-click: Remove permission", prefixed = false)
    fun guiConditionsLoreLeftClickSet(): Message

    @Msg(value = "<aqua>Permission Info", prefixed = false)
    fun guiConditionsPermissionInfo(): Message

    @Msg(value = "Permission conditions check if a player\nhas a specific permission node.\n\nExample: ashlar.inventories.group.vip", prefixed = false)
    fun guiConditionsPermissionInfoLore(): Message

    @Msg(value = "<yellow>Schedule Conditions", prefixed = false)
    fun guiConditionsScheduleConditions(): Message

    @Msg(value = "Time ranges when this group is active\n", prefixed = false)
    fun guiConditionsScheduleConditionsLore(): Message

    @Msg(value = "\nLeft-click: Add schedule\nRight-click: Clear all schedules", prefixed = false)
    fun guiConditionsLoreLeftClickAdd(): Message

    @Msg(value = "<aqua>Schedule Info", prefixed = false)
    fun guiConditionsScheduleInfo(): Message

    @Msg(value = "Schedule conditions limit when the\ngroup is active to specific time ranges.\n\nFormat: yyyy-MM-dd'T'HH:mm:ss\nExample: 2026-01-01T00:00:00", prefixed = false)
    fun guiConditionsScheduleInfoLore(): Message

    @Msg(value = "<light_purple>Cron Condition", prefixed = false)
    fun guiConditionsCronCondition(): Message

    @Msg(value = "\nLeft-click: Set cron expression\nRight-click: Remove cron", key = "gui-conditions-lore-left-click-set-2", prefixed = false)
    fun guiConditionsLoreLeftClickSet2(): Message

    @Msg(value = "<aqua>Cron Info", prefixed = false)
    fun guiConditionsCronInfo(): Message

    @Msg(value = "Cron expressions define recurring\ntime-based conditions.\n\nFormat: minute hour day month weekday\nExample: 0 18-22 * * FRI,SAT\n(Fridays and Saturdays 6-10 PM)", prefixed = false)
    fun guiConditionsCronInfoLore(): Message

    @Msg(value = "<green>Placeholder Conditions", prefixed = false)
    fun guiConditionsPlaceholderConditions(): Message

    @Msg(value = "PlaceholderAPI-based conditions\n", prefixed = false)
    fun guiConditionsPlaceholderConditionsLore(): Message

    @Msg(value = "\nLeft-click: Add placeholder condition\nRight-click: Clear all placeholders", key = "gui-conditions-lore-left-click-add-2", prefixed = false)
    fun guiConditionsLoreLeftClickAdd2(): Message

    @Msg(value = "<aqua>Placeholder Info", prefixed = false)
    fun guiConditionsPlaceholderInfo(): Message

    @Msg(value = "Placeholder conditions evaluate\nPlaceholderAPI placeholders.\n\nFormat: %placeholder% operator value\nExample: %player_level% >= 50\n\nOperators: =, !=, >, <, >=, <=, contains", prefixed = false)
    fun guiConditionsPlaceholderInfoLore(): Message

    @Msg(value = "<dark_aqua>Test Conditions", prefixed = false)
    fun guiConditionsTestConditions(): Message

    @Msg(value = "Click to test conditions against\nyourself or another player", prefixed = false)
    fun guiConditionsTestConditionsLore(): Message

    @Msg(value = "<red>Back", prefixed = false)
    fun guiConditionsBack(): Message

    @Msg(value = "Return to group list\n", prefixed = false)
    fun guiConditionsBackLore(): Message

    @Msg(value = "<red>Cancel", prefixed = false)
    fun guiConditionsCancel(): Message

    @Msg(value = "Discard all changes", prefixed = false)
    fun guiConditionsCancelLore(): Message

    @Msg(value = "\nClick to toggle", prefixed = false)
    fun guiConditionsLoreClickToToggle(): Message

    @Msg(value = "Operator: <operator>\nValue: <value>\n\nClick to remove", prefixed = false)
    fun guiConditionsLoreOperatorValueClick(operator: String, value: String): Message

    @Msg(value = "<gray>Empty Slot", prefixed = false)
    fun guiConditionsEmptySlot(): Message

    @Msg(value = "Permission, such as ashlar.inventories.group.vip", prefixed = false)
    fun guiConditionsEnterPermission(): Message

    @Msg(value = "<green>Permission set: <permission>", prefixed = false)
    fun guiConditionsPermissionSet(permission: String): Message

    @Msg(value = "Start, as YYYY-MM-DD HH:mm", prefixed = false)
    fun guiConditionsEnterStart(): Message

    @Msg(value = "End, as YYYY-MM-DD HH:mm", prefixed = false)
    fun guiConditionsEnterEnd(): Message

    @Msg(value = "<green>Schedule added!", prefixed = false)
    fun guiConditionsScheduleAdded(): Message

    @Msg(value = "<red>Invalid date format. Use yyyy-MM-dd'T'HH:mm:ss", prefixed = false)
    fun guiConditionsInvalidDate(): Message

    @Msg(value = "Cron expression: minute hour day month weekday", prefixed = false)
    fun guiConditionsEnterCron(): Message

    @Msg(value = "<gray>Example: 0 18-22 * * FRI,SAT", prefixed = false)
    fun guiConditionsCronExample(): Message

    @Msg(value = "<green>Cron expression set: <cron>", prefixed = false)
    fun guiConditionsCronSet(cron: String): Message

    @Msg(value = "Placeholder, such as %player_level%", prefixed = false)
    fun guiConditionsEnterPlaceholder(): Message

    @Msg(value = "Operator", prefixed = false)
    fun guiConditionsEnterOperator(): Message

    @Msg(value = "Value to compare with", prefixed = false)
    fun guiConditionsEnterValue(): Message

    @Msg(value = "<green>Placeholder condition added: <condition>", prefixed = false)
    fun guiConditionsPlaceholderAdded(condition: String): Message

    @Msg(value = "<yellow>No conditions defined for this group.", prefixed = false)
    fun guiConditionsTestNone(): Message

    @Msg(value = "<yellow>Warning: You have unsaved changes to conditions!", prefixed = false)
    fun guiConditionsUnsavedClose(): Message

    @Msg(value = "<dark_aqua>Conditions: <group>", prefixed = false)
    fun guiConditionsTitle(group: String): Message

    @Msg(value = "Current: <value>", prefixed = false)
    fun guiConditionsCurrent(value: String): Message

    @Msg(value = "Not set", prefixed = false)
    fun guiConditionsNotSet(): Message

    @Msg(value = "No schedules defined", prefixed = false)
    fun guiConditionsNoSchedules(): Message

    @Msg(value = "- <start> to <end>", prefixed = false)
    fun guiConditionsScheduleEntry(start: String, end: String): Message

    @Msg(value = "... and <count> more", prefixed = false)
    fun guiConditionsMore(count: String): Message

    @Msg(value = "No placeholders defined", prefixed = false)
    fun guiConditionsNoPlaceholders(): Message

    @Msg(value = "- <condition>", prefixed = false)
    fun guiConditionsPlaceholderEntry(condition: String): Message

    @Msg(value = "Warning: Unsaved changes!", prefixed = false)
    fun guiConditionsUnsavedWarning(): Message

    @Msg(value = "", prefixed = false)
    fun guiConditionsNoUnsaved(): Message

    @Msg(value = "<yellow>Changes discarded.", prefixed = false)
    fun guiConditionsDiscarded(): Message

    @Msg(value = "<green>Save Changes", prefixed = false)
    fun guiConditionsSave(): Message

    @Msg(value = "Click to save conditions", prefixed = false)
    fun guiConditionsSaveLore(): Message

    @Msg(value = "<gray>No Changes", prefixed = false)
    fun guiConditionsNoChanges(): Message

    @Msg(value = "Make changes to enable saving", prefixed = false)
    fun guiConditionsNoChangesLore(): Message

    @Msg(value = "<green>Conditions saved!", prefixed = false)
    fun guiConditionsSaved(): Message

    @Msg(value = "<red>Mode: Require ALL", prefixed = false)
    fun guiConditionsModeAll(): Message

    @Msg(value = "ALL conditions must be met (AND logic)", prefixed = false)
    fun guiConditionsModeAllLore(): Message

    @Msg(value = "<green>Mode: Require ANY", prefixed = false)
    fun guiConditionsModeAny(): Message

    @Msg(value = "ANY condition can be met (OR logic)", prefixed = false)
    fun guiConditionsModeAnyLore(): Message

    @Msg(value = "<gold>=== Condition Test Results ===\n<gray>Target: <player>\n<gray>Group: <group>\n<green>Result: MATCH", prefixed = false)
    fun guiConditionsTestMatch(player: String, group: String): Message

    @Msg(value = "<gold>=== Condition Test Results ===\n<gray>Target: <player>\n<gray>Group: <group>\n<red>Result: NO MATCH", prefixed = false)
    fun guiConditionsTestNoMatch(player: String, group: String): Message

    @Msg(value = "<green>Matched: <conditions>", prefixed = false)
    fun guiConditionsTestMatched(conditions: String): Message

    @Msg(value = "<red>Failed: <conditions>", prefixed = false)
    fun guiConditionsTestFailed(conditions: String): Message

    @Msg(value = "<gray>Mode: ALL required", prefixed = false)
    fun guiConditionsTestModeAll(): Message

    @Msg(value = "<gray>Mode: ANY sufficient", prefixed = false)
    fun guiConditionsTestModeAny(): Message

    @Msg(value = "<aqua>Import Sources", prefixed = false)
    fun guiImportDetectingImportSources(): Message

    @Msg(value = "Installed plugins Ashlar Inventories\ncan import from", prefixed = false)
    fun guiImportDetectingImportSourcesLore(): Message

    @Msg(value = "<red>No Sources Found", prefixed = false)
    fun guiImportNoSourcesFound(): Message

    @Msg(value = "No compatible inventory plugins detected.\n\nSupported plugins:\n- PerWorldInventory (PWI)\n- Multiverse-Inventories (MVI)\n- MyWorlds\n- HuskSync\n- MySQLPlayerDataBridge", prefixed = false)
    fun guiImportNoSourcesFoundLore(): Message

    @Msg(value = "<green><count> Source(s) Found", key = "gui-import-source-s-found", prefixed = false)
    fun guiImportSourceSFound(count: String): Message

    @Msg(value = "Click 'Next' to select a source", key = "gui-import-source-s-found-lore", prefixed = false)
    fun guiImportSourceSFoundLore(): Message

    @Msg(value = "<aqua>Select Import Source", prefixed = false)
    fun guiImportSelectImportSource(): Message

    @Msg(value = "Choose which plugin to import from", prefixed = false)
    fun guiImportSelectImportSourceLore(): Message

    @Msg(value = "<aqua>Import Preview", prefixed = false)
    fun guiImportImportPreview(): Message

    @Msg(value = "<yellow>Players", prefixed = false)
    fun guiImportPlayers(): Message

    @Msg(value = "<yellow>Groups", prefixed = false)
    fun guiImportGroups(): Message

    @Msg(value = "<yellow>Estimated Size", prefixed = false)
    fun guiImportEstimatedSize(): Message

    @Msg(value = "<yellow>Warnings", prefixed = false)
    fun guiImportWarnings(): Message

    @Msg(value = "<aqua>Configure Group Mapping", prefixed = false)
    fun guiImportConfigureGroupMapping(): Message

    @Msg(value = "Map source groups to target groups", prefixed = false)
    fun guiImportConfigureGroupMappingLore(): Message

    @Msg(value = "Click to change target group", prefixed = false)
    fun guiImportLoreClickToChange(): Message

    @Msg(value = "\nClick to toggle", prefixed = false)
    fun guiImportLoreClickToToggle(): Message

    @Msg(value = "\nClick to toggle", key = "gui-import-lore-click-to-toggle-2", prefixed = false)
    fun guiImportLoreClickToToggle2(): Message

    @Msg(value = "\nClick to toggle", key = "gui-import-lore-click-to-toggle-3", prefixed = false)
    fun guiImportLoreClickToToggle3(): Message

    @Msg(value = "<yellow>Import in Progress", prefixed = false)
    fun guiImportImportInProgress(): Message

    @Msg(value = "Please wait...\n\nDo not close this menu", prefixed = false)
    fun guiImportImportInProgressLore(): Message

    @Msg(value = "<green>Imported", prefixed = false)
    fun guiImportImported(): Message

    @Msg(value = "<yellow>Skipped", prefixed = false)
    fun guiImportSkipped(): Message

    @Msg(value = "<red>Failed", prefixed = false)
    fun guiImportFailed(): Message

    @Msg(value = "<red>Errors", prefixed = false)
    fun guiImportErrors(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiImportClose(): Message

    @Msg(value = "Click to close the wizard", prefixed = false)
    fun guiImportCloseLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiImportBack(): Message

    @Msg(value = "<red>Failed to generate preview.", prefixed = false)
    fun guiImportPreviewFailed(): Message

    @Msg(value = "Target group for '<group>'", prefixed = false)
    fun guiImportEnterTarget(group: String): Message

    @Msg(value = "<dark_aqua>Import <step>/<steps>: <title>", prefixed = false)
    fun guiImportTitle(step: String, steps: String, title: String): Message

    @Msg(value = "Detect Sources", prefixed = false)
    fun guiImportStepDetect(): Message

    @Msg(value = "Select Source", prefixed = false)
    fun guiImportStepSelect(): Message

    @Msg(value = "Preview", prefixed = false)
    fun guiImportStepPreview(): Message

    @Msg(value = "Group Mapping", prefixed = false)
    fun guiImportStepMapping(): Message

    @Msg(value = "Importing...", prefixed = false)
    fun guiImportStepImporting(): Message

    @Msg(value = "Results", prefixed = false)
    fun guiImportStepResults(): Message

    @Msg(value = "API Available", prefixed = false)
    fun guiImportApiAvailable(): Message

    @Msg(value = "File-based", prefixed = false)
    fun guiImportFileBased(): Message

    @Msg(value = "Players: <players>\nGroups: <groups>", prefixed = false)
    fun guiImportSourceCounts(players: String, groups: String): Message

    @Msg(value = "<dark_gray>Using API\n", prefixed = false)
    fun guiImportUsingApi(): Message

    @Msg(value = "<dark_gray>Using Files\n", prefixed = false)
    fun guiImportUsingFiles(): Message

    @Msg(value = "<green>SELECTED", prefixed = false)
    fun guiImportSelected(): Message

    @Msg(value = "<yellow>Click to select", prefixed = false)
    fun guiImportClickToSelect(): Message

    @Msg(value = "<white>Source: <source>", prefixed = false)
    fun guiImportPreviewSource(source: String): Message

    @Msg(value = "<green>Total: <total>\nTo Skip: <skip>\n<white>To Import: <import>", prefixed = false)
    fun guiImportPreviewPlayers(total: String, skip: String, import: String): Message

    @Msg(value = "<white><count> group(s)", prefixed = false)
    fun guiImportPreviewGroups(count: String): Message

    @Msg(value = "  - <group>", prefixed = false)
    fun guiImportPreviewGroup(group: String): Message

    @Msg(value = "<white>~<size>", prefixed = false)
    fun guiImportPreviewSize(size: String): Message

    @Msg(value = "<yellow>- <warning>", prefixed = false)
    fun guiImportWarningEntry(warning: String): Message

    @Msg(value = "<yellow><source> -> <target>", prefixed = false)
    fun guiImportMappingEntry(source: String, target: String): Message

    @Msg(value = "<green>Overwrite Existing", prefixed = false)
    fun guiImportOverwriteOn(): Message

    @Msg(value = "<gray>Overwrite Existing", prefixed = false)
    fun guiImportOverwriteOff(): Message

    @Msg(value = "Will overwrite existing data", prefixed = false)
    fun guiImportOverwriteOnLore(): Message

    @Msg(value = "Will skip existing data", prefixed = false)
    fun guiImportOverwriteOffLore(): Message

    @Msg(value = "<green>Create Missing Groups", prefixed = false)
    fun guiImportCreateGroupsOn(): Message

    @Msg(value = "<gray>Create Missing Groups", prefixed = false)
    fun guiImportCreateGroupsOff(): Message

    @Msg(value = "Will create groups if needed", prefixed = false)
    fun guiImportCreateGroupsOnLore(): Message

    @Msg(value = "Will fail if groups missing", prefixed = false)
    fun guiImportCreateGroupsOffLore(): Message

    @Msg(value = "<green>Import Balances", prefixed = false)
    fun guiImportBalancesOn(): Message

    @Msg(value = "<gray>Import Balances", prefixed = false)
    fun guiImportBalancesOff(): Message

    @Msg(value = "Will import economy balances", prefixed = false)
    fun guiImportBalancesOnLore(): Message

    @Msg(value = "Will skip economy balances", prefixed = false)
    fun guiImportBalancesOffLore(): Message

    @Msg(value = "<green>Start Import", prefixed = false)
    fun guiImportStart(): Message

    @Msg(value = "<green>Next", prefixed = false)
    fun guiImportNext(): Message

    @Msg(value = "<green>Import Complete!", prefixed = false)
    fun guiImportComplete(): Message

    @Msg(value = "<red>Import Failed", prefixed = false)
    fun guiImportFailedHeader(): Message

    @Msg(value = "Duration: <duration>ms", prefixed = false)
    fun guiImportDuration(duration: String): Message

    @Msg(value = "<white><count> players", prefixed = false)
    fun guiImportResultPlayers(count: String): Message

    @Msg(value = "<red>- <error>", prefixed = false)
    fun guiImportErrorEntry(error: String): Message

    @Msg(value = "<dark_red>... and <count> more", prefixed = false)
    fun guiImportErrorsMore(count: String): Message

    @Msg(value = "<yellow>Filter by Action", prefixed = false)
    fun guiAuditFilterByAction(): Message

    @Msg(value = "Current: <filter>\n\nClick to cycle through actions", prefixed = false)
    fun guiAuditFilterByActionLore(filter: String): Message

    @Msg(value = "<aqua>Filter by Player", prefixed = false)
    fun guiAuditFilterByPlayer(): Message

    @Msg(value = "Current: <filter>\n\nClick to enter player name\nShift+Click to clear", prefixed = false)
    fun guiAuditFilterByPlayerLore(filter: String): Message

    @Msg(value = "<gold>Filter by Date", prefixed = false)
    fun guiAuditFilterByDate(): Message

    @Msg(value = "\nLeft-click: Last 24 hours\nRight-click: Last 7 days\nShift-click: All time", prefixed = false)
    fun guiAuditFilterByDateLore(): Message

    @Msg(value = "<green>Export to File", prefixed = false)
    fun guiAuditExportToFile(): Message

    @Msg(value = "Export <count> entries to CSV\n\nClick to export", prefixed = false)
    fun guiAuditExportToFileLore(count: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiAuditPageOf(page: String, pages: String): Message

    @Msg(value = "<count> total entries", prefixed = false)
    fun guiAuditPageOfLore(count: String): Message

    @Msg(value = "Player name", prefixed = false)
    fun guiAuditEnterPlayer(): Message

    @Msg(value = "<red>Player not found: <player>", prefixed = false)
    fun guiAuditPlayerNotFound(player: String): Message

    @Msg(value = "<red>Audit service not available.", prefixed = false)
    fun guiAuditUnavailable(): Message

    @Msg(value = "<red>Failed to export audit log.", prefixed = false)
    fun guiAuditExportFailed(): Message

    @Msg(value = "All", prefixed = false)
    fun guiAuditAll(): Message

    @Msg(value = "<dark_aqua>Audit Log", prefixed = false)
    fun guiAuditTitle(): Message

    @Msg(value = "Current: All time", prefixed = false)
    fun guiAuditDateAll(): Message

    @Msg(value = "Current: <from> to <to>", prefixed = false)
    fun guiAuditDateRange(from: String, to: String): Message

    @Msg(value = "Current: Custom", prefixed = false)
    fun guiAuditDateCustom(): Message

    @Msg(value = "<white>Actor: <actor>\n<white>Target: <target>\n\n<yellow>Click for details", prefixed = false)
    fun guiAuditEntryLore(actor: String, target: String): Message

    @Msg(value = "<yellow>No entries", prefixed = false)
    fun guiAuditEmpty(): Message

    @Msg(value = "Nothing was logged for these filters.\nThe list starts with the last 7 days;\nchange the date filter to see more.", prefixed = false)
    fun guiAuditEmptyLore(): Message

    @Msg(value = "<red>Audit log is off", prefixed = false)
    fun guiAuditOff(): Message

    @Msg(value = "Nothing is being logged.\nTurn it on with audit.enabled\nin config.yml.", prefixed = false)
    fun guiAuditOffLore(): Message

    @Msg(value = "<light_purple>Audit Entry #<id>", prefixed = false)
    fun guiAuditDetailsHeader(id: String): Message

    @Msg(value = "<gray>Timestamp: <white><time>", prefixed = false)
    fun guiAuditDetailsTimestamp(time: String): Message

    @Msg(value = "<gray>Action: ", prefixed = false)
    fun guiAuditDetailsAction(): Message

    @Msg(value = "<gray>Actor: <white><actor>", prefixed = false)
    fun guiAuditDetailsActor(actor: String): Message

    @Msg(value = "<gray>Actor UUID: <dark_gray><uuid>", prefixed = false)
    fun guiAuditDetailsActorUuid(uuid: String): Message

    @Msg(value = "<gray>Target: <white><target>\n<gray>Target UUID: <dark_gray><uuid>", prefixed = false)
    fun guiAuditDetailsTarget(target: String, uuid: String): Message

    @Msg(value = "<gray>Group: <aqua><group>", prefixed = false)
    fun guiAuditDetailsGroup(group: String): Message

    @Msg(value = "<gray>Details: <white><details>", prefixed = false)
    fun guiAuditDetailsDetails(details: String): Message

    @Msg(value = "<gray>Server: <dark_gray><server>", prefixed = false)
    fun guiAuditDetailsServer(server: String): Message

    @Msg(value = "<green>Exported <count> entries to: <yellow><file>", prefixed = false)
    fun guiAuditExported(count: String, file: String): Message

    @Msg(value = "<aqua>Search by Material", prefixed = false)
    fun guiSearchSearchByMaterial(): Message

    @Msg(value = "Find items of a specific type\nacross player inventories\n\nClick to select material", prefixed = false)
    fun guiSearchSearchByMaterialLore(): Message

    @Msg(value = "<light_purple>Search by Enchantment", prefixed = false)
    fun guiSearchSearchByEnchantment(): Message

    @Msg(value = "Find items with a specific\nenchantment\n\nClick to select enchantment", prefixed = false)
    fun guiSearchSearchByEnchantmentLore(): Message

    @Msg(value = "<yellow>Search by Name", prefixed = false)
    fun guiSearchSearchByName(): Message

    @Msg(value = "Find items containing a\nspecific text in their name\n\nClick to enter the text", prefixed = false)
    fun guiSearchSearchByNameLore(): Message

    @Msg(value = "Text in the item's name", prefixed = false)
    fun guiSearchEnterName(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiSearchBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiSearchBackLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiSearchClose(): Message

    @Msg(value = "Return to search menu", prefixed = false)
    fun guiSearchBackToSearchLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiSearchPreviousPage(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiSearchPage(page: String, pages: String): Message

    @Msg(value = "Category: <category>\n<count> materials", prefixed = false)
    fun guiSearchMaterialsPageLore(category: String, count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiSearchNextPage(): Message

    @Msg(value = "Click to search for this item", prefixed = false)
    fun guiSearchMaterialClick(): Message

    @Msg(value = "<count> enchantments", prefixed = false)
    fun guiSearchEnchantmentsPageLore(count: String): Message

    @Msg(value = "Max Level: <level>\n\nClick to search", prefixed = false)
    fun guiSearchEnchantmentLore(level: String): Message

    @Msg(value = "<gold>Search", prefixed = false)
    fun guiSearchSearch(): Message

    @Msg(value = "<aqua>All Players", prefixed = false)
    fun guiSearchAllPlayers(): Message

    @Msg(value = "Search across all players\nwith stored inventory data", prefixed = false)
    fun guiSearchAllPlayersLore(): Message

    @Msg(value = "<green>Online Players Only", prefixed = false)
    fun guiSearchOnlinePlayersOnly(): Message

    @Msg(value = "Search only online players", prefixed = false)
    fun guiSearchOnlinePlayersOnlyLore(): Message

    @Msg(value = "<yellow>Specific Group", prefixed = false)
    fun guiSearchSpecificGroup(): Message

    @Msg(value = "Search players in a\nspecific group", prefixed = false)
    fun guiSearchSpecificGroupLore(): Message

    @Msg(value = "<count> groups", prefixed = false)
    fun guiSearchGroupsPageLore(count: String): Message

    @Msg(value = "Click to search in this group", prefixed = false)
    fun guiSearchGroupClick(): Message

    @Msg(value = "Return to search", prefixed = false)
    fun guiSearchBackToResultsLore(): Message

    @Msg(value = "<aqua>Export Results", prefixed = false)
    fun guiSearchExportResults(): Message

    @Msg(value = "Export search results to file", prefixed = false)
    fun guiSearchExportResultsLore(): Message

    @Msg(value = "<gold>Statistics", prefixed = false)
    fun guiSearchStatistics(): Message

    @Msg(value = "Results: <count>\nTotal items: <items>\nUnique players: <players>", prefixed = false)
    fun guiSearchStatisticsLore(count: String, items: String, players: String): Message

    @Msg(value = "<count> total results", prefixed = false)
    fun guiSearchResultsPageLore(count: String): Message

    @Msg(value = "<yellow>Searching inventories...", prefixed = false)
    fun guiSearchSearching(): Message

    @Msg(value = "<red>No results found.", prefixed = false)
    fun guiSearchNoResults(): Message

    @Msg(value = "<yellow>Searching inventories in '<group>'...", prefixed = false)
    fun guiSearchSearchingGroup(group: String): Message

    @Msg(value = "<green>Results exported to <file>", prefixed = false)
    fun guiSearchExported(file: String): Message

    @Msg(value = "<dark_aqua>Inventory Search", prefixed = false)
    fun guiSearchTitle(): Message

    @Msg(value = "<dark_aqua>Select Material", prefixed = false)
    fun guiSearchSelectMaterialTitle(): Message

    @Msg(value = "<dark_aqua>Select Enchantment", prefixed = false)
    fun guiSearchSelectEnchantmentTitle(): Message

    @Msg(value = "<dark_aqua>Select Search Scope", prefixed = false)
    fun guiSearchSelectScopeTitle(): Message

    @Msg(value = "<dark_aqua>Select Group", prefixed = false)
    fun guiSearchSelectGroupTitle(): Message

    @Msg(value = "<dark_aqua>Search Results (<count>)", prefixed = false)
    fun guiSearchResultsTitle(count: String): Message

    @Msg(value = "Valuable", prefixed = false)
    fun guiSearchCategoryValuable(): Message

    @Msg(value = "Weapons", prefixed = false)
    fun guiSearchCategoryWeapons(): Message

    @Msg(value = "Armor", prefixed = false)
    fun guiSearchCategoryArmor(): Message

    @Msg(value = "Tools", prefixed = false)
    fun guiSearchCategoryTools(): Message

    @Msg(value = "Selected", prefixed = false)
    fun guiSearchCategorySelected(): Message

    @Msg(value = "Click to filter", prefixed = false)
    fun guiSearchCategoryClick(): Message

    @Msg(value = "Material: <material>", prefixed = false)
    fun guiSearchDescribeMaterial(material: String): Message

    @Msg(value = "Enchantment: <enchantment>", prefixed = false)
    fun guiSearchDescribeEnchantment(enchantment: String): Message

    @Msg(value = "Name contains: <text>", prefixed = false)
    fun guiSearchDescribeName(text: String): Message

    @Msg(value = "Inventory slot <slot>", prefixed = false)
    fun guiSearchLocationInventory(slot: String): Message

    @Msg(value = "Ender chest slot <slot>", prefixed = false)
    fun guiSearchLocationEnderChest(slot: String): Message

    @Msg(value = "Offhand", prefixed = false)
    fun guiSearchLocationOffhand(): Message

    @Msg(value = "Boots", prefixed = false)
    fun guiSearchLocationBoots(): Message

    @Msg(value = "Leggings", prefixed = false)
    fun guiSearchLocationLeggings(): Message

    @Msg(value = "Chestplate", prefixed = false)
    fun guiSearchLocationChestplate(): Message

    @Msg(value = "Helmet", prefixed = false)
    fun guiSearchLocationHelmet(): Message

    @Msg(value = "Armor", prefixed = false)
    fun guiSearchLocationArmor(): Message

    @Msg(value = "<dark_gray>Search Result\n<yellow>Player: <player>\n<aqua>Group: <group>\nLocation: <location>\n<white>Quantity: <quantity>\n\n<green>Click to view player inventory", prefixed = false)
    fun guiSearchResultLore(player: String, group: String, location: String, quantity: String): Message

    @Msg(value = "<green>Claim All Items", prefixed = false)
    fun guiVaultClaimAllItems(): Message

    @Msg(value = "Retrieve all <count> items\nto your inventory\n\nWhat does not fit\nstays here", prefixed = false)
    fun guiVaultClaimAllItemsLore(count: String): Message

    @Msg(value = "<gold>Confiscated Items", prefixed = false)
    fun guiVaultConfiscatedItems(): Message

    @Msg(value = "These items were removed because\nthey violated item restrictions.\n\nClick an item to claim it back.\nLeft-click: Claim item", prefixed = false)
    fun guiVaultConfiscatedItemsLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiVaultPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiVaultPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiVaultPage(page: String, pages: String): Message

    @Msg(value = "<count> total items", prefixed = false)
    fun guiVaultPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiVaultNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiVaultNextPageLore(page: String): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiVaultClose(): Message

    @Msg(value = "<green>Nothing confiscated", prefixed = false)
    fun guiVaultEmpty(): Message

    @Msg(value = "Items a group does not allow\nare kept here when you enter it.", prefixed = false)
    fun guiVaultEmptyLore(): Message

    @Msg(value = "This player has no confiscated items.", prefixed = false)
    fun guiVaultEmptyAdminLore(): Message

    @Msg(value = "<red>You can only claim your own items!", prefixed = false)
    fun guiVaultOwnOnly(): Message

    @Msg(value = "<red>Target player is not online!", prefixed = false)
    fun guiVaultTargetOffline(): Message

    @Msg(value = "<yellow>Deleted confiscated item", prefixed = false)
    fun guiVaultDeleted(): Message

    @Msg(value = "<dark_aqua>Your Confiscated Items", prefixed = false)
    fun guiVaultTitle(): Message

    @Msg(value = "<dark_aqua>Vault: <player>", prefixed = false)
    fun guiVaultTitleAdmin(player: String): Message

    @Msg(value = "Right-click: Delete item", prefixed = false)
    fun guiVaultRightClickDelete(): Message

    @Msg(value = "<dark_gray>Confiscation Info\n<red>Reason: <reason>\nGroup: <group>", prefixed = false)
    fun guiVaultItemInfo(reason: String, group: String): Message

    @Msg(value = "World: <world>", prefixed = false)
    fun guiVaultItemWorld(world: String): Message

    @Msg(value = "Date: <date>\n\n<green>Left-click to claim", prefixed = false)
    fun guiVaultItemDate(date: String): Message

    @Msg(value = "<red>Right-click to delete", prefixed = false)
    fun guiVaultItemDelete(): Message

    @Msg(value = "<dark_aqua>My Inventories", prefixed = false)
    fun guiMineTitle(): Message

    @Msg(value = "You carry the inventory of <group>", prefixed = false)
    fun guiMineCurrent(group: String): Message

    @Msg(value = "Click to see what you\nhave stored in this group", prefixed = false)
    fun guiMineViewLore(): Message

    @Msg(value = "<red>Restore Last Death", prefixed = false)
    fun guiMineDeath(): Message

    @Msg(value = "Get back what you lost\nat your last death", prefixed = false)
    fun guiMineDeathLore(): Message

    @Msg(value = "Get back what you lost at your last death and nobody picked up? This works once for each death.", prefixed = false)
    fun guiMineDeathConfirm(): Message

    @Msg(value = "<light_purple>Go Back", prefixed = false)
    fun guiMineReturn(): Message

    @Msg(value = "Return to where you were\nin your previous group", prefixed = false)
    fun guiMineReturnLore(): Message

    @Msg(value = "<yellow>Reset Inventory", prefixed = false)
    fun guiMineReset(): Message

    @Msg(value = "Start again with this\ngroup's template", prefixed = false)
    fun guiMineResetLore(): Message

    @Msg(value = "The group's template replaces what you carry. This cannot be undone!", prefixed = false)
    fun guiMineResetConfirm(): Message

    @Msg(value = "<gold>Balances", prefixed = false)
    fun guiMineBalance(): Message

    @Msg(value = "Show your money\nin each group", prefixed = false)
    fun guiMineBalanceLore(): Message

    @Msg(value = "<aqua>Confiscated Items", prefixed = false)
    fun guiMineVault(): Message

    @Msg(value = "Claim items that a group\ndid not allow", prefixed = false)
    fun guiMineVaultLore(): Message

    @Msg(value = "<gold>Create New Lock", prefixed = false)
    fun guiLocksCreateNewLock(): Message

    @Msg(value = "Click to lock a player's inventory", prefixed = false)
    fun guiLocksCreateNewLockLore(): Message

    @Msg(value = "<red>Bulk Unlock", prefixed = false)
    fun guiLocksBulkUnlock(): Message

    @Msg(value = "Shift+Click to unlock ALL players\n\nThis action cannot be undone!", prefixed = false)
    fun guiLocksBulkUnlockLore(): Message

    @Msg(value = "<yellow>Refresh", prefixed = false)
    fun guiLocksRefresh(): Message

    @Msg(value = "Click to refresh the lock list", prefixed = false)
    fun guiLocksRefreshLore(): Message

    @Msg(value = "<aqua>Lock Statistics", prefixed = false)
    fun guiLocksLockStatistics(): Message

    @Msg(value = "Total Locks: <total>\nShowing: <count> (<filter>)\nPage: <page>", prefixed = false)
    fun guiLocksLockStatisticsLore(total: String, count: String, filter: String, page: String): Message

    @Msg(value = "<yellow>No locked players", prefixed = false)
    fun guiLocksNoLock(): Message

    @Msg(value = "Lock one with Create New Lock\nabove or /ashinv lock.", prefixed = false)
    fun guiLocksNoLockLore(): Message

    @Msg(value = "No lock matches this filter.", prefixed = false)
    fun guiLocksNoLockFilterLore(): Message

    @Msg(value = "Locked by: <by>\nLocked at: <time>", prefixed = false)
    fun guiLocksLoreLockedByLocked(by: String, time: String): Message

    @Msg(value = "<red>All locks have been removed!", prefixed = false)
    fun guiLocksAllRemoved(): Message

    @Msg(value = "<green>Unlocked <player>!", prefixed = false)
    fun guiLocksUnlocked(player: String): Message

    @Msg(value = "<red>Failed to unlock <player>", prefixed = false)
    fun guiLocksUnlockFailed(player: String): Message

    @Msg(value = "Player name", prefixed = false)
    fun guiLocksEnterPlayer(): Message

    @Msg(value = "<red>Player not found: <player>", prefixed = false)
    fun guiLocksPlayerNotFound(player: String): Message

    @Msg(value = "Duration, such as 30m, 1h, 1d or 'permanent'", prefixed = false)
    fun guiLocksEnterDuration(): Message

    @Msg(value = "<red>Invalid duration format. Use: 30s, 5m, 1h, 1d, 1w, or 'permanent'", prefixed = false)
    fun guiLocksInvalidDuration(): Message

    @Msg(value = "Reason (may stay empty)", prefixed = false)
    fun guiLocksEnterReason(): Message

    @Msg(value = "<green>Locked <player>'s inventory!", prefixed = false)
    fun guiLocksLocked(player: String): Message

    @Msg(value = "<red>Failed to lock inventory (may have been cancelled)", prefixed = false)
    fun guiLocksLockFailed(): Message

    @Msg(value = "<dark_aqua>Lock Manager", prefixed = false)
    fun guiLocksTitle(): Message

    @Msg(value = "All Locks", prefixed = false)
    fun guiLocksFilterAll(): Message

    @Msg(value = "Expiring Soon", prefixed = false)
    fun guiLocksFilterExpiring(): Message

    @Msg(value = "Permanent", prefixed = false)
    fun guiLocksFilterPermanent(): Message

    @Msg(value = "Currently selected", prefixed = false)
    fun guiLocksFilterSelected(): Message

    @Msg(value = "Click to filter", prefixed = false)
    fun guiLocksFilterClick(): Message

    @Msg(value = "Console or a plugin", prefixed = false)
    fun guiLocksSystem(): Message

    @Msg(value = "Expires: <time>", prefixed = false)
    fun guiLocksExpires(time: String): Message

    @Msg(value = "Duration: Permanent", prefixed = false)
    fun guiLocksPermanent(): Message

    @Msg(value = "\nReason: <reason>", prefixed = false)
    fun guiLocksReason(reason: String): Message

    @Msg(value = "\nScope: <scope>", prefixed = false)
    fun guiLocksScope(scope: String): Message

    @Msg(value = "Group: <group>", prefixed = false)
    fun guiLocksGroup(group: String): Message

    @Msg(value = "Slots: <slots>", prefixed = false)
    fun guiLocksSlots(slots: String): Message

    @Msg(value = "\nLeft-click: Unlock player\nRight-click: View player inventory", prefixed = false)
    fun guiLocksActions(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiTemplatesBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiTemplatesBackLore(): Message

    @Msg(value = "<green>Create Template", prefixed = false)
    fun guiTemplatesCreateTemplate(): Message

    @Msg(value = "Create a new template from\nyour current inventory\n\nClick to create", prefixed = false)
    fun guiTemplatesCreateTemplateLore(): Message

    @Msg(value = "<yellow>Refresh", prefixed = false)
    fun guiTemplatesRefresh(): Message

    @Msg(value = "Reload templates from disk", prefixed = false)
    fun guiTemplatesRefreshLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiTemplatesPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiTemplatesPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiTemplatesPage(page: String, pages: String): Message

    @Msg(value = "<count> total templates", prefixed = false)
    fun guiTemplatesPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiTemplatesNextPage(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiTemplatesClose(): Message

    @Msg(value = "ID: <template>", prefixed = false)
    fun guiTemplatesEntryId(template: String): Message

    @Msg(value = "Items: <items>\nCreated: <date>\nBy: <by>\n\nLeft-click: View/Edit\nRight-click: Quick actions", prefixed = false)
    fun guiTemplatesEntryLore(items: String, date: String, by: String): Message

    @Msg(value = "<gold>Create New Template", prefixed = false)
    fun guiTemplatesCreateNewTemplate(): Message

    @Msg(value = "Creates a template from your\ncurrent inventory state.\n\nUse /ashinv template create \\<name>\nto create a template.", prefixed = false)
    fun guiTemplatesCreateNewTemplateLore(): Message

    @Msg(value = "Return to template manager", prefixed = false)
    fun guiTemplatesBackToManagerLore(): Message

    @Msg(value = "<green>Apply to Player", prefixed = false)
    fun guiTemplatesApplyToPlayer(): Message

    @Msg(value = "Select a player to apply\nthis template to", prefixed = false)
    fun guiTemplatesApplyToPlayerLore(): Message

    @Msg(value = "<yellow>Edit Template", prefixed = false)
    fun guiTemplatesEditTemplate(): Message

    @Msg(value = "View and modify template contents", prefixed = false)
    fun guiTemplatesEditTemplateLore(): Message

    @Msg(value = "<red>Delete Template", prefixed = false)
    fun guiTemplatesDeleteTemplate(): Message

    @Msg(value = "Permanently delete this template\n\nThis cannot be undone!", prefixed = false)
    fun guiTemplatesDeleteTemplateLore(): Message

    @Msg(value = "Return to template actions", prefixed = false)
    fun guiTemplatesBackToActionsLore(): Message

    @Msg(value = "<count> online players", prefixed = false)
    fun guiTemplatesPlayersPageLore(count: String): Message

    @Msg(value = "Template: <template>\nTarget: <player>\n\nThis will replace the player's\ncurrent inventory!", prefixed = false)
    fun guiTemplatesApplyTemplateLore(template: String, player: String): Message

    @Msg(value = "Template: <template>\n\nThis action cannot be undone!\nThe template will be permanently deleted.", prefixed = false)
    fun guiTemplatesDeleteConfirmLore(template: String): Message

    @Msg(value = "<green>Confirm Delete", prefixed = false)
    fun guiTemplatesConfirmDelete(): Message

    @Msg(value = "<green>Experience", prefixed = false)
    fun guiTemplatesExperience(): Message

    @Msg(value = "Level: <level>\nProgress: <progress>%", prefixed = false)
    fun guiTemplatesExperienceLore(level: String, progress: String): Message

    @Msg(value = "<red>Health & Food", prefixed = false)
    fun guiTemplatesHealthFood(): Message

    @Msg(value = "Health: <health>\nFood: <food>\nSaturation: <saturation>", prefixed = false)
    fun guiTemplatesHealthFoodLore(health: String, food: String, saturation: String): Message

    @Msg(value = "<light_purple>Potion Effects", prefixed = false)
    fun guiTemplatesPotionEffects(): Message

    @Msg(value = "<green>Template '<template>' applied to <player>", prefixed = false)
    fun guiTemplatesApplied(template: String, player: String): Message

    @Msg(value = "<red>Template '<template>' deleted", prefixed = false)
    fun guiTemplatesDeleted(template: String): Message

    @Msg(value = "<dark_aqua>Template Manager", prefixed = false)
    fun guiTemplatesTitle(): Message

    @Msg(value = "<dark_aqua>Create Template", prefixed = false)
    fun guiTemplatesCreateTitle(): Message

    @Msg(value = "<dark_aqua>Template: <template>", prefixed = false)
    fun guiTemplatesTemplateTitle(template: String): Message

    @Msg(value = "<dark_aqua>Select Player - <template>", prefixed = false)
    fun guiTemplatesSelectPlayerTitle(template: String): Message

    @Msg(value = "<dark_aqua>Apply Template?", prefixed = false)
    fun guiTemplatesConfirmApplyTitle(): Message

    @Msg(value = "<dark_red>Delete Template?", prefixed = false)
    fun guiTemplatesDeleteTitle(): Message

    @Msg(value = "Unknown", prefixed = false)
    fun guiTemplatesUnknown(): Message

    @Msg(value = "System", prefixed = false)
    fun guiTemplatesSystem(): Message

    @Msg(value = "<yellow>Click to apply template", prefixed = false)
    fun guiTemplatesClickToApply(): Message

    @Msg(value = "No effects", prefixed = false)
    fun guiTemplatesNoEffects(): Message

    @Msg(value = "<effect> <level>", prefixed = false)
    fun guiTemplatesEffect(effect: String, level: String): Message

    @Msg(value = "... and <count> more", prefixed = false)
    fun guiTemplatesMore(count: String): Message

    @Msg(value = "<aqua>Select Export Scope", prefixed = false)
    fun guiExportSelectExportScope(): Message

    @Msg(value = "Choose what to export", prefixed = false)
    fun guiExportSelectExportScopeLore(): Message

    @Msg(value = "<yellow>Single Player", prefixed = false)
    fun guiExportSinglePlayer(): Message

    @Msg(value = "Export one player's data\n\nClick to select a player", prefixed = false)
    fun guiExportSinglePlayerLore(): Message

    @Msg(value = "<green>Entire Group", prefixed = false)
    fun guiExportEntireGroup(): Message

    @Msg(value = "Export all players in a group\n\nClick to select a group", prefixed = false)
    fun guiExportEntireGroupLore(): Message

    @Msg(value = "<light_purple>All Data", prefixed = false)
    fun guiExportAllData(): Message

    @Msg(value = "Export everything\n\nWarning: May take a while!", prefixed = false)
    fun guiExportAllDataLore(): Message

    @Msg(value = "\nClick to select", prefixed = false)
    fun guiExportClickToSelect(): Message

    @Msg(value = "Configure export options below", prefixed = false)
    fun guiExportConfigureHint(): Message

    @Msg(value = "<white>Format: JSON", prefixed = false)
    fun guiExportFormatJson(): Message

    @Msg(value = "Export format is JSON\n\nHuman-readable format\nCompatible with import", prefixed = false)
    fun guiExportFormatJsonLore(): Message

    @Msg(value = "\nClick to toggle", prefixed = false)
    fun guiExportClickToToggle(): Message

    @Msg(value = "<green>Export Now", prefixed = false)
    fun guiExportExportNow(): Message

    @Msg(value = "Click to start export", prefixed = false)
    fun guiExportExportNowLore(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiExportPageOf(page: String, pages: String): Message

    @Msg(value = "<dark_aqua>Export Tool", prefixed = false)
    fun guiExportTitle(): Message

    @Msg(value = "<dark_aqua>Export: <target>", prefixed = false)
    fun guiExportTitleTarget(target: String): Message

    @Msg(value = "Select Player", prefixed = false)
    fun guiExportSelectPlayer(): Message

    @Msg(value = "Select Group", prefixed = false)
    fun guiExportSelectGroup(): Message

    @Msg(value = "<dark_aqua>Export: All Data", prefixed = false)
    fun guiExportTitleAll(): Message

    @Msg(value = "<count> worlds", prefixed = false)
    fun guiExportGroupWorlds(count: String): Message

    @Msg(value = "<aqua>Export: <player>", prefixed = false)
    fun guiExportHeaderPlayer(player: String): Message

    @Msg(value = "<aqua>Export Group: <group>", prefixed = false)
    fun guiExportHeaderGroup(group: String): Message

    @Msg(value = "<aqua>Export All Data", prefixed = false)
    fun guiExportHeaderAll(): Message

    @Msg(value = "<aqua>Export", prefixed = false)
    fun guiExportHeader(): Message

    @Msg(value = "<green>Include Versions", prefixed = false)
    fun guiExportVersionsOn(): Message

    @Msg(value = "<gray>Include Versions", prefixed = false)
    fun guiExportVersionsOff(): Message

    @Msg(value = "Version history will be included", prefixed = false)
    fun guiExportVersionsOnLore(): Message

    @Msg(value = "Version history will be skipped", prefixed = false)
    fun guiExportVersionsOffLore(): Message

    @Msg(value = "<green>Include Deaths", prefixed = false)
    fun guiExportDeathsOn(): Message

    @Msg(value = "<gray>Include Deaths", prefixed = false)
    fun guiExportDeathsOff(): Message

    @Msg(value = "Death records will be included", prefixed = false)
    fun guiExportDeathsOnLore(): Message

    @Msg(value = "Death records will be skipped", prefixed = false)
    fun guiExportDeathsOffLore(): Message

    @Msg(value = "<yellow>Starting export...", prefixed = false)
    fun guiExportStarting(): Message

    @Msg(value = "No group selected", prefixed = false)
    fun guiExportNoGroup(): Message

    @Msg(value = "Invalid scope", prefixed = false)
    fun guiExportInvalidScope(): Message

    @Msg(value = "Unknown", prefixed = false)
    fun guiExportUnknown(): Message

    @Msg(value = "<green>Export complete!\n<gray>File: <yellow><file>\n<gray>Players: <players>", prefixed = false)
    fun guiExportComplete(file: String, players: String): Message

    @Msg(value = "<red>Export failed: <error>", prefixed = false)
    fun guiExportFailed(error: String): Message

    @Msg(value = "<red>Economy Disabled", prefixed = false)
    fun guiEconomyEconomyDisabled(): Message

    @Msg(value = "Per-group economy is not enabled\n\nEnable in config.yml:\neconomy:\n  enabled: true\n  separate-by-group: true", prefixed = false)
    fun guiEconomyEconomyDisabledLore(): Message

    @Msg(value = "<gold>Total Economy Value", prefixed = false)
    fun guiEconomyTotalEconomyValue(): Message

    @Msg(value = "<light_purple>Economy Health", prefixed = false)
    fun guiEconomyEconomyHealth(): Message

    @Msg(value = "<yellow>Refresh", prefixed = false)
    fun guiEconomyRefresh(): Message

    @Msg(value = "Click to refresh data", prefixed = false)
    fun guiEconomyRefreshLore(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiEconomyPageOf(page: String, pages: String): Message

    @Msg(value = "<count> players", prefixed = false)
    fun guiEconomyPageOfLore(count: String): Message

    @Msg(value = "<dark_aqua>Economy Overview", prefixed = false)
    fun guiEconomyTitle(): Message

    @Msg(value = "<dark_aqua>Economy: <group>", prefixed = false)
    fun guiEconomyTitleGroup(group: String): Message

    @Msg(value = "\n<count> groups", prefixed = false)
    fun guiEconomyGroupCount(count: String): Message

    @Msg(value = "<gray>Total: ", prefixed = false)
    fun guiEconomyTotal(): Message

    @Msg(value = "\n<yellow>Click to view leaderboard", prefixed = false)
    fun guiEconomyClickLeaderboard(): Message

    @Msg(value = "Healthy (balanced)", prefixed = false)
    fun guiEconomyHealthBalanced(): Message

    @Msg(value = "Moderate concentration", prefixed = false)
    fun guiEconomyHealthModerate(): Message

    @Msg(value = "High concentration", prefixed = false)
    fun guiEconomyHealthHigh(): Message

    @Msg(value = "\n<dark_gray>Gini coefficient: <gini>", prefixed = false)
    fun guiEconomyGini(gini: String): Message

    @Msg(value = "<count> players", prefixed = false)
    fun guiEconomyPlayerCount(count: String): Message

    @Msg(value = "#<rank> <player>", prefixed = false)
    fun guiEconomyRank(rank: String, player: String): Message

    @Msg(value = "<red>Clear Inventories", prefixed = false)
    fun guiBulkClearInventories(): Message

    @Msg(value = "Clear all inventories for\nall players in a group\n\nClick to select a group", prefixed = false)
    fun guiBulkClearInventoriesLore(): Message

    @Msg(value = "<green>Apply Template", prefixed = false)
    fun guiBulkApplyTemplate(): Message

    @Msg(value = "Apply a template to all\nplayers in a group\n\nClick to select a group", prefixed = false)
    fun guiBulkApplyTemplateLore(): Message

    @Msg(value = "<yellow>Reset Stats", prefixed = false)
    fun guiBulkResetStats(): Message

    @Msg(value = "Reset health, hunger, XP for\nall players in a group\n\nClick to select a group", prefixed = false)
    fun guiBulkResetStatsLore(): Message

    @Msg(value = "<aqua>Export Data", prefixed = false)
    fun guiBulkExportData(): Message

    @Msg(value = "Export all player data for\na group to a file\n\nClick to select a group", prefixed = false)
    fun guiBulkExportDataLore(): Message

    @Msg(value = "<light_purple>Active Operations", prefixed = false)
    fun guiBulkActiveOperations(): Message

    @Msg(value = "<count> operation(s) running\n\nClick to view status", prefixed = false)
    fun guiBulkActiveOperationsLore(count: String): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiBulkBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiBulkBackLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiBulkClose(): Message

    @Msg(value = "Return to bulk operations", prefixed = false)
    fun guiBulkBackToOperationsLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiBulkPreviousPage(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiBulkPage(page: String, pages: String): Message

    @Msg(value = "<count> total groups", prefixed = false)
    fun guiBulkGroupsPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiBulkNextPage(): Message

    @Msg(value = "Players: <players>\nWorlds: <worlds>\n\nClick to select", prefixed = false)
    fun guiBulkGroupLore(players: String, worlds: String): Message

    @Msg(value = "Return to group selection", prefixed = false)
    fun guiBulkBackToGroupsLore(): Message

    @Msg(value = "<red>No Templates", prefixed = false)
    fun guiBulkNoTemplates(): Message

    @Msg(value = "No templates are available\n\nCreate a template first with:\n/ashinv template create \\<name>", prefixed = false)
    fun guiBulkNoTemplatesLore(): Message

    @Msg(value = "<count> total templates", prefixed = false)
    fun guiBulkTemplatesPageLore(count: String): Message

    @Msg(value = "ID: <template>", prefixed = false)
    fun guiBulkTemplateId(template: String): Message

    @Msg(value = "\nClick to select", prefixed = false)
    fun guiBulkClickToSelect(): Message

    @Msg(value = "Group: <group>\nAffected players: <players>", prefixed = false)
    fun guiBulkConfirmGroup(group: String, players: String): Message

    @Msg(value = "<gray>No Active Operations", prefixed = false)
    fun guiBulkNoActiveOperations(): Message

    @Msg(value = "There are no bulk operations\ncurrently running.", prefixed = false)
    fun guiBulkNoActiveOperationsLore(): Message

    @Msg(value = "<yellow>Refresh", prefixed = false)
    fun guiBulkRefresh(): Message

    @Msg(value = "Update status", prefixed = false)
    fun guiBulkRefreshLore(): Message

    @Msg(value = "Group: <group>\nProgress: <percent>%\nProcessed: <processed>/<total>\nSuccess: <successful>\nFailed: <failed>\n\nClick to cancel", prefixed = false)
    fun guiBulkProgressLore(group: String, percent: String, processed: String, total: String, successful: String, failed: String): Message

    @Msg(value = "<dark_aqua>Bulk Operations", prefixed = false)
    fun guiBulkTitle(): Message

    @Msg(value = "<dark_aqua>Select Group - <operation>", prefixed = false)
    fun guiBulkSelectGroupTitle(operation: String): Message

    @Msg(value = "<dark_aqua>Select Template - <group>", prefixed = false)
    fun guiBulkSelectTemplateTitle(group: String): Message

    @Msg(value = "<dark_aqua>Confirm <operation>", prefixed = false)
    fun guiBulkConfirmTitle(operation: String): Message

    @Msg(value = "<dark_aqua>Operation Status", prefixed = false)
    fun guiBulkStatusTitle(): Message

    @Msg(value = "Template: <template>", prefixed = false)
    fun guiBulkConfirmTemplate(template: String): Message

    @Msg(value = "WARNING: This will DELETE\nall inventory data!\nThis cannot be undone!", prefixed = false)
    fun guiBulkWarningClear(): Message

    @Msg(value = "This will REPLACE all player\ninventories with the template!", prefixed = false)
    fun guiBulkWarningTemplate(): Message

    @Msg(value = "This will reset health, hunger,\nand experience for all players.", prefixed = false)
    fun guiBulkWarningStats(): Message

    @Msg(value = "This will export all player\ndata to a JSON file.", prefixed = false)
    fun guiBulkWarningExport(): Message

    @Msg(value = "Clear Inventories", prefixed = false)
    fun guiBulkOperationClear(): Message

    @Msg(value = "Apply Template", prefixed = false)
    fun guiBulkOperationTemplate(): Message

    @Msg(value = "Reset Stats", prefixed = false)
    fun guiBulkOperationStats(): Message

    @Msg(value = "Export Data", prefixed = false)
    fun guiBulkOperationExport(): Message

    @Msg(value = "<yellow>Starting <operation>...", prefixed = false)
    fun guiBulkStarting(operation: String): Message

    @Msg(value = "<green><operation> complete: <success>/<total> successful (<duration>ms)", prefixed = false)
    fun guiBulkComplete(operation: String, success: String, total: String, duration: String): Message

    @Msg(value = "<yellow><operation> complete: <success>/<total> successful (<duration>ms)", prefixed = false)
    fun guiBulkCompleteWithFailures(operation: String, success: String, total: String, duration: String): Message

    @Msg(value = "<red>Failed: <count> players", prefixed = false)
    fun guiBulkFailedPlayers(count: String): Message

    @Msg(value = "<red>Error: <error>", prefixed = false)
    fun guiBulkError(error: String): Message

    @Msg(value = "<yellow>Operation cancelled", prefixed = false)
    fun guiBulkCancelled(): Message

    @Msg(value = "<red>Could not cancel operation", prefixed = false)
    fun guiBulkCancelFailed(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiBrowserBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiBrowserBackLore(): Message

    @Msg(value = "<light_purple>Bulk Operations", prefixed = false)
    fun guiBrowserBulkOperations(): Message

    @Msg(value = "Perform operations on\nall players in a group", prefixed = false)
    fun guiBrowserBulkOperationsLore(): Message

    @Msg(value = "<aqua>Search Inventories", prefixed = false)
    fun guiBrowserSearchInventories(): Message

    @Msg(value = "Search for items across\nplayer inventories", prefixed = false)
    fun guiBrowserSearchInventoriesLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiBrowserPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiBrowserPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiBrowserPage(page: String, pages: String): Message

    @Msg(value = "<count> total groups", prefixed = false)
    fun guiBrowserGroupsPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiBrowserNextPage(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiBrowserClose(): Message

    @Msg(value = "Players: <players> (<online> online)\nWorlds: <worlds>\nPatterns: <patterns>\nPriority: <priority>\n", prefixed = false)
    fun guiBrowserGroupLore(players: String, online: String, worlds: String, patterns: String, priority: String): Message

    @Msg(value = "Left-click: View details\nRight-click: Quick actions", prefixed = false)
    fun guiBrowserGroupActions(): Message

    @Msg(value = "Worlds: <worlds>\nPriority: <priority>", prefixed = false)
    fun guiBrowserActionsHeaderLore(worlds: String, priority: String): Message

    @Msg(value = "<aqua>View Details", prefixed = false)
    fun guiBrowserViewDetails(): Message

    @Msg(value = "View full group details", prefixed = false)
    fun guiBrowserViewDetailsLore(): Message

    @Msg(value = "<red>Clear All Inventories", prefixed = false)
    fun guiBrowserClearAllInventories(): Message

    @Msg(value = "Clear inventories for all\nplayers in this group\n\nWARNING: This cannot be undone!", prefixed = false)
    fun guiBrowserClearAllInventoriesLore(): Message

    @Msg(value = "<green>Apply Template", prefixed = false)
    fun guiBrowserApplyTemplate(): Message

    @Msg(value = "Apply a template to all\nplayers in this group", prefixed = false)
    fun guiBrowserApplyTemplateLore(): Message

    @Msg(value = "Return to group browser", prefixed = false)
    fun guiBrowserBackToBrowserLore(): Message

    @Msg(value = "Group: <group>\n\nThis will DELETE all inventory\ndata for every player in this group!\n\nThis action cannot be undone!", prefixed = false)
    fun guiBrowserClearConfirmLore(group: String): Message

    @Msg(value = "<green>Confirm Clear", prefixed = false)
    fun guiBrowserConfirmClear(): Message

    @Msg(value = "Return to group actions", prefixed = false)
    fun guiBrowserBackToActionsLore(): Message

    @Msg(value = "<red>No Templates", prefixed = false)
    fun guiBrowserNoTemplates(): Message

    @Msg(value = "No templates are available\n\nCreate a template first with:\n/ashinv template create \\<name>", prefixed = false)
    fun guiBrowserNoTemplatesLore(): Message

    @Msg(value = "<count> total templates", prefixed = false)
    fun guiBrowserTemplatesPageLore(count: String): Message

    @Msg(value = "ID: <template>", prefixed = false)
    fun guiBrowserTemplateId(template: String): Message

    @Msg(value = "\nClick to apply to group", prefixed = false)
    fun guiBrowserTemplateClick(): Message

    @Msg(value = "Template: <template>\nGroup: <group>\n\nThis will apply the template\nto ALL players in this group!", prefixed = false)
    fun guiBrowserApplyConfirmLore(template: String, group: String): Message

    @Msg(value = "<dark_aqua>Group Browser", prefixed = false)
    fun guiBrowserTitle(): Message

    @Msg(value = "<dark_aqua>Group: <group>", prefixed = false)
    fun guiBrowserGroupTitle(group: String): Message

    @Msg(value = "<dark_red>Clear Group Inventories?", prefixed = false)
    fun guiBrowserClearTitle(): Message

    @Msg(value = "<dark_aqua>Apply Template to Group?", prefixed = false)
    fun guiBrowserApplyTitle(): Message

    @Msg(value = "Worlds:", prefixed = false)
    fun guiBrowserWorldsHeader(): Message

    @Msg(value = "  - <world>", prefixed = false)
    fun guiBrowserWorldEntry(world: String): Message

    @Msg(value = "  ... and <count> more", prefixed = false)
    fun guiBrowserWorldsMore(count: String): Message

    @Msg(value = "\n<light_purple>Default group\n", prefixed = false)
    fun guiBrowserDefaultGroup(): Message

    @Msg(value = "\n", prefixed = false)
    fun guiBrowserNotDefault(): Message

    @Msg(value = "<yellow>Starting bulk clear operation...", prefixed = false)
    fun guiBrowserClearStarting(): Message

    @Msg(value = "<green>Cleared <success>/<total> player inventories in group '<group>'", prefixed = false)
    fun guiBrowserCleared(success: String, total: String, group: String): Message

    @Msg(value = "<yellow>Cleared <success>/<total> player inventories in group '<group>'", prefixed = false)
    fun guiBrowserClearedWithFailures(success: String, total: String, group: String): Message

    @Msg(value = "<yellow>Starting bulk template apply...", prefixed = false)
    fun guiBrowserApplyStarting(): Message

    @Msg(value = "<green>Applied template '<template>' to <success>/<total> players in group '<group>'", prefixed = false)
    fun guiBrowserApplied(template: String, success: String, total: String, group: String): Message

    @Msg(value = "<yellow>Applied template '<template>' to <success>/<total> players in group '<group>'", prefixed = false)
    fun guiBrowserAppliedWithFailures(template: String, success: String, total: String, group: String): Message

    @Msg(value = "<green>Search Players", prefixed = false)
    fun guiLookupSearchPlayers(): Message

    @Msg(value = "\nEnter a player name prefix", prefixed = false)
    fun guiLookupSearchPlayersLore(): Message

    @Msg(value = "<red>Clear Search", prefixed = false)
    fun guiLookupClearSearch(): Message

    @Msg(value = "Click to clear search", prefixed = false)
    fun guiLookupClearSearchLore(): Message

    @Msg(value = "<gold>Recent Players", prefixed = false)
    fun guiLookupRecentPlayers(): Message

    @Msg(value = "Recently viewed players", prefixed = false)
    fun guiLookupRecentPlayersLore(): Message

    @Msg(value = "<green>Online Players", prefixed = false)
    fun guiLookupOnlinePlayers(): Message

    @Msg(value = "Currently online players", prefixed = false)
    fun guiLookupOnlinePlayersLore(): Message

    @Msg(value = "<aqua>Search Results", prefixed = false)
    fun guiLookupSearchResults(): Message

    @Msg(value = "Found <count> players matching '<query>'", prefixed = false)
    fun guiLookupSearchResultsLore(count: String, query: String): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiLookupPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiLookupPreviousPageLore(page: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiLookupNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiLookupNextPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiLookupPage(page: String, pages: String): Message

    @Msg(value = "<count> results", prefixed = false)
    fun guiLookupPageLore(count: String): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiLookupBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiLookupBackLore(): Message

    @Msg(value = "<aqua>Browse All Players", prefixed = false)
    fun guiLookupBrowseAllPlayers(): Message

    @Msg(value = "View complete player list", prefixed = false)
    fun guiLookupBrowseAllPlayersLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiLookupClose(): Message

    @Msg(value = "<dark_aqua>Player Lookup", prefixed = false)
    fun guiLookupTitle(): Message

    @Msg(value = "Click to search by name", prefixed = false)
    fun guiLookupClickToSearch(): Message

    @Msg(value = "Current search: <query>", prefixed = false)
    fun guiLookupCurrentSearch(query: String): Message

    @Msg(value = "Status: Online\n\n<yellow>Click to view details", prefixed = false)
    fun guiLookupEntryOnline(): Message

    @Msg(value = "Status: Offline\n\n<yellow>Click to view details", prefixed = false)
    fun guiLookupEntryOffline(): Message

    @Msg(value = "Player name, or how it starts", prefixed = false)
    fun guiLookupEnterName(): Message

    @Msg(value = "<red>Group Not Found", prefixed = false)
    fun guiRestrictionsGroupNotFound(): Message

    @Msg(value = "The group '<group>' does not exist", prefixed = false)
    fun guiRestrictionsGroupNotFoundLore(group: String): Message

    @Msg(value = "<red>Back", prefixed = false)
    fun guiRestrictionsBack(): Message

    @Msg(value = "Return to group list\n", prefixed = false)
    fun guiRestrictionsBackLore(): Message

    @Msg(value = "<red>Cancel", prefixed = false)
    fun guiRestrictionsCancel(): Message

    @Msg(value = "Discard all changes", prefixed = false)
    fun guiRestrictionsCancelLore(): Message

    @Msg(value = "<gold>Add Restriction", prefixed = false)
    fun guiRestrictionsAddRestriction(): Message

    @Msg(value = "<yellow>Left-click: <gray>choose from your items\n<yellow>Right-click: <gray>type a pattern", prefixed = false)
    fun guiRestrictionsAddRestrictionLore(): Message

    @Msg(value = "\nLeft-click: Toggle mode\nRight-click: Disable", prefixed = false)
    fun guiRestrictionsLoreLeftClickToggle(): Message

    @Msg(value = "<gold>Action: <action>", prefixed = false)
    fun guiRestrictionsAction(action: String): Message

    @Msg(value = "\nClick to cycle through actions", prefixed = false)
    fun guiRestrictionsActionLore(): Message

    @Msg(value = "<yellow>Notifications", prefixed = false)
    fun guiRestrictionsNotifications(): Message

    @Msg(value = "Notify Player: <player>\nNotify Admins: <admin>\n\nLeft-click: Toggle player notifications\nRight-click: Toggle admin notifications", prefixed = false)
    fun guiRestrictionsNotificationsLore(player: String, admin: String): Message

    @Msg(value = "<gray>Empty Slot", prefixed = false)
    fun guiRestrictionsEmptySlot(): Message

    @Msg(value = "Drag an item to the hopper\nto add a restriction", prefixed = false)
    fun guiRestrictionsEmptySlotLore(): Message

    @Msg(value = "\nLeft-click: Remove restriction\nRight-click: Toggle strip-on-exit", prefixed = false)
    fun guiRestrictionsLoreLeftClickRemove(): Message

    @Msg(value = "<aqua>Restriction Info", prefixed = false)
    fun guiRestrictionsRestrictionInfo(): Message

    @Msg(value = "Mode: <mode>\nActive Patterns: <patterns>\nStrip-on-Exit: <strip>\nAction: <action>\n\nPattern Syntax:\n- MATERIAL - exact match\n- *_SWORD - wildcard match\n- DIAMOND:SHARPNESS:5+ - enchant check", prefixed = false)
    fun guiRestrictionsRestrictionInfoLore(mode: String, patterns: String, strip: String, action: String): Message

    @Msg(value = "<dark_aqua>Item Restrictions: <group>", prefixed = false)
    fun guiRestrictionsTitle(group: String): Message

    @Msg(value = "Click to save restrictions", prefixed = false)
    fun guiRestrictionsSaveLore(): Message

    @Msg(value = "<green>Restrictions saved!", prefixed = false)
    fun guiRestrictionsSaved(): Message

    @Msg(value = "Material pattern, such as DIAMOND_SWORD or *_SWORD", prefixed = false)
    fun guiRestrictionsEnterPattern(): Message

    @Msg(value = "Blocklist", prefixed = false)
    fun guiRestrictionsModeBlacklist(): Message

    @Msg(value = "Allowlist", prefixed = false)
    fun guiRestrictionsModeWhitelist(): Message

    @Msg(value = "Off", prefixed = false)
    fun guiRestrictionsModeDisabled(): Message

    @Msg(value = "Mode: <mode>", prefixed = false)
    fun guiRestrictionsMode(mode: String): Message

    @Msg(value = "Items on the list are blocked", prefixed = false)
    fun guiRestrictionsModeBlacklistLore(): Message

    @Msg(value = "Only items on the list are allowed", prefixed = false)
    fun guiRestrictionsModeWhitelistLore(): Message

    @Msg(value = "Restrictions are disabled", prefixed = false)
    fun guiRestrictionsModeDisabledLore(): Message

    @Msg(value = "Delete restricted items", prefixed = false)
    fun guiRestrictionsActionRemove(): Message

    @Msg(value = "Drop items on ground", prefixed = false)
    fun guiRestrictionsActionDrop(): Message

    @Msg(value = "Block group switch", prefixed = false)
    fun guiRestrictionsActionPrevent(): Message

    @Msg(value = "Store in player vault", prefixed = false)
    fun guiRestrictionsActionVault(): Message

    @Msg(value = "On", prefixed = false)
    fun guiRestrictionsOn(): Message

    @Msg(value = "Off", prefixed = false)
    fun guiRestrictionsOff(): Message

    @Msg(value = "[Strip on Exit]", prefixed = false)
    fun guiRestrictionsTypeStrip(): Message

    @Msg(value = "[Restricted]", prefixed = false)
    fun guiRestrictionsTypeRestricted(): Message

    @Msg(value = "<gray>Pattern: <pattern>", prefixed = false)
    fun guiRestrictionsPattern(pattern: String): Message

    @Msg(value = "<green>Added restriction: <pattern>", prefixed = false)
    fun guiRestrictionsAdded(pattern: String): Message

    @Msg(value = "<red>Not a valid pattern: <pattern>", prefixed = false)
    fun guiRestrictionsInvalid(pattern: String): Message

    @Msg(value = "<dark_aqua>Choose an item", prefixed = false)
    fun guiRestrictionsPickTitle(): Message

    @Msg(value = "Click to add it to the restrictions\n<dark_gray>Your item stays with you", prefixed = false)
    fun guiRestrictionsPickLore(): Message

    @Msg(value = "<red>You carry no items", prefixed = false)
    fun guiRestrictionsPickEmpty(): Message

    @Msg(value = "<yellow>Warning: You have unsaved changes to restrictions!", prefixed = false)
    fun guiRestrictionsUnsavedClose(): Message

    @Msg(value = "<green>Add Pattern", prefixed = false)
    fun guiPatternsAddPattern(): Message

    @Msg(value = "Click to enter a pattern\n\nExample patterns:\n  ^survival_.*  (starts with survival_)\n  .*_nether\$    (ends with _nether)\n  ^(hub|lobby)\$ (exactly hub or lobby)", prefixed = false)
    fun guiPatternsAddPatternLore(): Message

    @Msg(value = "Pattern for world names (a regular expression)", prefixed = false)
    fun guiPatternsEnterPattern(): Message

    @Msg(value = "<green>Pattern added: <pattern>", prefixed = false)
    fun guiPatternsAdded(pattern: String): Message

    @Msg(value = "<red>Failed to add the pattern: <error>", prefixed = false)
    fun guiPatternsAddFailed(error: String): Message

    @Msg(value = "<aqua>Pattern Info", prefixed = false)
    fun guiPatternsPatternInfo(): Message

    @Msg(value = "Patterns are regex expressions\nused to auto-assign worlds.\n\nWorlds matching a pattern will\nuse this group's inventory.\n\nClick a pattern to remove it.", prefixed = false)
    fun guiPatternsPatternInfoLore(): Message

    @Msg(value = "<yellow>Test Patterns", prefixed = false)
    fun guiPatternsTestPatterns(): Message

    @Msg(value = "See which worlds match patterns", prefixed = false)
    fun guiPatternsTestPatternsLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiPatternsBack(): Message

    @Msg(value = "Return to group editor", prefixed = false)
    fun guiPatternsBackLore(): Message

    @Msg(value = "<aqua>Previous Page", prefixed = false)
    fun guiPatternsPreviousPage(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiPatternsPage(page: String, pages: String): Message

    @Msg(value = "<count> patterns", prefixed = false)
    fun guiPatternsPageLore(count: String): Message

    @Msg(value = "<aqua>Next Page", prefixed = false)
    fun guiPatternsNextPage(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiPatternsClose(): Message

    @Msg(value = "<gray>No Patterns", prefixed = false)
    fun guiPatternsNoPatterns(): Message

    @Msg(value = "This group has no patterns defined.\n\nUse /ashinv pattern add <group> \\<regex>\nto add a pattern.", prefixed = false)
    fun guiPatternsNoPatternsLore(group: String): Message

    @Msg(value = "Matching worlds: <count>", prefixed = false)
    fun guiPatternsLoreMatchingWorlds(count: String): Message

    @Msg(value = "\nClick to remove this pattern", prefixed = false)
    fun guiPatternsLoreClickToRemove(): Message

    @Msg(value = "<dark_aqua>Patterns: <group>", prefixed = false)
    fun guiPatternsTitle(group: String): Message

    @Msg(value = "<aqua>Removed pattern '<pattern>' from group '<group>'", prefixed = false)
    fun guiPatternsRemoved(pattern: String, group: String): Message

    @Msg(value = "<red>Failed to remove pattern: <error>", prefixed = false)
    fun guiPatternsRemoveFailed(error: String): Message

    @Msg(value = "<aqua>=== Pattern Matches for <group> ===", prefixed = false)
    fun guiPatternsMatchesHeader(group: String): Message

    @Msg(value = "<gray>No patterns defined.", prefixed = false)
    fun guiPatternsNoneDefined(): Message

    @Msg(value = "<green>  <world>", prefixed = false)
    fun guiPatternsMatch(world: String): Message

    @Msg(value = "<red>Group Not Found", prefixed = false)
    fun guiGroupeditGroupNotFound(): Message

    @Msg(value = "\nPriority: <priority>", prefixed = false)
    fun guiGroupeditLorePriority(priority: String): Message

    @Msg(value = "<green>Manage Worlds", prefixed = false)
    fun guiGroupeditManageWorlds(): Message

    @Msg(value = "Worlds: <worlds>\n\nClick to manage world assignments", prefixed = false)
    fun guiGroupeditManageWorldsLore(worlds: String): Message

    @Msg(value = "<aqua>Manage Patterns", prefixed = false)
    fun guiGroupeditManagePatterns(): Message

    @Msg(value = "Patterns: <patterns>\n\nClick to manage regex patterns", prefixed = false)
    fun guiGroupeditManagePatternsLore(patterns: String): Message

    @Msg(value = "<yellow>Group Settings", prefixed = false)
    fun guiGroupeditGroupSettings(): Message

    @Msg(value = "Click to modify group settings", prefixed = false)
    fun guiGroupeditGroupSettingsLore(): Message

    @Msg(value = "<light_purple>Priority: <priority>", prefixed = false)
    fun guiGroupeditPriority(priority: String): Message

    @Msg(value = "Higher priority wins conflicts\n\nLeft-click: +1\nRight-click: -1\nShift+click: +/-10", prefixed = false)
    fun guiGroupeditPriorityLore(): Message

    @Msg(value = "<dark_purple>Conditions", prefixed = false)
    fun guiGroupeditConditions(): Message

    @Msg(value = "\nClick to edit who qualifies\nfor this group", prefixed = false)
    fun guiGroupeditConditionsLore(): Message

    @Msg(value = "<red>Item Restrictions", prefixed = false)
    fun guiGroupeditItemRestrictions(): Message

    @Msg(value = "Click to edit the items\nallowed in this group", prefixed = false)
    fun guiGroupeditItemRestrictionsLore(): Message

    @Msg(value = "<red>Delete Group", prefixed = false)
    fun guiGroupeditDeleteGroup(): Message

    @Msg(value = "WARNING: This cannot be undone!\n\nClick to delete", prefixed = false)
    fun guiGroupeditDeleteGroupLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiGroupeditClose(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiGroupeditBack(): Message

    @Msg(value = "Return to group list", prefixed = false)
    fun guiGroupeditBackLore(): Message

    @Msg(value = "<dark_aqua>Edit Group: <group>", prefixed = false)
    fun guiGroupeditTitle(group: String): Message

    @Msg(value = "Default Group (cannot delete)", prefixed = false)
    fun guiGroupeditDefault(): Message

    @Msg(value = "Custom Group", prefixed = false)
    fun guiGroupeditCustom(): Message

    @Msg(value = "<aqua>Priority updated to <priority>", prefixed = false)
    fun guiGroupeditPriorityUpdated(priority: String): Message

    @Msg(value = "Conditions set", prefixed = false)
    fun guiGroupeditConditionsSet(): Message

    @Msg(value = "No conditions", prefixed = false)
    fun guiGroupeditNoConditions(): Message

    @Msg(value = "<red>You don't have permission to edit item restrictions.", prefixed = false)
    fun guiGroupeditNoPermissionRestrictions(): Message

    @Msg(value = "<green>Group '<group>' deleted!", prefixed = false)
    fun guiGroupeditDeleted(group: String): Message

    @Msg(value = "<red>Failed to delete group: <error>", prefixed = false)
    fun guiGroupeditDeleteFailed(error: String): Message

    @Msg(value = "Group: <group>\n\nThis cannot be undone!", prefixed = false)
    fun guiGroupeditDeleteConfirm(group: String): Message

    @Msg(value = "<gold>Player: <player>", prefixed = false)
    fun guiMergePlayer(player: String): Message

    @Msg(value = "Merging inventories between groups", prefixed = false)
    fun guiMergePlayerLore(): Message

    @Msg(value = "<aqua>Source: <group>", prefixed = false)
    fun guiMergeSource(group: String): Message

    @Msg(value = "Items: <items>\nArmor: <armor> pieces\nLevel: <level>", prefixed = false)
    fun guiMergeSourceLore(items: String, armor: String, level: String): Message

    @Msg(value = "<yellow>Strategy: <strategy>", prefixed = false)
    fun guiMergeStrategy(strategy: String): Message

    @Msg(value = "<green>Target: <group>", prefixed = false)
    fun guiMergeTarget(group: String): Message

    @Msg(value = "Items: <items>\nArmor: <armor> pieces\nLevel: <level>", prefixed = false)
    fun guiMergeTargetLore(items: String, armor: String, level: String): Message

    @Msg(value = "<aqua>Source Inventory", prefixed = false)
    fun guiMergeSourceInventory(): Message

    @Msg(value = "<green>Target Inventory", prefixed = false)
    fun guiMergeTargetInventory(): Message

    @Msg(value = "<red>Cancel", prefixed = false)
    fun guiMergeCancel(): Message

    @Msg(value = "Cancel the merge operation", prefixed = false)
    fun guiMergeCancelLore(): Message

    @Msg(value = "<aqua>Keep All Source", prefixed = false)
    fun guiMergeKeepAllSource(): Message

    @Msg(value = "Resolve all conflicts by keeping source items", prefixed = false)
    fun guiMergeKeepAllSourceLore(): Message

    @Msg(value = "<green>Keep All Target", prefixed = false)
    fun guiMergeKeepAllTarget(): Message

    @Msg(value = "Resolve all conflicts by keeping target items", prefixed = false)
    fun guiMergeKeepAllTargetLore(): Message

    @Msg(value = "<yellow>Combine All", prefixed = false)
    fun guiMergeCombineAll(): Message

    @Msg(value = "Try to combine items where possible", prefixed = false)
    fun guiMergeCombineAllLore(): Message

    @Msg(value = "Source: <source> x<source-amount>\nTarget: <target> x<target-amount>\n\nClick to cycle resolution", key = "gui-merge-lore-source-x-target", prefixed = false)
    fun guiMergeLoreSourceXTarget(source: String, sourceAmount: String, target: String, targetAmount: String): Message

    @Msg(value = "<dark_aqua>Merge: <source> -> <target>", prefixed = false)
    fun guiMergeTitle(source: String, target: String): Message

    @Msg(value = "Empty", prefixed = false)
    fun guiMergeEmpty(): Message

    @Msg(value = "No Conflicts", prefixed = false)
    fun guiMergeNoConflicts(): Message

    @Msg(value = "<count> Conflict(s)", prefixed = false)
    fun guiMergeConflicts(count: String): Message

    @Msg(value = "<count> unresolved", prefixed = false)
    fun guiMergeUnresolved(count: String): Message

    @Msg(value = "All resolved", prefixed = false)
    fun guiMergeAllResolved(): Message

    @Msg(value = "<gold>Conflict in slot <slot>\n<aqua>Click to keep this source item", prefixed = false)
    fun guiMergeConflictSource(slot: String): Message

    @Msg(value = "<gold>Conflict in slot <slot>\n<green>Click to keep this target item", prefixed = false)
    fun guiMergeConflictTarget(slot: String): Message

    @Msg(value = "Unresolved", prefixed = false)
    fun guiMergeResolutionPending(): Message

    @Msg(value = "Keep Source", prefixed = false)
    fun guiMergeResolutionSource(): Message

    @Msg(value = "Keep Target", prefixed = false)
    fun guiMergeResolutionTarget(): Message

    @Msg(value = "Combine", prefixed = false)
    fun guiMergeResolutionCombine(): Message

    @Msg(value = "Slot <slot>: <status>", prefixed = false)
    fun guiMergeSlot(slot: String, status: String): Message

    @Msg(value = "Add items, stack where possible", prefixed = false)
    fun guiMergeStrategyCombine(): Message

    @Msg(value = "Replace target with source", prefixed = false)
    fun guiMergeStrategyReplace(): Message

    @Msg(value = "Keep higher count per slot", prefixed = false)
    fun guiMergeStrategyKeepHigher(): Message

    @Msg(value = "Resolve conflicts manually", prefixed = false)
    fun guiMergeStrategyManual(): Message

    @Msg(value = "<green>Confirm Merge", prefixed = false)
    fun guiMergeConfirm(): Message

    @Msg(value = "Click to execute the merge", prefixed = false)
    fun guiMergeConfirmLore(): Message

    @Msg(value = "<gray>Resolve Conflicts First", prefixed = false)
    fun guiMergeResolveFirst(): Message

    @Msg(value = "<count> conflict(s) unresolved", prefixed = false)
    fun guiMergeResolveFirstLore(count: String): Message

    @Msg(value = "<green>Force Save", prefixed = false)
    fun guiPlayerForceSave(): Message

    @Msg(value = "Save player's current inventory", prefixed = false)
    fun guiPlayerForceSaveLore(): Message

    @Msg(value = "<aqua>Force Load", prefixed = false)
    fun guiPlayerForceLoad(): Message

    @Msg(value = "Reload player's inventory from storage", prefixed = false)
    fun guiPlayerForceLoadLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiPlayerBack(): Message

    @Msg(value = "Return to player list", prefixed = false)
    fun guiPlayerBackLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiPlayerClose(): Message

    @Msg(value = "<dark_aqua>Player: <player>", prefixed = false)
    fun guiPlayerTitle(player: String): Message

    @Msg(value = "UUID: <uuid>\n<green>Status: Online", prefixed = false)
    fun guiPlayerHeadOnline(uuid: String): Message

    @Msg(value = "UUID: <uuid>\n<red>Status: Offline", prefixed = false)
    fun guiPlayerHeadOffline(uuid: String): Message

    @Msg(value = "Has inventory data\n\nClick to view inventory", prefixed = false)
    fun guiPlayerGroupData(): Message

    @Msg(value = "No data stored", prefixed = false)
    fun guiPlayerGroupNoData(): Message

    @Msg(value = "<green>Saved <player>'s inventory.", prefixed = false)
    fun guiPlayerSaved(player: String): Message

    @Msg(value = "<aqua>Reloaded <player>'s inventory.", prefixed = false)
    fun guiPlayerReloaded(player: String): Message

    @Msg(value = "<gold>Preset: Share Hotbar", prefixed = false)
    fun guiSharedPresetShareHotbar(): Message

    @Msg(value = "Click to toggle all hotbar slots\nas shared (Keep mode)", prefixed = false)
    fun guiSharedPresetShareHotbarLore(): Message

    @Msg(value = "<aqua>Preset: Share Armor", prefixed = false)
    fun guiSharedPresetShareArmor(): Message

    @Msg(value = "Click to toggle all armor slots\nas shared (Keep mode)", prefixed = false)
    fun guiSharedPresetShareArmorLore(): Message

    @Msg(value = "<light_purple>Preset: Share All", prefixed = false)
    fun guiSharedPresetShareAll(): Message

    @Msg(value = "Click to toggle every slot\nas shared (Keep mode)", prefixed = false)
    fun guiSharedPresetShareAllLore(): Message

    @Msg(value = "<red>Clear All Shared Slots", prefixed = false)
    fun guiSharedClearAllSharedSlots(): Message

    @Msg(value = "Click to remove all shared slots", prefixed = false)
    fun guiSharedClearAllSharedSlotsLore(): Message

    @Msg(value = "<red>Cancel", prefixed = false)
    fun guiSharedCancel(): Message

    @Msg(value = "Discard all changes", prefixed = false)
    fun guiSharedCancelLore(): Message

    @Msg(value = "Click to toggle", prefixed = false)
    fun guiSharedLoreClickToToggle(): Message

    @Msg(value = "<aqua>Slot Mode Info", prefixed = false)
    fun guiSharedSlotModeInfo(): Message

    @Msg(value = "Keep: the item stays across group switches\nLocked: it stays and cannot be moved\nSynced: the same item in every group\n\nLeft-click a slot: Toggle shared\nRight-click a slot: Cycle mode", prefixed = false)
    fun guiSharedSlotModeInfoLore(): Message

    @Msg(value = "Status: <status>\n\nLeft-click: Toggle shared\nRight-click: Cycle mode", prefixed = false)
    fun guiSharedLoreStatusLeftClick(status: String): Message

    @Msg(value = "<dark_aqua>Shared Slots Editor", prefixed = false)
    fun guiSharedTitle(): Message

    @Msg(value = "Click to save shared slots config", prefixed = false)
    fun guiSharedSaveLore(): Message

    @Msg(value = "<green>Shared slots configuration saved!", prefixed = false)
    fun guiSharedSaved(): Message

    @Msg(value = "<green>Shared Slots: On", prefixed = false)
    fun guiSharedEnabled(): Message

    @Msg(value = "<gray>Shared Slots: Off", prefixed = false)
    fun guiSharedDisabled(): Message

    @Msg(value = "Inventory slot <slot>", prefixed = false)
    fun guiSharedInvSlot(slot: String): Message

    @Msg(value = "Hotbar <slot>", prefixed = false)
    fun guiSharedHotbarSlot(slot: String): Message

    @Msg(value = "Shared (<mode>)", prefixed = false)
    fun guiSharedStatusShared(mode: String): Message

    @Msg(value = "Not Shared", prefixed = false)
    fun guiSharedStatusNotShared(): Message

    @Msg(value = "<yellow>Warning: You have unsaved changes to shared slots!", prefixed = false)
    fun guiSharedUnsavedClose(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiPlayersBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiPlayersBackLore(): Message

    @Msg(value = "Click to toggle", prefixed = false)
    fun guiPlayersLoreClickToToggle(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiPlayersPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiPlayersPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiPlayersPage(page: String, pages: String): Message

    @Msg(value = "<count> total players", prefixed = false)
    fun guiPlayersPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiPlayersNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiPlayersNextPageLore(page: String): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiPlayersClose(): Message

    @Msg(value = "<dark_aqua>Online Players", prefixed = false)
    fun guiPlayersTitleOnline(): Message

    @Msg(value = "<dark_aqua>All Players", prefixed = false)
    fun guiPlayersTitleAll(): Message

    @Msg(value = "<yellow>Showing Online", prefixed = false)
    fun guiPlayersShowingOnline(): Message

    @Msg(value = "<yellow>Showing All", prefixed = false)
    fun guiPlayersShowingAll(): Message

    @Msg(value = "Status: Online\n\n<yellow>Click to view inventory data", prefixed = false)
    fun guiPlayersEntryOnline(): Message

    @Msg(value = "Status: Offline\n\n<yellow>Click to view inventory data", prefixed = false)
    fun guiPlayersEntryOffline(): Message

    @Msg(value = "<aqua>World Assignment", prefixed = false)
    fun guiWorldsWorldAssignment(): Message

    @Msg(value = "Green = Assigned to this group\nYellow = Assigned to another group\nGray = Uses pattern/default\n\nClick a world to toggle assignment", prefixed = false)
    fun guiWorldsWorldAssignmentLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiWorldsBack(): Message

    @Msg(value = "Return to group editor", prefixed = false)
    fun guiWorldsBackLore(): Message

    @Msg(value = "<aqua>Previous Page", prefixed = false)
    fun guiWorldsPreviousPage(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiWorldsPage(page: String, pages: String): Message

    @Msg(value = "<count> worlds", prefixed = false)
    fun guiWorldsPageLore(count: String): Message

    @Msg(value = "<aqua>Next Page", prefixed = false)
    fun guiWorldsNextPage(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiWorldsClose(): Message

    @Msg(value = "<dark_aqua>Worlds: <group>", prefixed = false)
    fun guiWorldsTitle(group: String): Message

    @Msg(value = "Assigned to this group", prefixed = false)
    fun guiWorldsAssignedHere(): Message

    @Msg(value = "Matched by pattern (<group>)", prefixed = false)
    fun guiWorldsPatternMatch(group: String): Message

    @Msg(value = "Using default group", prefixed = false)
    fun guiWorldsDefault(): Message

    @Msg(value = "Assigned to: <group>", prefixed = false)
    fun guiWorldsAssignedTo(group: String): Message

    @Msg(value = "\nClick to remove from group", prefixed = false)
    fun guiWorldsClickRemove(): Message

    @Msg(value = "\nClick to add to group", prefixed = false)
    fun guiWorldsClickAdd(): Message

    @Msg(value = "<aqua>Removed '<world>' from group '<group>'", prefixed = false)
    fun guiWorldsRemoved(world: String, group: String): Message

    @Msg(value = "<green>Added '<world>' to group '<group>'", prefixed = false)
    fun guiWorldsAdded(world: String, group: String): Message

    @Msg(value = "<aqua>World Assignments", prefixed = false)
    fun guiWorldmgrWorldAssignments(): Message

    @Msg(value = "Click a world to cycle through groups\n\nGreen = Explicitly assigned\nYellow = Pattern match\nGray = Using default group", prefixed = false)
    fun guiWorldmgrWorldAssignmentsLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiWorldmgrBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiWorldmgrBackLore(): Message

    @Msg(value = "<aqua>Previous Page", prefixed = false)
    fun guiWorldmgrPreviousPage(): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiWorldmgrPage(page: String, pages: String): Message

    @Msg(value = "<count> worlds", prefixed = false)
    fun guiWorldmgrPageLore(count: String): Message

    @Msg(value = "<aqua>Next Page", prefixed = false)
    fun guiWorldmgrNextPage(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiWorldmgrClose(): Message

    @Msg(value = "<yellow>Set by Ashlar Worlds", prefixed = false)
    fun guiWorldmgrElsewhere(): Message

    @Msg(value = "Ashlar Worlds decides which worlds\nshare an inventory.\nChange it there: /ashworlds group", prefixed = false)
    fun guiWorldmgrElsewhereLore(): Message

    @Msg(value = "<yellow>Use groups.yml", prefixed = false)
    fun guiWorldmgrConfirmFile(): Message

    @Msg(value = "Ashlar Worlds is not running and\ninventories are held.\ngroups.yml decides from now on.", prefixed = false)
    fun guiWorldmgrConfirmFileLore(): Message

    @Msg(value = "<yellow>Keep the last groups of Ashlar Worlds", prefixed = false)
    fun guiWorldmgrConfirmLast(): Message

    @Msg(value = "Ashlar Worlds is not running and\ninventories are held.\nIts last groups are written into groups.yml,\nwhich decides from now on.", prefixed = false)
    fun guiWorldmgrConfirmLastLore(): Message

    @Msg(value = "Group: <group>", prefixed = false)
    fun guiWorldmgrLoreGroup(group: String): Message

    @Msg(value = "\nLeft-click: Cycle to next group\nRight-click: Remove assignment", prefixed = false)
    fun guiWorldmgrLoreLeftClickCycle(): Message

    @Msg(value = "<dark_aqua>World Management", prefixed = false)
    fun guiWorldmgrTitle(): Message

    @Msg(value = "Explicitly assigned", prefixed = false)
    fun guiWorldmgrExplicit(): Message

    @Msg(value = "Matched by pattern", prefixed = false)
    fun guiWorldmgrPattern(): Message

    @Msg(value = "<aqua>Removed assignment for '<world>'", prefixed = false)
    fun guiWorldmgrRemoved(world: String): Message

    @Msg(value = "<green>Assigned '<world>' to group '<group>'", prefixed = false)
    fun guiWorldmgrAssigned(world: String, group: String): Message

    @Msg(value = "<red>No Data", prefixed = false)
    fun guiViewNoData(): Message

    @Msg(value = "No inventory data found for this group", prefixed = false)
    fun guiViewNoDataLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiViewBack(): Message

    @Msg(value = "Return to player details", prefixed = false)
    fun guiViewBackLore(): Message

    @Msg(value = "<green>Experience", prefixed = false)
    fun guiViewExperience(): Message

    @Msg(value = "Level: <level>\nProgress: <progress>%", prefixed = false)
    fun guiViewExperienceLore(level: String, progress: String): Message

    @Msg(value = "<red>Health & Food", prefixed = false)
    fun guiViewHealthFood(): Message

    @Msg(value = "Health: <health>\nFood: <food>\nSaturation: <saturation>", prefixed = false)
    fun guiViewHealthFoodLore(health: String, food: String, saturation: String): Message

    @Msg(value = "<aqua>Gamemode: <gamemode>", prefixed = false)
    fun guiViewGamemode(gamemode: String): Message

    @Msg(value = "Click to cycle through modes", prefixed = false)
    fun guiViewGamemodeLore(): Message

    @Msg(value = "<dark_purple>View Ender Chest", prefixed = false)
    fun guiViewViewEnderChest(): Message

    @Msg(value = "Click to view ender chest", prefixed = false)
    fun guiViewViewEnderChestLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiViewClose(): Message

    @Msg(value = "<dark_aqua><player> - <group>", prefixed = false)
    fun guiViewTitle(player: String, group: String): Message

    @Msg(value = "<red>Group Not Found", prefixed = false)
    fun guiSettingsGroupNotFound(): Message

    @Msg(value = "<aqua>Group Settings", prefixed = false)
    fun guiSettingsGroupSettings(): Message

    @Msg(value = "Configure what data is saved\nand restored for this group.\n\nClick a setting to toggle it.", prefixed = false)
    fun guiSettingsGroupSettingsLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiSettingsClose(): Message

    @Msg(value = "\nStatus: <status>\nClick to toggle", prefixed = false)
    fun guiSettingsLoreStatusClickTo(status: String): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiSettingsBack(): Message

    @Msg(value = "Return to group editor", prefixed = false)
    fun guiSettingsBackLore(): Message

    @Msg(value = "<dark_aqua>Settings: <group>", prefixed = false)
    fun guiSettingsTitle(group: String): Message

    @Msg(value = "ENABLED", prefixed = false)
    fun guiSettingsEnabled(): Message

    @Msg(value = "DISABLED", prefixed = false)
    fun guiSettingsDisabled(): Message

    @Msg(value = "<aqua><setting> enabled", prefixed = false)
    fun guiSettingsTurnedOn(setting: String): Message

    @Msg(value = "<aqua><setting> disabled", prefixed = false)
    fun guiSettingsTurnedOff(setting: String): Message

    @Msg(value = "Save Health", prefixed = false)
    fun guiSettingsSaveHealth(): Message

    @Msg(value = "Save player health when switching", prefixed = false)
    fun guiSettingsSaveHealthLore(): Message

    @Msg(value = "Save Hunger", prefixed = false)
    fun guiSettingsSaveHunger(): Message

    @Msg(value = "Save food level when switching", prefixed = false)
    fun guiSettingsSaveHungerLore(): Message

    @Msg(value = "Save Saturation", prefixed = false)
    fun guiSettingsSaveSaturation(): Message

    @Msg(value = "Save saturation when switching", prefixed = false)
    fun guiSettingsSaveSaturationLore(): Message

    @Msg(value = "Save Exhaustion", prefixed = false)
    fun guiSettingsSaveExhaustion(): Message

    @Msg(value = "Save exhaustion when switching", prefixed = false)
    fun guiSettingsSaveExhaustionLore(): Message

    @Msg(value = "Save Experience", prefixed = false)
    fun guiSettingsSaveExperience(): Message

    @Msg(value = "Save XP level when switching", prefixed = false)
    fun guiSettingsSaveExperienceLore(): Message

    @Msg(value = "Save Potion Effects", prefixed = false)
    fun guiSettingsSavePotionEffects(): Message

    @Msg(value = "Save active effects when switching", prefixed = false)
    fun guiSettingsSavePotionEffectsLore(): Message

    @Msg(value = "Save Ender Chest", prefixed = false)
    fun guiSettingsSaveEnderChest(): Message

    @Msg(value = "Save ender chest contents", prefixed = false)
    fun guiSettingsSaveEnderChestLore(): Message

    @Msg(value = "Separate Gamemode Inventories", prefixed = false)
    fun guiSettingsSeparateGamemodeInventories(): Message

    @Msg(value = "Keep different inventories per gamemode", prefixed = false)
    fun guiSettingsSeparateGamemodeInventoriesLore(): Message

    @Msg(value = "Save Gamemode", prefixed = false)
    fun guiSettingsSaveGamemode(): Message

    @Msg(value = "Restore gamemode when returning", prefixed = false)
    fun guiSettingsSaveGamemodeLore(): Message

    @Msg(value = "Clear on Death", prefixed = false)
    fun guiSettingsClearOnDeath(): Message

    @Msg(value = "Clear inventory when player dies", prefixed = false)
    fun guiSettingsClearOnDeathLore(): Message

    @Msg(value = "Clear on Join", prefixed = false)
    fun guiSettingsClearOnJoin(): Message

    @Msg(value = "Clear inventory when entering group", prefixed = false)
    fun guiSettingsClearOnJoinLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiGroupsBack(): Message

    @Msg(value = "Return to main menu", prefixed = false)
    fun guiGroupsBackLore(): Message

    @Msg(value = "<green>Create Group", prefixed = false)
    fun guiGroupsCreateGroup(): Message

    @Msg(value = "Create a new inventory group\n\nUse command:\n/ashinv group create \\<name>", prefixed = false)
    fun guiGroupsCreateGroupLore(): Message

    @Msg(value = "<yellow>Previous Page", prefixed = false)
    fun guiGroupsPreviousPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiGroupsPreviousPageLore(page: String): Message

    @Msg(value = "<white>Page <page> of <pages>", prefixed = false)
    fun guiGroupsPage(page: String, pages: String): Message

    @Msg(value = "<count> total groups", prefixed = false)
    fun guiGroupsPageLore(count: String): Message

    @Msg(value = "<yellow>Next Page", prefixed = false)
    fun guiGroupsNextPage(): Message

    @Msg(value = "Go to page <page>", prefixed = false)
    fun guiGroupsNextPageLore(page: String): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiGroupsClose(): Message

    @Msg(value = "Worlds: <worlds>\nPatterns: <patterns>\nPriority: <priority>", prefixed = false)
    fun guiGroupsLoreWorldsPatternsPriority(worlds: String, patterns: String, priority: String): Message

    @Msg(value = "\nClick to edit this group", prefixed = false)
    fun guiGroupsLoreClickToEdit(): Message

    @Msg(value = "<dark_aqua>Inventory Groups", prefixed = false)
    fun guiGroupsTitle(): Message

    @Msg(value = "<light_purple>Default group", prefixed = false)
    fun guiGroupsDefault(): Message

    @Msg(value = "<red>Group Not Found", prefixed = false)
    fun guiGroupdetailGroupNotFound(): Message

    @Msg(value = "<yellow>Settings", prefixed = false)
    fun guiGroupdetailSettings(): Message

    @Msg(value = "Separate Gamemode Inventories: <separate>\nSave Ender Chest: <ender-chest>", prefixed = false)
    fun guiGroupdetailSettingsLore(separate: String, enderChest: String): Message

    @Msg(value = "<green>Worlds (<worlds>)", prefixed = false)
    fun guiGroupdetailWorlds(worlds: String): Message

    @Msg(value = "<aqua>Patterns (<patterns>)", prefixed = false)
    fun guiGroupdetailPatterns(patterns: String): Message

    @Msg(value = "<light_purple>Statistics", prefixed = false)
    fun guiGroupdetailStatistics(): Message

    @Msg(value = "Players with data in this group\nUse /ashinv debug for more info", prefixed = false)
    fun guiGroupdetailStatisticsLore(): Message

    @Msg(value = "<red>Back", prefixed = false)
    fun guiGroupdetailBack(): Message

    @Msg(value = "Return to group list", prefixed = false)
    fun guiGroupdetailBackLore(): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiGroupdetailClose(): Message

    @Msg(value = "Default Group", prefixed = false)
    fun guiGroupdetailDefault(): Message

    @Msg(value = "No explicit worlds", prefixed = false)
    fun guiGroupdetailNoWorlds(): Message

    @Msg(value = "- <value>", prefixed = false)
    fun guiGroupdetailEntry(value: String): Message

    @Msg(value = "... and <count> more", prefixed = false)
    fun guiGroupdetailMore(count: String): Message

    @Msg(value = "No patterns defined", prefixed = false)
    fun guiPatternsNoneDefinedLore(): Message

    @Msg(value = "<red>No Data", prefixed = false)
    fun guiEnderNoData(): Message

    @Msg(value = "No ender chest data found", prefixed = false)
    fun guiEnderNoDataLore(): Message

    @Msg(value = "<gray>Back", prefixed = false)
    fun guiEnderBack(): Message

    @Msg(value = "Return to inventory view", prefixed = false)
    fun guiEnderBackLore(): Message

    @Msg(value = "<light_purple>Ender Chest", prefixed = false)
    fun guiEnderEnderChest(): Message

    @Msg(value = "Group: <group>\nGamemode: <gamemode>", prefixed = false)
    fun guiEnderEnderChestLore(group: String, gamemode: String): Message

    @Msg(value = "<red>Close", prefixed = false)
    fun guiEnderClose(): Message

    @Msg(value = "<dark_aqua><player> - Ender Chest", prefixed = false)
    fun guiEnderTitle(player: String): Message

    // ---- language ------------------------------------------------------------------------

    @Msg(value = "not a language code (such as de or pt_br)", key = "language-not-a-code", prefixed = false)
    fun languageNotACode(): Message

    @Msg("<gray>Downloading the <white><code></white> messages...")
    fun languageDownloading(code: String): Message

    @Msg("<green>Saved <white><file></white>. To use it, set <white>language: \"<code>\"</white> in config.yml and run <white>/ashinv reload</white>.")
    fun languageSaved(file: String, code: String): Message

    @Msg("<green>Saved <white><file></white>. Run <white>/ashinv reload</white> to use it.")
    fun languageSavedCurrent(file: String): Message

    @Msg("<yellow>The file had been edited; your copy is kept as <white><backup></white>.")
    fun languageBackup(backup: String): Message

    @Msg("<gray><file> is already up to date.")
    fun languageUnchanged(file: String): Message

    @Msg("<yellow>Removed <white><file></white>, another file for the same language; <white><kept></white> holds it now.")
    fun languageDuplicateRemoved(file: String, kept: String): Message

    @Msg("<yellow>English is built in; there is nothing to download.")
    fun languageEnglish(): Message

    @Msg("<red>The <white><code></white> messages could not be downloaded: <error>")
    fun languageFailed(code: String, error: String): Message

    // ---- death ---------------------------------------------------------------------------

    @Msg("<red>Death recovery is disabled.")
    fun deathRecoveryDisabled(): Message

    @Msg("<gold><bold>Death History for <player></bold></gold> <gray>(<count> deaths)</gray>")
    fun deathHistoryHeader(player: String, count: String): Message

    @Msg("<gray><index>. <aqua><id></aqua> - <location> - <cause> - <relative-time>")
    fun deathHistoryEntry(index: String, id: String, location: String, cause: String, relativeTime: String): Message

    @Msg("<gray>Use <aqua><restore-usage></aqua> to restore a death inventory.")
    fun deathHistoryFooter(restoreUsage: String): Message

    @Msg("<red>Death record <aqua><death-id></aqua> not found.")
    fun deathRecordNotFound(deathId: String): Message

    @Msg("<gold><bold>Death Record for <player></bold></gold>")
    fun deathRecordDetailHeader(player: String): Message

    @Msg("<gray>ID: <white><id></white>")
    fun deathRecordDetailId(id: String): Message

    @Msg("<gray>Time: <white><time></white> (<relative-time>)")
    fun deathRecordDetailTime(time: String, relativeTime: String): Message

    @Msg("<gray>Location: <white><location></white>")
    fun deathRecordDetailLocation(location: String): Message

    @Msg("<gray>Cause: <white><cause></white>")
    fun deathRecordDetailCause(cause: String): Message

    @Msg("<gray>Items: <white><items></white>")
    fun deathRecordDetailItems(items: String): Message

    @Msg("<green>Restored death inventory <aqua><death-id></aqua> for <aqua><player></aqua>.")
    fun deathInventoryRestored(deathId: String, player: String): Message

    @Msg("<red>Failed to restore death inventory for <aqua><player></aqua>: <error>")
    fun deathRestoreFailed(player: String, error: String): Message

    // ---- import --------------------------------------------------------------------------

    @Msg(value = "<gray>Validating file: <aqua><file></aqua>...", prefixed = false)
    fun importValidating(file: String): Message

    @Msg(value = "<green>File is valid!", prefixed = false)
    fun importValidationSuccess(): Message

    @Msg(value = "<red>File validation failed.", prefixed = false)
    fun importValidationFailed(): Message

    @Msg(value = "<gray>Importing from <aqua><file></aqua>...", prefixed = false)
    fun importInProgress(file: String): Message

    @Msg(value = "<green>Import complete! Imported: <aqua><imported></aqua>, Skipped: <aqua><skipped></aqua>, Failed: <aqua><failed></aqua>", prefixed = false)
    fun importSuccess(imported: String, skipped: String, failed: String): Message

    @Msg(value = "<red>Import failed: <error>", prefixed = false)
    fun importFailed(error: String): Message

    @Msg(value = "<gray>Importing <aqua><player></aqua> from <aqua><file></aqua>...", prefixed = false)
    fun importPlayerInProgress(player: String, file: String): Message

    @Msg(value = "<green>Successfully imported <aqua><player></aqua> to group <aqua><group></aqua>.", prefixed = false)
    fun importPlayerSuccess(player: String, group: String): Message

    @Msg(value = "<yellow>Skipped <aqua><player></aqua> (data already exists, use --overwrite to replace).", prefixed = false)
    fun importPlayerSkipped(player: String): Message

    @Msg(value = "Usage: /ashinv import mapping \\<plugin>", prefixed = false)
    fun importMappingUsage(): Message

    @Msg(value = "Import data from other inventory plugins:\n\n  /ashinv import detect\n    Detect available import sources\n\n  /ashinv import preview \\<plugin>\n    Preview what will be imported (dry run)\n\n  /ashinv import \\<plugin> [--confirm]\n    Import data from a plugin\n    Use --confirm to skip confirmation prompt\n\n  /ashinv import mapping \\<plugin>\n    View or edit group mappings\n\n  /ashinv import report\n    View last import report\n\nSupported plugins: <sources>", prefixed = false)
    fun importHelp(sources: String): Message

    @Msg(value = "Available: <sources>", prefixed = false)
    fun importAvailable(sources: String): Message

    @Msg(value = "Unknown import source: <source>", prefixed = false)
    fun importUnknownSource(source: String): Message

    @Msg(value = "No importable data sources detected.\nChecked for: <sources>", prefixed = false)
    fun importDetectNone(sources: String): Message

    @Msg(value = "Detected import sources:\n", prefixed = false)
    fun importDetectHeader(): Message

    @Msg(value = "API available", prefixed = false)
    fun importDetectApi(): Message

    @Msg(value = "File-based only", prefixed = false)
    fun importDetectFiles(): Message

    @Msg(value = "  <name> (<id>)\n    Status: <status>\n    Players: <players>\n    Groups: <groups>", prefixed = false)
    fun importDetectSource(name: String, id: String, status: String, players: String, groups: String): Message

    @Msg(value = "    Warnings:", prefixed = false)
    fun importDetectWarnings(): Message

    @Msg(value = "      - <warning>", prefixed = false)
    fun importDetectWarning(warning: String): Message

    @Msg(value = "Use '/ashinv import preview \\<plugin>' to preview an import", prefixed = false)
    fun importDetectFooter(): Message

    @Msg(value = "Usage: /ashinv import preview \\<plugin>", prefixed = false)
    fun importPreviewUsage(): Message

    @Msg(value = "Import source '<source>' is not available (no data found)", prefixed = false)
    fun importSourceNoData(source: String): Message

    @Msg(value = "Import source '<source>' is not available", prefixed = false)
    fun importSourceUnavailable(source: String): Message

    @Msg(value = "Generating import preview for <source>...", prefixed = false)
    fun importPreviewGenerating(source: String): Message

    @Msg(value = "Failed to generate preview", prefixed = false)
    fun importPreviewFailed(): Message

    @Msg(value = "Import preview from <source>\nPlayers to import: <import>\nPlayers to skip: <skip>\nTotal players in source: <total>\n\nGroup mapping:", prefixed = false)
    fun importPreviewSummary(source: String, import: String, skip: String, total: String): Message

    @Msg(value = "  <source> -> <target>", prefixed = false)
    fun importPreviewMapping(source: String, target: String): Message

    @Msg(value = "\nTo import, run: /ashinv import <source> --confirm\nTo edit mappings: /ashinv import mapping <source>", prefixed = false)
    fun importPreviewNext(source: String): Message

    @Msg(value = "\nImport Preview:\n  Source: <source>\n  Players to import: <players>\n  Players to skip: <skipped>\n  Groups: <groups>\n", prefixed = false)
    fun importConfirmPreview(source: String, players: String, skipped: String, groups: String): Message

    @Msg(value = "Warnings:", prefixed = false)
    fun importWarningsHeader(): Message

    @Msg(value = "  - <text>", prefixed = false)
    fun importListEntry(text: String): Message

    @Msg(value = "Add --confirm to execute the import:\n  /ashinv import <source> --confirm", prefixed = false)
    fun importConfirmHint(source: String): Message

    @Msg(value = "Starting import from <source>...\nThis may take a while for large datasets.", prefixed = false)
    fun importStarting(source: String): Message

    @Msg(value = "\nImport Complete!\n  Players imported: <imported>\n  Players skipped: <skipped>\n  Players failed: <failed>\n  Duration: <duration>ms", prefixed = false)
    fun importComplete(imported: String, skipped: String, failed: String, duration: String): Message

    @Msg(value = "Errors (<count>):", prefixed = false)
    fun importErrorsHeader(count: String): Message

    @Msg(value = "  ... and <count> more errors", prefixed = false)
    fun importErrorsMore(count: String): Message

    @Msg(value = "Warnings (<count>):", prefixed = false)
    fun importWarningsCount(count: String): Message

    @Msg(value = "Use '/ashinv import report' for full details", prefixed = false)
    fun importReportHint(): Message

    @Msg(value = "Group Mappings for <source>:", prefixed = false)
    fun importMappingHeader(source: String): Message

    @Msg(value = "Source Group -> Target Group", prefixed = false)
    fun importMappingColumns(): Message

    @Msg(value = "  <group><worlds> -> <target>", prefixed = false)
    fun importMappingEntry(group: String, worlds: String, target: String): Message

    @Msg(value = "\nEdit mappings in: plugins/Ashlar-Inventories/import-mapping.yml\n\nExample mapping file:\n  source: <source>\n  mappings:", prefixed = false)
    fun importMappingFile(source: String): Message

    @Msg(value = "    <group>: <group>", prefixed = false)
    fun importMappingFileEntry(group: String): Message

    @Msg(value = "  options:\n    overwriteExisting: false\n    importBalances: true", prefixed = false)
    fun importMappingFileOptions(): Message

    @Msg(value = "Default mapping file created.", prefixed = false)
    fun importMappingCreated(): Message

    @Msg(value = "No import has been run yet.", prefixed = false)
    fun importReportNone(): Message

    @Msg(value = "Import report\nSource: <source>\nResult: <result>\nPlayers imported: <imported>\nPlayers skipped: <skipped>\nPlayers failed: <failed>\nGroups processed: <groups>\nDuration: <duration>ms", prefixed = false)
    fun importReportSummary(
        source: String, result: String, imported: String, skipped: String, failed: String, groups: String, duration: String
    ): Message

    @Msg(value = "complete", prefixed = false)
    fun importReportSuccess(): Message

    @Msg(value = "not complete, see the errors", prefixed = false)
    fun importReportIncomplete(): Message

    // ---- template ------------------------------------------------------------------------

    @Msg(value = "<gold><bold>Inventory Templates</bold></gold>", prefixed = false)
    fun templateListHeader(): Message

    @Msg(value = "<gray>No templates available.", prefixed = false)
    fun templateListEmpty(): Message

    @Msg(value = "<gray>• <aqua><name></aqua> <gray>(<display>) - by <creator> on <created></gray>", prefixed = false)
    fun templateListEntry(name: String, display: String, creator: String, created: String): Message

    @Msg("<red>Template <aqua><name></aqua> not found.")
    fun templateNotFound(name: String): Message

    @Msg("<red>Template <aqua><name></aqua> already exists.")
    fun templateAlreadyExists(name: String): Message

    @Msg("<green>Template <aqua><name></aqua> created from <aqua><player></aqua>'s inventory.")
    fun templateCreated(name: String, player: String): Message

    @Msg("<red>Failed to create template: <error>")
    fun templateCreateFailed(error: String): Message

    @Msg("<green>Template <aqua><name></aqua> applied to <aqua><player></aqua>.")
    fun templateApplied(name: String, player: String): Message

    @Msg("<gray>Template <aqua><name></aqua> has been applied to your inventory.")
    fun templateAppliedTarget(name: String): Message

    @Msg("<red>Failed to apply template <aqua><name></aqua>.")
    fun templateApplyFailed(name: String): Message

    @Msg("<green>Template <aqua><name></aqua> deleted.")
    fun templateDeleted(name: String): Message

    @Msg("<red>Failed to delete template <aqua><name></aqua>.")
    fun templateDeleteFailed(name: String): Message

    @Msg(value = "<gold><bold>Template: <name></bold></gold>", prefixed = false)
    fun templateViewHeader(name: String): Message

    @Msg(value = "<gray>Display Name: <white><value></white>", prefixed = false)
    fun templateViewDisplay(value: String): Message

    @Msg(value = "<gray>Description: <white><value></white>", prefixed = false)
    fun templateViewDescription(value: String): Message

    @Msg(value = "<gray>Created By: <white><value></white>", prefixed = false)
    fun templateViewCreator(value: String): Message

    @Msg(value = "<gray>Created: <white><value></white>", prefixed = false)
    fun templateViewCreated(value: String): Message

    @Msg(value = "<gray>Items: <white><count></white>", prefixed = false)
    fun templateViewItems(count: String): Message

    @Msg(value = "<gray>Level: <white><level></white>", prefixed = false)
    fun templateViewLevel(level: String): Message

    @Msg(value = "<gray>Effects: <white><count></white>", prefixed = false)
    fun templateViewEffects(count: String): Message

    @Msg(value = "<gray>Use the GUI to view template contents.", prefixed = false)
    fun templateViewGuiHint(): Message

    // ---- restriction ---------------------------------------------------------------------

    @Msg(value = "<gold><bold>Restrictions for <group></bold></gold>", prefixed = false)
    fun restrictionListHeader(group: String): Message

    @Msg(value = "<gray>Mode: <white><mode></white>", prefixed = false)
    fun restrictionListMode(mode: String): Message

    @Msg(value = "<gray>On Violation: <white><action></white>", prefixed = false)
    fun restrictionListAction(action: String): Message

    @Msg(value = "<gray>No patterns configured.", prefixed = false)
    fun restrictionListEmpty(): Message

    @Msg(value = "<gray>Patterns:", prefixed = false)
    fun restrictionListPatternsHeader(): Message

    @Msg(value = "<gray>  • <aqua><pattern></aqua><status>", prefixed = false)
    fun restrictionListPatternEntry(pattern: String, status: String): Message

    @Msg(value = "<gray>Strip on Exit:", prefixed = false)
    fun restrictionListStripHeader(): Message

    @Msg("<green>Pattern <aqua><pattern></aqua> added to <mode> for group <aqua><group></aqua>.")
    fun restrictionAdded(pattern: String, mode: String, group: String): Message

    @Msg("<green>Pattern <aqua><pattern></aqua> removed from group <aqua><group></aqua>.")
    fun restrictionPatternRemoved(pattern: String, group: String): Message

    @Msg("<red>Pattern <aqua><pattern></aqua> not found.")
    fun restrictionNotFound(pattern: String): Message

    @Msg("<green>Restriction mode set to <aqua><mode></aqua> for group <aqua><group></aqua>.")
    fun restrictionModeSet(mode: String, group: String): Message

    @Msg("<red>Restriction mode is NONE. Set a mode first with /ashinv restrict \\<group> mode <blacklist|whitelist>.")
    fun restrictionModeNone(): Message

    @Msg("<red>You cannot enter this area with restricted items: <items>")
    fun restrictionBlocked(items: String): Message

    @Msg("<yellow>The following items were removed due to restrictions: <items>")
    fun restrictionRemoved(items: String): Message

    // ---- expiration ----------------------------------------------------------------------

    @Msg(value = "<gold><bold>Data Expiration</bold></gold>", prefixed = false)
    fun expirationStatusHeader(): Message

    @Msg(value = "<gray>Status: <white><enabled></white>", prefixed = false)
    fun expirationStatusEnabled(enabled: String): Message

    @Msg(value = "<gray>Inactive for: <white><days></white> days", prefixed = false)
    fun expirationStatusDays(days: String): Message

    @Msg(value = "<gray>Exempt permission: <white><permission></white>", prefixed = false)
    fun expirationStatusPermission(permission: String): Message

    @Msg(value = "<gray>Backup before deleting: <white><backup></white>", prefixed = false)
    fun expirationStatusBackup(backup: String): Message

    @Msg(value = "<gray>Schedule: <white><schedule></white>", prefixed = false)
    fun expirationStatusSchedule(schedule: String): Message

    @Msg(value = "<gray>Excluded players: <white><count></white>", prefixed = false)
    fun expirationStatusExcluded(count: String): Message

    @Msg(value = "<gray>Next run: <white><time></white>", prefixed = false)
    fun expirationStatusNextRun(time: String): Message

    @Msg("<gray>Looking for inactive players...")
    fun expirationPreviewScanning(): Message

    @Msg("<green>No player data has expired.")
    fun expirationPreviewNone(): Message

    @Msg(value = "<gold><bold><count> player(s) inactive for <days>+ days</bold></gold>", prefixed = false)
    fun expirationPreviewHeader(count: String, days: String): Message

    @Msg(value = "<gray>• <aqua><name></aqua> <dark_gray>(<uuid>)</dark_gray> <gray>- <days> days, <groups> group(s)", prefixed = false)
    fun expirationPreviewEntry(name: String, uuid: String, days: String, groups: String): Message

    @Msg(value = "<gray>... and <count> more", prefixed = false)
    fun expirationPreviewMore(count: String): Message

    @Msg(value = "<yellow><players> player(s), <entries> group record(s) would be deleted.", prefixed = false)
    fun expirationPreviewSummary(players: String, entries: String): Message

    @Msg("<yellow>This deletes <players> player(s), <entries> group record(s). Run <aqua>/ashinv expiration run --confirm</aqua> to delete, or <aqua>--dry-run</aqua> to test.")
    fun expirationRunConfirm(players: String, entries: String): Message

    @Msg(value = "<yellow>Deleting expired player data...", prefixed = false)
    fun expirationRunStart(): Message

    @Msg(value = "<gray>Dry run: nothing will be deleted...", prefixed = false)
    fun expirationRunDryrunStart(): Message

    @Msg(value = "<green>Deleted the data of <players> player(s), <entries> group record(s) in <duration>.", prefixed = false)
    fun expirationRunComplete(players: String, entries: String, duration: String): Message

    @Msg(value = "<green>Dry run finished: <players> player(s), <entries> group record(s) would be deleted (<duration>).", prefixed = false)
    fun expirationRunDryrunComplete(players: String, entries: String, duration: String): Message

    @Msg("<gray>Backup made first: <aqua><name></aqua>")
    fun expirationRunBackup(name: String): Message

    @Msg("<red>The cleanup failed with <count> error(s):")
    fun expirationRunErrors(count: String): Message

    @Msg(value = "<red>  • <error>", prefixed = false)
    fun expirationRunErrorEntry(error: String): Message

    @Msg("<green><aqua><player></aqua>'s data will never expire.")
    fun expirationExcluded(player: String): Message

    @Msg("<yellow><aqua><player></aqua> is already excluded from expiration.")
    fun expirationAlreadyExcluded(player: String): Message

    @Msg("<green><aqua><player></aqua>'s data can expire again.")
    fun expirationUnexcluded(player: String): Message

    @Msg("<yellow><aqua><player></aqua> is not excluded from expiration.")
    fun expirationNotExcluded(player: String): Message

    @Msg("<gray>No players are excluded from expiration.")
    fun expirationExcludedNone(): Message

    @Msg(value = "<gold><bold>Excluded from expiration (<count>)</bold></gold>", prefixed = false)
    fun expirationExcludedHeader(count: String): Message

    @Msg(value = "<gray>• <aqua><name></aqua> <dark_gray>(<uuid>)</dark_gray>", prefixed = false)
    fun expirationExcludedEntry(name: String, uuid: String): Message

    // ---- tempgroup -----------------------------------------------------------------------

    @Msg("<yellow>You are in the temporary group <aqua><group></aqua> for <aqua><duration></aqua>.")
    fun tempgroupAssigned(group: String, duration: String): Message

    @Msg("<yellow>Your time in <aqua><group></aqua> was extended: <aqua><duration></aqua> left.")
    fun tempgroupExtended(group: String, duration: String): Message

    @Msg("<yellow>Your time in the temporary group <aqua><group></aqua> has ended.")
    fun tempgroupRemoved(group: String): Message

    @Msg("<red>Invalid duration <aqua><input></aqua>. Use for example 30m, 2h or 1d.")
    fun tempgroupInvalidDuration(input: String): Message

    @Msg("<green>Put <aqua><player></aqua> in <aqua><group></aqua> for <aqua><duration></aqua>.")
    fun tempgroupAssignSuccess(player: String, group: String, duration: String): Message

    @Msg("<red>Could not assign the temporary group: <error>")
    fun tempgroupAssignFailed(error: String): Message

    @Msg("<red><aqua><player></aqua> is not in a temporary group.")
    fun tempgroupNotAssigned(player: String): Message

    @Msg("<green>Took <aqua><player></aqua> out of the temporary group <aqua><group></aqua>.")
    fun tempgroupRemoveSuccess(player: String, group: String): Message

    @Msg("<red>Could not take <aqua><player></aqua> out of their temporary group.")
    fun tempgroupRemoveFailed(player: String): Message

    @Msg("<gray>No players are in a temporary group.")
    fun tempgroupListEmpty(): Message

    @Msg(value = "<gold><bold>Temporary groups (<count>)</bold></gold>", prefixed = false)
    fun tempgroupListHeader(count: String): Message

    @Msg(value = "<gray>• <aqua><player></aqua> <gray>in <aqua><group></aqua> <gray>- <remaining> left", prefixed = false)
    fun tempgroupListEntry(player: String, group: String, remaining: String): Message

    @Msg("<green>Extended <aqua><player></aqua>'s temporary group by <aqua><extension></aqua>: <aqua><remaining></aqua> left.")
    fun tempgroupExtendSuccess(player: String, extension: String, remaining: String): Message

    @Msg("<red>Could not extend the temporary group: <error>")
    fun tempgroupExtendFailed(error: String): Message

    @Msg(value = "<gold><bold>Temporary group of <player></bold></gold>", prefixed = false)
    fun tempgroupInfoHeader(player: String): Message

    @Msg(value = "<gray>Group: <aqua><group></aqua>", prefixed = false)
    fun tempgroupInfoGroup(group: String): Message

    @Msg(value = "<gray>Returns to: <aqua><group></aqua>", prefixed = false)
    fun tempgroupInfoOriginal(group: String): Message

    @Msg(value = "<gray>Time left: <white><time></white>", prefixed = false)
    fun tempgroupInfoRemaining(time: String): Message

    @Msg(value = "<gray>Assigned by: <white><by></white>", prefixed = false)
    fun tempgroupInfoAssignedBy(by: String): Message

    @Msg(value = "<gray>Assigned at: <white><time></white>", prefixed = false)
    fun tempgroupInfoAssignedAt(time: String): Message

    @Msg(value = "<gray>Ends at: <white><time></white>", prefixed = false)
    fun tempgroupInfoExpiresAt(time: String): Message

    @Msg(value = "<gray>Reason: <white><reason></white>", prefixed = false)
    fun tempgroupInfoReason(reason: String): Message

    // ---- report --------------------------------------------------------------------------

    @Msg("<gold>This error report would be sent to the Ashlar Inventories author:")
    fun reportHeader(): Message

    @Msg(value = "<gray><plugin> <version> on <platform>, Minecraft <minecraft>, Java <java>", prefixed = false)
    fun reportSummary(plugin: String, version: String, platform: String, minecraft: String, java: String): Message

    @Msg(value = "<gray>Error: <white><error></white> (<lines> lines)", prefixed = false)
    fun reportError(error: String, lines: String): Message

    @Msg(value = "<gray>config.yml: <white><lines></white> lines, with passwords, addresses and links stripped", prefixed = false)
    fun reportConfig(lines: String): Message

    @Msg(value = "<gray>Your notes: <white><notes>", prefixed = false)
    fun reportNotes(notes: String): Message

    @Msg(value = "<gray>Every line that would be sent is in <white><file></white>.", prefixed = false)
    fun reportFile(file: String): Message

    @Msg("<yellow>Run <white>/ashinv report confirm</white> within 5 minutes to send it. Nothing is sent otherwise.")
    fun reportConfirm(): Message

    @Msg("<red>No report is waiting; run <white>/ashinv report [notes]</white> first.")
    fun reportNothingPending(): Message

    @Msg("<gray>Sending the report...")
    fun reportSending(): Message

    @Msg("<green>Report sent: <white><url></white> (kept 30 days; anyone with the link can read it).")
    fun reportSent(url: String): Message

    @Msg("<red>Too many reports are being sent right now; try again in <seconds> seconds.")
    fun reportRateLimited(seconds: String): Message

    @Msg("<red>The report could not be sent: <error>")
    fun reportFailed(error: String): Message

    // ---- help ----------------------------------------------------------------------------

    // ---- description ---------------------------------------------------------------------

    @Msg(value = "View and search audit logs", prefixed = false)
    fun descriptionAudit(): Message

    @Msg(value = "Manage backups", prefixed = false)
    fun descriptionBackup(): Message

    @Msg(value = "Manage per-group economy balances", prefixed = false)
    fun descriptionBalance(): Message

    @Msg(value = "Perform bulk operations on inventories", prefixed = false)
    fun descriptionBulk(): Message

    @Msg(value = "Manage inventory cache", prefixed = false)
    fun descriptionCache(): Message

    @Msg(value = "Show the recent Ashlar Inventories releases", prefixed = false)
    fun descriptionChangelog(): Message

    @Msg(value = "View conditions for a group", prefixed = false)
    fun descriptionConditions(): Message

    @Msg(value = "Convert between storage types", prefixed = false)
    fun descriptionConvert(): Message

    @Msg(value = "View and restore death inventories", prefixed = false)
    fun descriptionDeaths(): Message

    @Msg(value = "Debug information", prefixed = false)
    fun descriptionDebug(): Message

    @Msg(value = "Manage player data expiration", prefixed = false)
    fun descriptionExpiration(): Message

    @Msg(value = "Export player inventory data to JSON", prefixed = false)
    fun descriptionExport(): Message

    @Msg(value = "Manage inventory groups", prefixed = false)
    fun descriptionGroup(): Message

    @Msg(value = "Open admin menu", prefixed = false)
    fun descriptionGui(): Message

    @Msg(value = "View inventory version history", prefixed = false)
    fun descriptionHistory(): Message

    @Msg(value = "Import data from other inventory plugins", prefixed = false)
    fun descriptionImport(): Message

    @Msg(value = "Import player inventory data from JSON", prefixed = false)
    fun descriptionImportjson(): Message

    @Msg(value = "Show, check or convert the item format of stored inventories", prefixed = false)
    fun descriptionItemformat(): Message

    @Msg(value = "Download a translation of the messages", prefixed = false)
    fun descriptionLanguage(): Message

    @Msg(value = "Force load inventory", prefixed = false)
    fun descriptionLoad(): Message

    @Msg(value = "Lock a player's inventory", prefixed = false)
    fun descriptionLock(): Message

    @Msg(value = "Merge inventories between groups", prefixed = false)
    fun descriptionMerge(): Message

    @Msg(value = "Look at your inventories in other groups, or restore your last death", prefixed = false)
    fun descriptionMine(): Message

    @Msg(value = "Manage group patterns", prefixed = false)
    fun descriptionPattern(): Message

    @Msg(value = "Reload configuration files", prefixed = false)
    fun descriptionReload(): Message

    @Msg(value = "Send the last error to the Ashlar Inventories author (you see it first)", prefixed = false)
    fun descriptionReport(): Message

    @Msg(value = "Reset your inventory to the group template", prefixed = false)
    fun descriptionReset(): Message

    @Msg(value = "Restore inventory from a version", prefixed = false)
    fun descriptionRestore(): Message

    @Msg(value = "Manage item restrictions for groups", prefixed = false)
    fun descriptionRestrict(): Message

    @Msg(value = "Go back to your last location in another group", prefixed = false)
    fun descriptionReturn(): Message

    @Msg(value = "Force save inventory", prefixed = false)
    fun descriptionSave(): Message

    @Msg(value = "Create a manual inventory snapshot", prefixed = false)
    fun descriptionSnapshot(): Message

    @Msg(value = "View plugin statistics", prefixed = false)
    fun descriptionStats(): Message

    @Msg(value = "Show whether storage can be reached and what waits for it", prefixed = false)
    fun descriptionStatus(): Message

    @Msg(value = "Network synchronization commands", prefixed = false)
    fun descriptionSync(): Message

    @Msg(value = "Manage temporary group assignments", prefixed = false)
    fun descriptionTempgroup(): Message

    @Msg(value = "Manage inventory templates", prefixed = false)
    fun descriptionTemplate(): Message

    @Msg(value = "Unlock a player's inventory", prefixed = false)
    fun descriptionUnlock(): Message

    @Msg(value = "View and claim confiscated items", prefixed = false)
    fun descriptionVault(): Message

    @Msg(value = "Show your current inventory group and why", prefixed = false)
    fun descriptionWhoami(): Message

    @Msg(value = "Manage world assignments", prefixed = false)
    fun descriptionWorld(): Message

    // ---- usage ---------------------------------------------------------------------------

    @Msg(value = "/ashinv audit <player|search|export|stats> [args...]", prefixed = false)
    fun usageAudit(): Message

    @Msg(value = "/ashinv backup <create|restore|list|delete> [name/id]", prefixed = false)
    fun usageBackup(): Message

    @Msg(value = "/ashinv backup delete \\<id>", prefixed = false)
    fun usageBackupDelete(): Message

    @Msg(value = "/ashinv backup restore \\<id> [confirm]", prefixed = false)
    fun usageBackupRestore(): Message

    @Msg(value = "/ashinv balance \\<player> [group] | set \\<group> \\<amount> | transfer \\<from> \\<to> \\<amount>", prefixed = false)
    fun usageBalance(): Message

    @Msg(value = "/ashinv bulk <clear|apply-template|reset-stats|export> \\<group> [args...]", prefixed = false)
    fun usageBulk(): Message

    @Msg(value = "/ashinv cache <stats|clear> [player]", prefixed = false)
    fun usageCache(): Message

    @Msg(value = "/ashinv changelog", prefixed = false)
    fun usageChangelog(): Message

    @Msg(value = "/ashinv conditions \\<group>", prefixed = false)
    fun usageConditions(): Message

    @Msg(value = "/ashinv convert \\<from> \\<to>", prefixed = false)
    fun usageConvert(): Message

    @Msg(value = "/ashinv convert \\<from> \\<to> (types: <types>)", prefixed = false)
    fun usageConvertTypes(types: String): Message

    @Msg(value = "/ashinv deaths \\<player> [restore|view] [death-id]", prefixed = false)
    fun usageDeaths(): Message

    @Msg(value = "/ashinv deaths <player> restore \\<death-id>", prefixed = false)
    fun usageDeathsRestore(player: String): Message

    @Msg(value = "/ashinv deaths <player> view \\<death-id>", prefixed = false)
    fun usageDeathsView(player: String): Message

    @Msg(value = "/ashinv debug [info|player|storage]", prefixed = false)
    fun usageDebug(): Message

    @Msg(value = "/ashinv expiration <status|preview|run|exclude>", prefixed = false)
    fun usageExpiration(): Message

    @Msg(value = "/ashinv expiration exclude \\<player>", prefixed = false)
    fun usageExpirationExclude(): Message

    @Msg(value = "/ashinv expiration unexclude \\<player>", prefixed = false)
    fun usageExpirationUnexclude(): Message

    @Msg(value = "/ashinv export <player|all|list> [group] [file]", prefixed = false)
    fun usageExport(): Message

    @Msg(value = "/ashinv export all \\<group> [file]", prefixed = false)
    fun usageExportAll(): Message

    @Msg(value = "/ashinv group <create|delete|list|info|confirm> [name]", prefixed = false)
    fun usageGroup(): Message

    @Msg(value = "/ashinv group create \\<name>", prefixed = false)
    fun usageGroupCreate(): Message

    @Msg(value = "/ashinv group delete \\<name>", prefixed = false)
    fun usageGroupDelete(): Message

    @Msg(value = "/ashinv group info \\<name>", prefixed = false)
    fun usageGroupInfo(): Message

    @Msg(value = "/ashinv gui [compare|templates|groups|bulk|search|lookup|editor|versions|deaths]", prefixed = false)
    fun usageGui(): Message

    @Msg(value = "/ashinv history \\<player> [group]", prefixed = false)
    fun usageHistory(): Message

    @Msg(value = "/ashinv import detect | preview \\<plugin> | \\<plugin> [--confirm] | mapping \\<plugin> | report", prefixed = false)
    fun usageImport(): Message

    @Msg(value = "/ashinv importjson <player|validate|bulk> \\<file> [group] [--overwrite]", prefixed = false)
    fun usageImportjson(): Message

    @Msg(value = "/ashinv importjson bulk \\<file> [group] [--overwrite]", prefixed = false)
    fun usageImportjsonBulk(): Message

    @Msg(value = "/ashinv importjson \\<player> \\<file> [group] [--overwrite]", prefixed = false)
    fun usageImportjsonPlayer(): Message

    @Msg(value = "/ashinv importjson validate \\<file>", prefixed = false)
    fun usageImportjsonValidate(): Message

    @Msg(value = "/ashinv itemformat [status|verify|migrate [<formats>]]", prefixed = false)
    fun usageItemformat(formats: String): Message

    @Msg(value = "/ashinv language download \\<code>", prefixed = false)
    fun usageLanguage(): Message

    @Msg(value = "/ashinv load \\<player> [group]", prefixed = false)
    fun usageLoad(): Message

    @Msg(value = "/ashinv lock <player|list|status> [reason] [duration]", prefixed = false)
    fun usageLock(): Message

    @Msg(value = "/ashinv lock status \\<player>", prefixed = false)
    fun usageLockStatus(): Message

    @Msg(value = "/ashinv merge \\<player> \\<source-group> \\<target-group> [strategy] [--preview]", prefixed = false)
    fun usageMerge(): Message

    @Msg(value = "/ashinv mine <view \\<group>|death>", prefixed = false)
    fun usageMine(): Message

    @Msg(value = "/ashinv pattern <add|remove|list> \\<group> [pattern]", prefixed = false)
    fun usagePattern(): Message

    @Msg(value = "/ashinv pattern add \\<group> \\<pattern>", prefixed = false)
    fun usagePatternAdd(): Message

    @Msg(value = "/ashinv pattern remove \\<group> \\<pattern>", prefixed = false)
    fun usagePatternRemove(): Message

    @Msg(value = "/ashinv reload", prefixed = false)
    fun usageReload(): Message

    @Msg(value = "/ashinv report [notes] | confirm", prefixed = false)
    fun usageReport(): Message

    @Msg(value = "/ashinv reset [group]", prefixed = false)
    fun usageReset(): Message

    @Msg(value = "/ashinv restore \\<player> \\<version-id>", prefixed = false)
    fun usageRestore(): Message

    @Msg(value = "/ashinv restrict \\<group> <add|remove|list|mode|test|strip> [args...]", prefixed = false)
    fun usageRestrict(): Message

    @Msg(value = "/ashinv restrict \\<group> add \\<pattern>", prefixed = false)
    fun usageRestrictAdd(): Message

    @Msg(value = "/ashinv restrict \\<group> mode <blacklist|whitelist|none>", prefixed = false)
    fun usageRestrictMode(): Message

    @Msg(value = "/ashinv restrict \\<group> remove \\<pattern>", prefixed = false)
    fun usageRestrictRemove(): Message

    @Msg(value = "/ashinv restrict \\<group> strip <add|remove> \\<pattern>", prefixed = false)
    fun usageRestrictStrip(): Message

    @Msg(value = "/ashinv return [group]", prefixed = false)
    fun usageReturn(): Message

    @Msg(value = "/ashinv save [player]", prefixed = false)
    fun usageSave(): Message

    @Msg(value = "/ashinv snapshot \\<player> [reason]", prefixed = false)
    fun usageSnapshot(): Message

    @Msg(value = "/ashinv stats [cache|storage|performance]", prefixed = false)
    fun usageStats(): Message

    @Msg(value = "/ashinv status", prefixed = false)
    fun usageStatus(): Message

    @Msg(value = "/ashinv sync <status|servers|locks|lock|unlock|invalidate|stats>", prefixed = false)
    fun usageSync(): Message

    @Msg(value = "/ashinv tempgroup <assign|remove|list|extend>", prefixed = false)
    fun usageTempgroup(): Message

    @Msg(value = "/ashinv tempgroup assign \\<player> \\<group> \\<duration>", prefixed = false)
    fun usageTempgroupAssign(): Message

    @Msg(value = "/ashinv tempgroup extend \\<player> \\<duration>", prefixed = false)
    fun usageTempgroupExtend(): Message

    @Msg(value = "/ashinv tempgroup info \\<player>", prefixed = false)
    fun usageTempgroupInfo(): Message

    @Msg(value = "/ashinv tempgroup remove \\<player>", prefixed = false)
    fun usageTempgroupRemove(): Message

    @Msg(value = "/ashinv template <list|view|create|apply|delete|edit|reload> [args...]", prefixed = false)
    fun usageTemplate(): Message

    @Msg(value = "/ashinv template apply \\<name> \\<player>", prefixed = false)
    fun usageTemplateApply(): Message

    @Msg(value = "/ashinv template create \\<name> [from-player]", prefixed = false)
    fun usageTemplateCreate(): Message

    @Msg(value = "/ashinv template delete \\<name>", prefixed = false)
    fun usageTemplateDelete(): Message

    @Msg(value = "/ashinv template edit \\<name>", prefixed = false)
    fun usageTemplateEdit(): Message

    @Msg(value = "/ashinv template view \\<name>", prefixed = false)
    fun usageTemplateView(): Message

    @Msg(value = "/ashinv unlock \\<player>", prefixed = false)
    fun usageUnlock(): Message

    @Msg(value = "/ashinv vault [player|claim]", prefixed = false)
    fun usageVault(): Message

    @Msg(value = "/ashinv whoami", prefixed = false)
    fun usageWhoami(): Message

    @Msg(value = "/ashinv world <assign|unassign|list> [world] [group]", prefixed = false)
    fun usageWorld(): Message

    @Msg(value = "/ashinv world assign \\<world> \\<group>", prefixed = false)
    fun usageWorldAssign(): Message

    @Msg(value = "/ashinv world unassign \\<world>", prefixed = false)
    fun usageWorldUnassign(): Message

    // ---- bulk ----------------------------------------------------------------------------

    @Msg(value = "<gold>Bulk Operations:\n<yellow>  /ashinv bulk clear \\<group> [--confirm]\n<yellow>  /ashinv bulk apply-template \\<group> \\<template> [--confirm]\n<yellow>  /ashinv bulk reset-stats \\<group> [--confirm]\n<yellow>  /ashinv bulk export \\<group> \\<file>\n<yellow>  /ashinv bulk status\n<yellow>  /ashinv bulk cancel \\<operation-id>", prefixed = false)
    fun bulkUsage(): Message

    @Msg(value = "<red>Unknown bulk operation: <operation>", prefixed = false)
    fun bulkUnknownOperation(operation: String): Message

    @Msg(value = "<gray>Progress: <processed>/<total> (<percent>%)", prefixed = false)
    fun bulkProgress(processed: String, total: String, percent: String): Message

    @Msg(value = "<gray>  Processed: <players> players\n<green>  Success: <success>\n<red>  Failed: <failed>\n<gray>  Duration: <duration>ms", prefixed = false)
    fun bulkResult(players: String, success: String, failed: String, duration: String): Message

    @Msg(value = "<red>Group '<group>' not found.", prefixed = false)
    fun bulkGroupNotFound(group: String): Message

    @Msg(value = "<red>Usage: /ashinv bulk clear \\<group> [--confirm]", prefixed = false)
    fun bulkClearUsage(): Message

    @Msg(value = "\n<red>WARNING: This will delete ALL inventory data for group '<group>'!\n<yellow>Run '/ashinv bulk clear <group> --confirm' to proceed.\n<red>This cannot be undone!\n", prefixed = false)
    fun bulkClearConfirm(group: String): Message

    @Msg(value = "<yellow>Starting bulk clear operation for group '<group>'...", prefixed = false)
    fun bulkClearStarting(group: String): Message

    @Msg(value = "<green>Bulk clear completed!", prefixed = false)
    fun bulkClearCompleted(): Message

    @Msg(value = "<red>Bulk clear failed: <error>", prefixed = false)
    fun bulkClearFailed(error: String): Message

    @Msg(value = "<yellow>Bulk clear was cancelled.", prefixed = false)
    fun bulkClearCancelled(): Message

    @Msg(value = "<red>Usage: /ashinv bulk apply-template \\<group> \\<template> [--confirm]", prefixed = false)
    fun bulkTemplateUsage(): Message

    @Msg(value = "<red>Template '<template>' not found.", prefixed = false)
    fun bulkTemplateNotFound(template: String): Message

    @Msg(value = "\n<red>WARNING: This will apply template '<template>' to ALL players in group '<group>'!\n<yellow>Run '/ashinv bulk apply-template <group> <template> --confirm' to proceed.\n", prefixed = false)
    fun bulkTemplateConfirm(template: String, group: String): Message

    @Msg(value = "<yellow>Starting bulk template application for group '<group>'...", prefixed = false)
    fun bulkTemplateStarting(group: String): Message

    @Msg(value = "<green>Bulk template application completed!", prefixed = false)
    fun bulkTemplateCompleted(): Message

    @Msg(value = "<red>Bulk template application failed: <error>", prefixed = false)
    fun bulkTemplateFailed(error: String): Message

    @Msg(value = "<yellow>Bulk template application was cancelled.", prefixed = false)
    fun bulkTemplateCancelled(): Message

    @Msg(value = "<red>Usage: /ashinv bulk reset-stats \\<group> [--confirm]", prefixed = false)
    fun bulkStatsUsage(): Message

    @Msg(value = "\n<red>WARNING: This will reset health, hunger, XP for ALL players in group '<group>'!\n<yellow>Run '/ashinv bulk reset-stats <group> --confirm' to proceed.\n", prefixed = false)
    fun bulkStatsConfirm(group: String): Message

    @Msg(value = "<yellow>Starting bulk stats reset for group '<group>'...", prefixed = false)
    fun bulkStatsStarting(group: String): Message

    @Msg(value = "<green>Bulk stats reset completed!", prefixed = false)
    fun bulkStatsCompleted(): Message

    @Msg(value = "<red>Bulk stats reset failed: <error>", prefixed = false)
    fun bulkStatsFailed(error: String): Message

    @Msg(value = "<yellow>Bulk stats reset was cancelled.", prefixed = false)
    fun bulkStatsCancelled(): Message

    @Msg(value = "<red>Usage: /ashinv bulk export \\<group> \\<file>", prefixed = false)
    fun bulkExportUsage(): Message

    @Msg(value = "<yellow>Starting bulk export for group '<group>'...", prefixed = false)
    fun bulkExportStarting(group: String): Message

    @Msg(value = "<green>Bulk export completed!\n<gray>  Exported: <players> players\n<gray>  File: <file>\n<gray>  Duration: <duration>ms", prefixed = false)
    fun bulkExportCompleted(players: String, file: String, duration: String): Message

    @Msg(value = "<red>Bulk export failed: <error>", prefixed = false)
    fun bulkExportFailed(error: String): Message

    @Msg(value = "<yellow>Bulk export was cancelled.", prefixed = false)
    fun bulkExportCancelled(): Message

    @Msg(value = "<gray>No bulk operations currently running.", prefixed = false)
    fun bulkStatusNone(): Message

    @Msg(value = "<gold>Active Bulk Operations:", prefixed = false)
    fun bulkStatusHeader(): Message

    @Msg(value = "<yellow>  <id>: <operation> on '<group>'\n<gray>    Progress: <processed>/<total> (<percent>%)", prefixed = false)
    fun bulkStatusEntry(id: String, operation: String, group: String, processed: String, total: String, percent: String): Message

    @Msg(value = "<red>Usage: /ashinv bulk cancel \\<operation-id>", prefixed = false)
    fun bulkCancelUsage(): Message

    @Msg(value = "<green>Operation '<id>' cancelled.", prefixed = false)
    fun bulkCancelled(id: String): Message

    @Msg(value = "<red>Operation '<id>' not found or already completed.", prefixed = false)
    fun bulkCancelNotFound(id: String): Message

    // ---- sync ----------------------------------------------------------------------------

    @Msg(value = "<red>Network sync is not enabled or not connected.\n<gray>Enable sync in config.yml under the 'sync' section.", prefixed = false)
    fun syncNotEnabled(): Message

    @Msg(value = "<red>Unknown action: <action>\n<gray>Usage: <usage>", prefixed = false)
    fun syncUnknownAction(action: String, usage: String): Message

    @Msg(value = "<green><server> (this server)", prefixed = false)
    fun syncHolderThisServer(server: String): Message

    @Msg(value = "<yellow><server>", prefixed = false)
    fun syncHolderOther(server: String): Message

    @Msg(value = "unknown", prefixed = false)
    fun syncHolderUnknown(): Message

    @Msg(value = "<gold><bold>=== Ashlar Inventories Sync Status ===</bold></gold>\n\n<gray>Server ID: <white><server>\n<gray>Status: <green>Connected\n<gray>Connected Servers: <white><servers>\n<gray>Messages Sent: <white><sent>\n<gray>Messages Received: <white><received>\n<gray>Lock Conflicts: <white><conflicts>", prefixed = false)
    fun syncStatus(server: String, servers: String, sent: String, received: String, conflicts: String): Message

    @Msg(value = "<gray>Last Heartbeat: <white><time>", prefixed = false)
    fun syncLastHeartbeat(time: String): Message

    @Msg(value = "\n<gray>Redis: <white><host>:<port>\n<gray>Channel: <white><channel>\n<gray>Heartbeat Interval: <white><interval>s", prefixed = false)
    fun syncStatusConfig(host: String, port: String, channel: String, interval: String): Message

    @Msg(value = "<gold><bold>=== Connected Servers (<count>) ===</bold></gold>\n", prefixed = false)
    fun syncServersHeader(count: String): Message

    @Msg(value = "<gray>No other servers detected.\n<gray>(This server: <server>)", prefixed = false)
    fun syncServersNone(server: String): Message

    @Msg(value = "<green>• <server> <gray>(this server)", prefixed = false)
    fun syncServersThis(server: String): Message

    @Msg(value = "<green>• <server> <gray>- <players> players, last seen <seen>", prefixed = false)
    fun syncServersHealthy(server: String, players: String, seen: String): Message

    @Msg(value = "<red>✗ <server> <gray>- <players> players, last seen <seen>", prefixed = false)
    fun syncServersUnhealthy(server: String, players: String, seen: String): Message

    @Msg(value = "<count>s ago", prefixed = false)
    fun syncSecondsAgo(count: String): Message

    @Msg(value = "<count>m ago", prefixed = false)
    fun syncMinutesAgo(count: String): Message

    @Msg(value = "<count>h ago", prefixed = false)
    fun syncHoursAgo(count: String): Message

    @Msg(value = "<gold><bold>=== Active Player Locks ===</bold></gold>\n", prefixed = false)
    fun syncLocksHeader(): Message

    @Msg(value = "<gray>No players are currently locked.", prefixed = false)
    fun syncLocksNone(): Message

    @Msg(value = "<gray>• <player> - locked by ", prefixed = false)
    fun syncLocksEntry(player: String): Message

    @Msg(value = "<red>Usage: /ashinv sync lock \\<player>", prefixed = false)
    fun syncLockUsage(): Message

    @Msg(value = "<red>Player '<player>' not found.", prefixed = false)
    fun syncPlayerNotFound(player: String): Message

    @Msg(value = "<gold><bold>=== Lock Status: <player> ===</bold></gold>\n\n<gray>UUID: <white><uuid>\n<gray>Locked: <green>Yes", prefixed = false)
    fun syncLockStatusLocked(player: String, uuid: String): Message

    @Msg(value = "<gold><bold>=== Lock Status: <player> ===</bold></gold>\n\n<gray>UUID: <white><uuid>\n<gray>Locked: <red>No", prefixed = false)
    fun syncLockStatusUnlocked(player: String, uuid: String): Message

    @Msg(value = "<gray>Held by: ", prefixed = false)
    fun syncLockHeldBy(): Message

    @Msg(value = "<red>You don't have permission to force unlock players.", prefixed = false)
    fun syncUnlockNoPermission(): Message

    @Msg(value = "<red>Usage: /ashinv sync unlock \\<player>", prefixed = false)
    fun syncUnlockUsage(): Message

    @Msg(value = "<red>Sync service is not available.", prefixed = false)
    fun syncUnavailable(): Message

    @Msg(value = "<gray>Player <player> is not locked.", prefixed = false)
    fun syncUnlockNotLocked(player: String): Message

    @Msg(value = "<green>Force released lock for <player> (<uuid>)", prefixed = false)
    fun syncUnlocked(player: String, uuid: String): Message

    @Msg(value = "<red>Usage: /ashinv sync invalidate \\<player>", prefixed = false)
    fun syncInvalidateUsage(): Message

    @Msg(value = "<green>Invalidated cache for <player> (<uuid>) across all servers", prefixed = false)
    fun syncInvalidated(player: String, uuid: String): Message

    @Msg(value = "<gold><bold>=== Sync Statistics ===</bold></gold>\n\n<gray>Messages Published: <white><published>\n<gray>Messages Received: <white><received>\n<gray>Locks Acquired: <white><acquired>\n<gray>Locks Released: <white><released>\n<gray>Lock Conflicts: <white><conflicts>\n<gray>Connected Servers: <white><servers>", prefixed = false)
    fun syncStats(published: String, received: String, acquired: String, released: String, conflicts: String, servers: String): Message

    // ---- debug ---------------------------------------------------------------------------

    @Msg(value = "<gold><bold>=== Ashlar Inventories Debug Info ===", prefixed = false)
    fun debugInfoHeader(): Message

    @Msg(value = "<gray>Version: <white><version>", prefixed = false)
    fun debugVersion(version: String): Message

    @Msg(value = "<gray>Storage Type: <white><type>", prefixed = false)
    fun debugStorageType(type: String): Message

    @Msg(value = "<gray>Cache Enabled: <white><enabled>", prefixed = false)
    fun debugCacheEnabled(enabled: String): Message

    @Msg(value = "<gray>Groups: <white><count>", prefixed = false)
    fun debugGroups(count: String): Message

    @Msg(value = "<gray>Default Group: <white><group>", prefixed = false)
    fun debugDefaultGroup(group: String): Message

    @Msg(value = "<gray>Online Players: <white><count>", prefixed = false)
    fun debugOnlinePlayers(count: String): Message

    @Msg(value = "<gray>Cache Size: <white><size>/<max>", prefixed = false)
    fun debugCacheSize(size: String, max: String): Message

    @Msg(value = "<gray>Cache Hit Rate: <white><rate>%", prefixed = false)
    fun debugCacheHitRate(rate: String): Message

    @Msg(value = "<gray>Storage Entries: <white><count>", prefixed = false)
    fun debugStorageEntries(count: String): Message

    @Msg(value = "<gray>Storage Size: <white><size>", prefixed = false)
    fun debugStorageSize(size: String): Message

    @Msg(value = "<gray>Storage Health: <green>Healthy", prefixed = false)
    fun debugStorageHealthy(): Message

    @Msg(value = "<gray>Storage Health: <red>Unhealthy", prefixed = false)
    fun debugStorageUnhealthy(): Message

    @Msg(value = "<red>Specify a player name.", prefixed = false)
    fun debugSpecifyPlayer(): Message

    @Msg(value = "<red>Player not found.", prefixed = false)
    fun debugPlayerNotFound(): Message

    @Msg(value = "<gold><bold>=== Player Debug: <player> ===", prefixed = false)
    fun debugPlayerHeader(player: String): Message

    @Msg(value = "<gray>UUID: <white><uuid>", prefixed = false)
    fun debugUuid(uuid: String): Message

    @Msg(value = "<gray>World: <white><world>", prefixed = false)
    fun debugWorld(world: String): Message

    @Msg(value = "<gray>Gamemode: <white><gamemode>", prefixed = false)
    fun debugGamemode(gamemode: String): Message

    @Msg(value = "<gray>Current Group: <white><group>", prefixed = false)
    fun debugCurrentGroup(group: String): Message

    @Msg(value = "<gray>Has Bypass: <white><bypass>", prefixed = false)
    fun debugBypass(bypass: String): Message

    @Msg(value = "<gray>Snapshot Group: <white><group>", prefixed = false)
    fun debugSnapshotGroup(group: String): Message

    @Msg(value = "<gray>Snapshot gamemode: <white><gamemode>", prefixed = false)
    fun debugSnapshotGamemode(gamemode: String): Message

    @Msg(value = "<gray>Snapshot Items: <white><count>", prefixed = false)
    fun debugSnapshotItems(count: String): Message

    @Msg(value = "<gray>Snapshot Time: <white><time>", prefixed = false)
    fun debugSnapshotTime(time: String): Message

    @Msg(value = "<gray>Active Snapshot: <red>none", prefixed = false)
    fun debugSnapshotNone(): Message

    @Msg(value = "<gray>World Group: <white><group>", prefixed = false)
    fun debugWorldGroup(group: String): Message

    @Msg(value = "<gray>Separate GM Inventories: <white><value>", prefixed = false)
    fun debugSeparateGamemodes(value: String): Message

    @Msg(value = "<gold><bold>=== Storage Debug Info ===", prefixed = false)
    fun debugStorageHeader(): Message

    @Msg(value = "<gray>Type: <white><type>", prefixed = false)
    fun debugType(type: String): Message

    @Msg(value = "<gray>Location: <white><path>", prefixed = false)
    fun debugLocation(path: String): Message

    @Msg(value = "<gray>File: <white><file>", prefixed = false)
    fun debugFile(file: String): Message

    @Msg(value = "<gray>Table prefix: <white><prefix>", prefixed = false)
    fun debugTablePrefix(prefix: String): Message

    @Msg(value = "<gray>Host: <white><host>:<port>", prefixed = false)
    fun debugHost(host: String, port: String): Message

    @Msg(value = "<gray>Database: <white><database>", prefixed = false)
    fun debugDatabase(database: String): Message

    @Msg(value = "<gray>Pool Size: <white><size>", prefixed = false)
    fun debugPoolSize(size: String): Message

    @Msg(value = "<gray>Total Entries: <white><count>", prefixed = false)
    fun debugTotalEntries(count: String): Message

    @Msg(value = "<gray>Unique Players: <white><count>", prefixed = false)
    fun debugUniquePlayers(count: String): Message

    @Msg(value = "<gray>Health: <green>Healthy", prefixed = false)
    fun debugHealthHealthy(): Message

    @Msg(value = "<gray>Health: <red>Unhealthy", prefixed = false)
    fun debugHealthUnhealthy(): Message

    @Msg(value = "<gray>Cache Dirty Entries: <white><count>", prefixed = false)
    fun debugDirtyEntries(count: String): Message

    // ---- audit ---------------------------------------------------------------------------

    @Msg(value = "<red>Audit logging is not enabled.", prefixed = false)
    fun auditDisabled(): Message

    @Msg(value = "<gold>Audit Commands:\n<yellow>  /ashinv audit \\<player> [--limit 50]\n<gray>    View audit log for a player\n<yellow>  /ashinv audit search \\<action> [--from date] [--to date]\n<gray>    Search by action type\n<yellow>  /ashinv audit export \\<file> [--from date] [--to date]\n<gray>    Export audit log to CSV\n<yellow>  /ashinv audit stats\n<gray>    View audit log statistics", prefixed = false)
    fun auditUsage(): Message

    @Msg(value = "<red>Player '<player>' not found.", prefixed = false)
    fun auditPlayerNotFound(player: String): Message

    @Msg(value = "<gray>No audit entries found for <player>.", prefixed = false)
    fun auditPlayerNone(player: String): Message

    @Msg(value = "<gold>Audit Log for <player> (<count> entries):", prefixed = false)
    fun auditPlayerHeader(player: String, count: String): Message

    @Msg(value = "<red>Usage: /ashinv audit search \\<action> [--from date] [--to date]\n<gray>Actions: <actions>", prefixed = false)
    fun auditSearchUsage(actions: String): Message

    @Msg(value = "<red>Unknown action: <action>\n<gray>Valid actions: <actions>", prefixed = false)
    fun auditUnknownAction(action: String, actions: String): Message

    @Msg(value = "<gray>No audit entries found for action <action>.", prefixed = false)
    fun auditSearchNone(action: String): Message

    @Msg(value = "<gold>Search Results for <action> (<count> entries):", prefixed = false)
    fun auditSearchHeader(action: String, count: String): Message

    @Msg(value = "<red>Usage: /ashinv audit export \\<file> [--from date] [--to date]", prefixed = false)
    fun auditExportUsage(): Message

    @Msg(value = "<red>You don't have permission to export audit logs.", prefixed = false)
    fun auditExportNoPermission(): Message

    @Msg(value = "<gray>No audit entries found in the specified range.", prefixed = false)
    fun auditExportNone(): Message

    @Msg(value = "<green>Exported <count> audit entries to <file>", prefixed = false)
    fun auditExported(count: String, file: String): Message

    @Msg(value = "<red>Failed to export audit log.", prefixed = false)
    fun auditExportFailed(): Message

    @Msg(value = "enabled", prefixed = false)
    fun auditEnabled(): Message

    @Msg(value = "disabled", prefixed = false)
    fun auditDisabledWord(): Message

    @Msg(value = "<gold>Audit Log Statistics:\n<gray>  Total entries: <count>\n<gray>  Storage size: <size>\n<gray>  Retention: <days> days\n<gray>  Log views: <views>\n<gray>  Log saves: <saves>", prefixed = false)
    fun auditStats(count: String, size: String, days: String, views: String, saves: String): Message

    @Msg(value = "<dark_gray>----------------------------------------", prefixed = false)
    fun auditRule(): Message

    @Msg(value = "<gray>[<time>] <yellow><actor></yellow> <green><action></green> <aqua><target>", prefixed = false)
    fun auditEntry(time: String, actor: String, action: String, target: String): Message

    @Msg(value = "<gray>[<time>] <yellow><actor></yellow> <red><action></red> <aqua><target>", prefixed = false)
    fun auditEntryDestructive(time: String, actor: String, action: String, target: String): Message

    @Msg(value = "<gray> in <white><group>", prefixed = false)
    fun auditEntryGroup(group: String): Message

    // ---- guicmd --------------------------------------------------------------------------

    @Msg(value = "This command can only be used by players.", prefixed = false)
    fun guicmdPlayersOnly(): Message

    @Msg(value = "<red>Unknown subcommand: <sub>", prefixed = false)
    fun guicmdUnknownSubcommand(sub: String): Message

    @Msg(value = "<gray>Usage: <usage>", prefixed = false)
    fun guicmdUsage(usage: String): Message

    @Msg(value = "<gray>Available: <list>", prefixed = false)
    fun guicmdAvailable(list: String): Message

    @Msg(value = "<red>You don't have permission to manage templates.", prefixed = false)
    fun guicmdNoPermissionTemplates(): Message

    @Msg(value = "<red>You don't have permission to browse groups.", prefixed = false)
    fun guicmdNoPermissionGroups(): Message

    @Msg(value = "<red>You don't have permission to use bulk operations.", prefixed = false)
    fun guicmdNoPermissionBulk(): Message

    @Msg(value = "<red>You don't have permission to search inventories.", prefixed = false)
    fun guicmdNoPermissionSearch(): Message

    @Msg(value = "<red>Usage: /ashinv gui search name \\<text>", prefixed = false)
    fun guicmdSearchNameUsage(): Message

    @Msg(value = "<red>Usage: /ashinv gui search material \\<material>", prefixed = false)
    fun guicmdSearchMaterialUsage(): Message

    @Msg(value = "<red>Unknown material: <material>", prefixed = false)
    fun guicmdUnknownMaterial(material: String): Message

    @Msg(value = "<red>Usage: /ashinv gui search enchantment \\<enchantment>", prefixed = false)
    fun guicmdSearchEnchantmentUsage(): Message

    @Msg(value = "<red>Unknown enchantment: <enchantment>", prefixed = false)
    fun guicmdUnknownEnchantment(enchantment: String): Message

    @Msg(value = "<red>Unknown search type: <type>", prefixed = false)
    fun guicmdUnknownSearchType(type: String): Message

    @Msg(value = "<gray>Available: name, material, enchantment", prefixed = false)
    fun guicmdSearchTypes(): Message

    @Msg(value = "<red>You don't have permission to edit inventories.", prefixed = false)
    fun guicmdNoPermissionEditor(): Message

    @Msg(value = "<red>Usage: /ashinv gui editor \\<player> [group]", prefixed = false)
    fun guicmdEditorUsage(): Message

    @Msg(value = "<red>Player '<player>' not found.", prefixed = false)
    fun guicmdPlayerNotFound(player: String): Message

    @Msg(value = "<red>Group '<group>' not found.", prefixed = false)
    fun guicmdGroupNotFound(group: String): Message

    @Msg(value = "<red>You don't have permission to view versions.", prefixed = false)
    fun guicmdNoPermissionVersions(): Message

    @Msg(value = "<red>Usage: /ashinv gui versions \\<player> [group]", prefixed = false)
    fun guicmdVersionsUsage(): Message

    @Msg(value = "<red>You don't have permission to view death records.", prefixed = false)
    fun guicmdNoPermissionDeaths(): Message

    @Msg(value = "<red>Usage: /ashinv gui deaths \\<player>", prefixed = false)
    fun guicmdDeathsUsage(): Message

    @Msg(value = "<red>You don't have permission to compare inventories.", prefixed = false)
    fun guicmdNoPermissionCompare(): Message

    @Msg(value = "<red>Usage: /ashinv gui compare \\<player1> \\<player2>", prefixed = false)
    fun guicmdCompareUsage(): Message

    // ---- importjson ----------------------------------------------------------------------

    @Msg(value = "  Version: <version>", prefixed = false)
    fun importjsonVersion(version: String): Message

    @Msg(value = "  Players: <count>", prefixed = false)
    fun importjsonPlayers(count: String): Message

    @Msg(value = "  Group: <group>", prefixed = false)
    fun importjsonGroup(group: String): Message

    @Msg(value = "Warnings:", prefixed = false)
    fun importjsonWarnings(): Message

    @Msg(value = "  - <text>", prefixed = false)
    fun importjsonListEntry(text: String): Message

    @Msg(value = "File is valid and ready for import.", prefixed = false)
    fun importjsonValid(): Message

    @Msg(value = "Errors:", prefixed = false)
    fun importjsonErrors(): Message

    @Msg(value = "Errors (<count>):", prefixed = false)
    fun importjsonErrorsCount(count: String): Message

    @Msg(value = "  ... and <count> more", prefixed = false)
    fun importjsonErrorsMore(count: String): Message

    @Msg(value = "Import inventory data from JSON:\n\n  /ashinv importjson \\<player> \\<file> [group] [--overwrite]\n    Import data for a specific player\n    Use --overwrite to replace existing data\n\n  /ashinv importjson bulk \\<file> [group] [--overwrite]\n    Import a bulk export file (multiple players)\n\n  /ashinv importjson validate \\<file>\n    Validate a file without importing\n\nFiles are read from: plugins/Ashlar-Inventories/exports/\nOr specify an absolute path", prefixed = false)
    fun importjsonHelp(): Message

    // ---- lock ----------------------------------------------------------------------------

    @Msg(value = "<red>Inventory locking is disabled in config.", prefixed = false)
    fun lockDisabled(): Message

    @Msg(value = "<yellow>No players are currently locked.", prefixed = false)
    fun lockListNone(): Message

    @Msg(value = "<dark_gray>=== <gold><bold>Locked Players (<count>)</bold></gold> ===", prefixed = false)
    fun lockListHeader(count: String): Message

    @Msg(value = "System", prefixed = false)
    fun lockBySystem(): Message

    @Msg(value = "<dark_gray>  - <white><player></white><gray> by <aqua><by></aqua> (<yellow><time></yellow>)", prefixed = false)
    fun lockListEntry(player: String, by: String, time: String): Message

    @Msg(value = "<dark_gray>    Reason: <gray><reason>", prefixed = false)
    fun lockListReason(reason: String): Message

    @Msg(value = "<red>Player '<player>' not found.", prefixed = false)
    fun lockPlayerNotFound(player: String): Message

    @Msg(value = "<white><player><green> is not locked.", prefixed = false)
    fun lockStatusUnlocked(player: String): Message

    @Msg(value = "<white><player><gray> is <red><bold>LOCKED</bold></red>\n<gray>  Locked by: <aqua><by>\n<gray>  Expires: <yellow><time>\n<gray>  Scope: <white><scope>", prefixed = false)
    fun lockStatusLocked(player: String, by: String, time: String, scope: String): Message

    @Msg(value = "<gray>  Reason: <white><reason>", prefixed = false)
    fun lockReason(reason: String): Message

    @Msg(value = "<white><player><red> is already locked.", prefixed = false)
    fun lockAlreadyLocked(player: String): Message

    @Msg(value = "<red>Failed to lock inventory (may have been cancelled).", prefixed = false)
    fun lockFailed(): Message

    @Msg(value = "<green>Locked inventory for <white><bold><player></bold></white>\n<gray>  Duration: <yellow><time>", prefixed = false)
    fun lockLocked(player: String, time: String): Message

    // ---- balance -------------------------------------------------------------------------

    @Msg(value = "Usage: <usage>", prefixed = false)
    fun balanceUsage(usage: String): Message

    @Msg(value = "Usage: /ashinv balance set \\<player> \\<group> \\<amount>", prefixed = false)
    fun balanceSetUsage(): Message

    @Msg(value = "Usage: /ashinv balance transfer \\<player> \\<from> \\<to> \\<amount>", prefixed = false)
    fun balanceTransferUsage(): Message

    @Msg(value = "Usage: /ashinv balance \\<player> set \\<group> \\<amount>", prefixed = false)
    fun balancePlayerSetUsage(): Message

    @Msg(value = "Usage: /ashinv balance \\<player> transfer \\<from> \\<to> \\<amount>", prefixed = false)
    fun balancePlayerTransferUsage(): Message

    @Msg(value = "<amount> in group '<group>'", prefixed = false)
    fun balanceOwnGroup(amount: String, group: String): Message

    @Msg(value = "<player>'s balance in '<group>': <amount>", prefixed = false)
    fun balancePlayerGroup(player: String, group: String, amount: String): Message

    @Msg(value = "No balances found.", prefixed = false)
    fun balanceNone(): Message

    @Msg(value = "Your balances:", prefixed = false)
    fun balanceOwnHeader(): Message

    @Msg(value = "<player>'s balances:", prefixed = false)
    fun balancePlayerHeader(player: String): Message

    @Msg(value = "  <group>: <amount>", prefixed = false)
    fun balanceEntry(group: String, amount: String): Message

    @Msg(value = "  Total: <amount>", prefixed = false)
    fun balanceTotal(amount: String): Message

    @Msg(value = "Invalid amount. Must be a positive number.", prefixed = false)
    fun balanceInvalidAmount(): Message

    @Msg(value = "Set <player>'s balance in '<group>' to <amount>", prefixed = false)
    fun balanceSet(player: String, group: String, amount: String): Message

    @Msg(value = "Failed to set balance.", prefixed = false)
    fun balanceSetFailed(): Message

    @Msg(value = "Transferred <amount> from '<from>' to '<to>' for <player>", prefixed = false)
    fun balanceTransferred(amount: String, from: String, to: String, player: String): Message

    @Msg(value = "Failed to transfer. Insufficient funds or invalid groups.", prefixed = false)
    fun balanceTransferFailed(): Message

    // ---- stats ---------------------------------------------------------------------------

    @Msg(value = "<aqua><bold>  Ashlar Inventories </bold></aqua><white>Statistics", prefixed = false)
    fun statsHeader(): Message

    @Msg(value = "<dark_gray>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", prefixed = false)
    fun statsRule(): Message

    @Msg(value = "<dark_gray>━━━━━━━━━━━━━━━━━━━━━━━━━━", prefixed = false)
    fun statsRuleShort(): Message

    @Msg(value = "    <gray><label><dark_gray>: <white><value>", prefixed = false)
    fun statsLine(label: String, value: String): Message

    @Msg(value = "  <gray><label><dark_gray>: <white><value>", prefixed = false)
    fun statsLineShort(label: String, value: String): Message

    @Msg(value = "  <gray><label><dark_gray>: <green><value>", prefixed = false)
    fun statsLineGood(label: String, value: String): Message

    @Msg(value = "  <gray><label><dark_gray>: <red><value>", prefixed = false)
    fun statsLineBad(label: String, value: String): Message

    @Msg(value = "  <gold><bold>General", prefixed = false)
    fun statsHeadingGeneral(): Message

    @Msg(value = "  <gold><bold>Storage", prefixed = false)
    fun statsHeadingStorage(): Message

    @Msg(value = "  <gold><bold>Cache", prefixed = false)
    fun statsHeadingCache(): Message

    @Msg(value = "  <gold><bold>Performance", prefixed = false)
    fun statsHeadingPerformance(): Message

    @Msg(value = "  <gold><bold>Sync", prefixed = false)
    fun statsHeadingSync(): Message

    @Msg(value = "  <gold><bold>Audit", prefixed = false)
    fun statsHeadingAudit(): Message

    @Msg(value = "  <gray>Use /ashinv stats <cache|storage|performance> for details", prefixed = false)
    fun statsDetailsHint(): Message

    @Msg(value = "<gold><bold>Cache Statistics", prefixed = false)
    fun statsHeadingCacheStatistics(): Message

    @Msg(value = "  <red>Cache is disabled", prefixed = false)
    fun statsHeadingCacheIsDisabled(): Message

    @Msg(value = "<gold><bold>Storage Statistics", prefixed = false)
    fun statsHeadingStorageStatistics(): Message

    @Msg(value = "<gold><bold>Performance Metrics", prefixed = false)
    fun statsHeadingPerformanceMetrics(): Message

    @Msg(value = "  <yellow>Save Operations", prefixed = false)
    fun statsHeadingSaveOperations(): Message

    @Msg(value = "  <yellow>Load Operations", prefixed = false)
    fun statsHeadingLoadOperations(): Message

    @Msg(value = "  <yellow>Errors", prefixed = false)
    fun statsHeadingErrors(): Message

    @Msg(value = "  <yellow>Throughput", prefixed = false)
    fun statsHeadingThroughput(): Message

    @Msg(value = "Enabled", prefixed = false)
    fun statsEnabled(): Message

    @Msg(value = "Healthy", prefixed = false)
    fun statsHealthy(): Message

    @Msg(value = "Unhealthy", prefixed = false)
    fun statsUnhealthy(): Message

    @Msg(value = "Uptime", prefixed = false)
    fun statsUptime(): Message

    @Msg(value = "Online Players", prefixed = false)
    fun statsOnlinePlayers(): Message

    @Msg(value = "Players with Data", prefixed = false)
    fun statsPlayersWithData(): Message

    @Msg(value = "Type", prefixed = false)
    fun statsType(): Message

    @Msg(value = "Size", prefixed = false)
    fun statsSize(): Message

    @Msg(value = "Entries", prefixed = false)
    fun statsEntries(): Message

    @Msg(value = "Hit Rate", prefixed = false)
    fun statsHitRate(): Message

    @Msg(value = "Avg Save", prefixed = false)
    fun statsAvgSave(): Message

    @Msg(value = "Avg Load", prefixed = false)
    fun statsAvgLoad(): Message

    @Msg(value = "Saves/min", prefixed = false)
    fun statsSavesMin(): Message

    @Msg(value = "Loads/min", prefixed = false)
    fun statsLoadsMin(): Message

    @Msg(value = "Status", prefixed = false)
    fun statsStatus(): Message

    @Msg(value = "Server ID", prefixed = false)
    fun statsServerId(): Message

    @Msg(value = "Fill %", prefixed = false)
    fun statsFill(): Message

    @Msg(value = "Hit Count", prefixed = false)
    fun statsHitCount(): Message

    @Msg(value = "Miss Count", prefixed = false)
    fun statsMissCount(): Message

    @Msg(value = "Evictions", prefixed = false)
    fun statsEvictions(): Message

    @Msg(value = "Dirty Entries", prefixed = false)
    fun statsDirtyEntries(): Message

    @Msg(value = "Write-Behind Delay", prefixed = false)
    fun statsWriteBehindDelay(): Message

    @Msg(value = "Players", prefixed = false)
    fun statsPlayers(): Message

    @Msg(value = "Groups", prefixed = false)
    fun statsGroups(): Message

    @Msg(value = "Avg Entries/Player", prefixed = false)
    fun statsAvgEntriesPlayer(): Message

    @Msg(value = "Total", prefixed = false)
    fun statsTotal(): Message

    @Msg(value = "Per Minute", prefixed = false)
    fun statsPerMinute(): Message

    @Msg(value = "Avg Time", prefixed = false)
    fun statsAvgTime(): Message

    @Msg(value = "Min Time", prefixed = false)
    fun statsMinTime(): Message

    @Msg(value = "Max Time", prefixed = false)
    fun statsMaxTime(): Message

    @Msg(value = "Total Errors", prefixed = false)
    fun statsTotalErrors(): Message

    @Msg(value = "Error Rate", prefixed = false)
    fun statsErrorRate(): Message

    @Msg(value = "Ops/Minute", prefixed = false)
    fun statsOpsMinute(): Message

    // ---- itemformat ----------------------------------------------------------------------

    @Msg(value = "Reading every stored record...", prefixed = false)
    fun itemformatVerifyReading(): Message

    @Msg(value = "Records: <count>", prefixed = false)
    fun itemformatVerifyRecords(count: String): Message

    @Msg(value = "  <format>: <count>", prefixed = false)
    fun itemformatVerifyFormat(format: String, count: String): Message

    @Msg(value = "  with items that cannot be read: <count>", prefixed = false)
    fun itemformatVerifyPartly(count: String): Message

    @Msg(value = "  not readable on this server: <count> (see the console)", prefixed = false)
    fun itemformatVerifyUnreadable(count: String): Message

    @Msg(value = "Unknown format '<format>'. Usage: <usage>", prefixed = false)
    fun itemformatUnknownFormat(format: String, usage: String): Message

    @Msg(value = "<platform> cannot write the <format> format.", prefixed = false)
    fun itemformatCannotWrite(platform: String, format: String): Message

    @Msg(value = "Backing up the stored records, then converting them to <format>...", prefixed = false)
    fun itemformatMigrating(format: String): Message

    @Msg(value = "Not converted: <error>", prefixed = false)
    fun itemformatNotConverted(error: String): Message

    @Msg(value = "Backup: <backup>", prefixed = false)
    fun itemformatBackup(backup: String): Message

    @Msg(value = "Converted <converted>, already <format> <already>, saved meanwhile <meanwhile>, of <total>.", prefixed = false)
    fun itemformatMigrated(converted: String, format: String, already: String, meanwhile: String, total: String): Message

    @Msg(value = "<count> record(s) left as they are; see the console.", prefixed = false)
    fun itemformatLeft(count: String): Message

    @Msg(value = "New saves still use <current>: set storage.item-format to <format> and reload to keep them in <format>.", prefixed = false)
    fun itemformatNewSaves(current: String, format: String): Message

    @Msg(value = "Usage: <usage>", prefixed = false)
    fun itemformatUsage(usage: String): Message

    @Msg(value = "Item format (storage.item-format): <format>", prefixed = false)
    fun itemformatStatusSetting(format: String): Message

    @Msg(value = "New records are written as: <format>", prefixed = false)
    fun itemformatStatusWritten(format: String): Message

    @Msg(value = "No conversion on record.", prefixed = false)
    fun itemformatStatusNone(): Message

    @Msg(value = ", <count> converted", prefixed = false)
    fun itemformatStatusConverted(count: String): Message

    @Msg(value = ", <count> left as they were", prefixed = false)
    fun itemformatStatusLeft(count: String): Message

    @Msg(value = "Last conversion: to <format> at <time><converted><left>", prefixed = false)
    fun itemformatStatusLast(format: String, time: String, converted: String, left: String): Message

    @Msg(value = "/ashinv itemformat verify reads every record; /ashinv itemformat migrate converts them.", prefixed = false)
    fun itemformatStatusHint(): Message

    // ---- whoami --------------------------------------------------------------------------

    @Msg(value = "<dark_gray>=== <gold><bold>Inventory Status</bold></gold> ===\n<gray>World: <white><world>\n<gray>Group: <green><bold><group></bold></green>\n<gray>Gamemode: <white><gamemode>\n<gray>Reason: <aqua><reason>", prefixed = false)
    fun whoamiStatus(world: String, group: String, gamemode: String, reason: String): Message

    @Msg(value = "\n<yellow>Condition Details:", prefixed = false)
    fun whoamiConditions(): Message

    @Msg(value = "<green>  Matched: <white><conditions>", prefixed = false)
    fun whoamiConditionsMatched(conditions: String): Message

    @Msg(value = "<red>  Failed: <white><conditions>", prefixed = false)
    fun whoamiConditionsFailed(conditions: String): Message

    @Msg(value = "\n<gray>Other matching groups (lower priority):", prefixed = false)
    fun whoamiOtherGroups(): Message

    @Msg(value = "<dark_gray>  - <yellow><group></yellow> (priority: <priority>)", prefixed = false)
    fun whoamiOtherGroup(group: String, priority: String): Message

    @Msg(value = "\n<red><bold>Inventory Locked: </bold><white><reason>\n<gray>  Expires: <yellow><time>", prefixed = false)
    fun whoamiLocked(reason: String, time: String): Message

    @Msg(value = "No reason given", prefixed = false)
    fun whoamiNoReason(): Message

    // ---- conditions ----------------------------------------------------------------------

    @Msg(value = "<gray>Conditions for group <gold><bold><group>", prefixed = false)
    fun conditionsHeader(group: String): Message

    @Msg(value = "<yellow>  No conditions defined\n<gray>  Group uses world/pattern matching only", prefixed = false)
    fun conditionsNone(): Message

    @Msg(value = "<gray>  Logic: <aqua>AND (all must match)", prefixed = false)
    fun conditionsLogicAll(): Message

    @Msg(value = "<gray>  Logic: <aqua>OR (any can match)", prefixed = false)
    fun conditionsLogicAny(): Message

    @Msg(value = "<gray>  Permission: <green><permission>", prefixed = false)
    fun conditionsPermission(permission: String): Message

    @Msg(value = "<gray>  Schedule:", prefixed = false)
    fun conditionsSchedule(): Message

    @Msg(value = "<dark_gray>    <index>. <yellow><start> - <end>", prefixed = false)
    fun conditionsScheduleEntry(index: String, start: String, end: String): Message

    @Msg(value = "<dark_gray>    <index>. <yellow><start> - <end><green> (ACTIVE)", prefixed = false)
    fun conditionsScheduleEntryActive(index: String, start: String, end: String): Message

    @Msg(value = "<gray>  Cron: <yellow><cron>", prefixed = false)
    fun conditionsCron(cron: String): Message

    @Msg(value = "<gray>  Placeholders:", prefixed = false)
    fun conditionsPlaceholders(): Message

    @Msg(value = "<dark_gray>    - <light_purple><condition>", prefixed = false)
    fun conditionsPlaceholder(condition: String): Message
}
