package sh.pcx.ashlar.inventories.internal.command

import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.mortar.command.Arg
import sh.pcx.mortar.command.CommandRoot
import sh.pcx.mortar.command.Completer
import sh.pcx.mortar.command.Feature
import sh.pcx.mortar.command.Permission
import sh.pcx.mortar.command.Sub

/**
 * `/ashinv` (and its names of 1.x). Mortar finds the subcommand, checks who may run it and lists
 * them in help; the rest of the line goes to the subcommand of 1.x with that name, through
 * [CommandManager]. A slice that rewrites one gives its method real arguments here. `status`,
 * `audit` and `confirm` as Mortar means them are under `/ashinv mortar`.
 *
 * The permissions 1.x checks inside a subcommand, and every old name, are in
 * `META-INF/mortar/plugin-yml/ashlar-inventories.txt`.
 */
@Suppress("TooManyFunctions")
@CommandRoot(
    name = "ashinv",
    aliases = ["xinventories", "xinv", "xi"],
    permission = "ashlar.inventories.command",
    description = "The Ashlar Inventories commands."
)
class InventoriesCommand(private val body: AshlarInventoriesBody) {

    @Sub(value = "reload [arguments]", help = "Reload configuration files", helpKey = "description-reload")
    @Permission("ashlar.inventories.command.reload")
    suspend fun reload(sender: CommandSender, @Arg(greedy = true, completer = "reload") arguments: String?) = run("reload", sender, arguments)

    @Completer("reload")
    fun reloadWords(sender: CommandSender, typed: String): List<String> = complete("reload", sender, typed)

    @Sub(value = "save [arguments]", help = "Force save inventory", helpKey = "description-save")
    @Permission("ashlar.inventories.command.save")
    suspend fun save(sender: CommandSender, @Arg(greedy = true, completer = "save") arguments: String?) = run("save", sender, arguments)

    @Completer("save")
    fun saveWords(sender: CommandSender, typed: String): List<String> = complete("save", sender, typed)

    @Sub(value = "load [arguments]", help = "Force load inventory", helpKey = "description-load")
    @Permission("ashlar.inventories.command.load")
    suspend fun load(sender: CommandSender, @Arg(greedy = true, completer = "load") arguments: String?) = run("load", sender, arguments)

    @Completer("load")
    fun loadWords(sender: CommandSender, typed: String): List<String> = complete("load", sender, typed)

    @Sub(value = "group|groups|g [arguments]", help = "Manage inventory groups", helpKey = "description-group")
    @Permission("ashlar.inventories.command.group")
    suspend fun group(sender: CommandSender, @Arg(greedy = true, completer = "group") arguments: String?) = run("group", sender, arguments)

    @Completer("group")
    fun groupWords(sender: CommandSender, typed: String): List<String> = complete("group", sender, typed)

    @Sub(value = "world|worlds|w [arguments]", help = "Manage world assignments", helpKey = "description-world")
    @Permission("ashlar.inventories.command.world")
    suspend fun world(sender: CommandSender, @Arg(greedy = true, completer = "world") arguments: String?) = run("world", sender, arguments)

    @Completer("world")
    fun worldWords(sender: CommandSender, typed: String): List<String> = complete("world", sender, typed)

    @Sub(value = "pattern|patterns|p [arguments]", help = "Manage group patterns", helpKey = "description-pattern")
    @Permission("ashlar.inventories.command.pattern")
    suspend fun pattern(sender: CommandSender, @Arg(greedy = true, completer = "pattern") arguments: String?) = run("pattern", sender, arguments)

    @Completer("pattern")
    fun patternWords(sender: CommandSender, typed: String): List<String> = complete("pattern", sender, typed)

    @Sub(value = "cache [arguments]", help = "Manage inventory cache", helpKey = "description-cache")
    @Permission("ashlar.inventories.command.cache")
    suspend fun cache(sender: CommandSender, @Arg(greedy = true, completer = "cache") arguments: String?) = run("cache", sender, arguments)

    @Completer("cache")
    fun cacheWords(sender: CommandSender, typed: String): List<String> = complete("cache", sender, typed)

    @Sub(value = "backup|backups [arguments]", help = "Manage backups", helpKey = "description-backup")
    @Permission("ashlar.inventories.command.backup")
    suspend fun backup(sender: CommandSender, @Arg(greedy = true, completer = "backup") arguments: String?) = run("backup", sender, arguments)

    @Completer("backup")
    fun backupWords(sender: CommandSender, typed: String): List<String> = complete("backup", sender, typed)

    @Sub(value = "convert|migrate [arguments]", help = "Convert between storage types", helpKey = "description-convert")
    @Permission("ashlar.inventories.command.convert")
    suspend fun convert(sender: CommandSender, @Arg(greedy = true, completer = "convert") arguments: String?) = run("convert", sender, arguments)

    @Completer("convert")
    fun convertWords(sender: CommandSender, typed: String): List<String> = complete("convert", sender, typed)

    @Sub(value = "itemformat [arguments]", help = "Show, check or convert the item format of stored inventories", helpKey = "description-itemformat")
    @Permission("ashlar.inventories.command.itemformat")
    suspend fun itemformat(sender: CommandSender, @Arg(greedy = true, completer = "itemformat") arguments: String?) = run("itemformat", sender, arguments)

    @Completer("itemformat")
    fun itemformatWords(sender: CommandSender, typed: String): List<String> = complete("itemformat", sender, typed)

    @Sub(value = "debug [arguments]", help = "Debug information", helpKey = "description-debug")
    @Permission("ashlar.inventories.command.debug")
    suspend fun debug(sender: CommandSender, @Arg(greedy = true, completer = "debug") arguments: String?) = run("debug", sender, arguments)

    @Completer("debug")
    fun debugWords(sender: CommandSender, typed: String): List<String> = complete("debug", sender, typed)

    @Sub(value = "status [arguments]", help = "Show whether storage can be reached and what waits for it", helpKey = "description-status")
    @Permission("ashlar.inventories.command.status")
    suspend fun status(sender: CommandSender, @Arg(greedy = true, completer = "status") arguments: String?) = run("status", sender, arguments)

    @Completer("status")
    fun statusWords(sender: CommandSender, typed: String): List<String> = complete("status", sender, typed)

    @Sub(value = "gui|menu|admin [arguments]", help = "Open admin menu", helpKey = "description-gui")
    @Permission("ashlar.inventories.command.gui")
    suspend fun gui(sender: CommandSender, @Arg(greedy = true, completer = "gui") arguments: String?) = run("gui", sender, arguments)

    @Completer("gui")
    fun guiWords(sender: CommandSender, typed: String): List<String> = complete("gui", sender, typed)

    @Sub(value = "sync|network [arguments]", help = "Network synchronization commands", helpKey = "description-sync")
    @Permission("ashlar.inventories.command.sync")
    suspend fun sync(sender: CommandSender, @Arg(greedy = true, completer = "sync") arguments: String?) = run("sync", sender, arguments)

    @Completer("sync")
    fun syncWords(sender: CommandSender, typed: String): List<String> = complete("sync", sender, typed)

    @Sub(value = "history|hist|versions [arguments]", help = "View inventory version history", helpKey = "description-history")
    @Permission("ashlar.inventories.command.history")
    suspend fun history(sender: CommandSender, @Arg(greedy = true, completer = "history") arguments: String?) = run("history", sender, arguments)

    @Completer("history")
    fun historyWords(sender: CommandSender, typed: String): List<String> = complete("history", sender, typed)

    @Sub(value = "restore|rollback [arguments]", help = "Restore inventory from a version", helpKey = "description-restore")
    @Permission("ashlar.inventories.command.restore")
    suspend fun restore(sender: CommandSender, @Arg(greedy = true, completer = "restore") arguments: String?) = run("restore", sender, arguments)

    @Completer("restore")
    fun restoreWords(sender: CommandSender, typed: String): List<String> = complete("restore", sender, typed)

    @Sub(value = "snapshot|snap [arguments]", help = "Create a manual inventory snapshot", helpKey = "description-snapshot")
    @Permission("ashlar.inventories.command.snapshot")
    suspend fun snapshot(sender: CommandSender, @Arg(greedy = true, completer = "snapshot") arguments: String?) = run("snapshot", sender, arguments)

    @Completer("snapshot")
    fun snapshotWords(sender: CommandSender, typed: String): List<String> = complete("snapshot", sender, typed)

    @Sub(value = "deaths|death [arguments]", help = "View and restore death inventories", helpKey = "description-deaths")
    @Permission("ashlar.inventories.command.deaths")
    suspend fun deaths(sender: CommandSender, @Arg(greedy = true, completer = "deaths") arguments: String?) = run("deaths", sender, arguments)

    @Completer("deaths")
    fun deathsWords(sender: CommandSender, typed: String): List<String> = complete("deaths", sender, typed)

    @Sub(value = "template|templates|tmpl [arguments]", help = "Manage inventory templates", helpKey = "description-template")
    @Permission("ashlar.inventories.command.template")
    suspend fun template(sender: CommandSender, @Arg(greedy = true, completer = "template") arguments: String?) = run("template", sender, arguments)

    @Completer("template")
    fun templateWords(sender: CommandSender, typed: String): List<String> = complete("template", sender, typed)

    @Sub(value = "restrict|restriction|restrictions [arguments]", help = "Manage item restrictions for groups", helpKey = "description-restrict")
    @Permission("ashlar.inventories.command.restrict")
    suspend fun restrict(sender: CommandSender, @Arg(greedy = true, completer = "restrict") arguments: String?) = run("restrict", sender, arguments)

    @Completer("restrict")
    fun restrictWords(sender: CommandSender, typed: String): List<String> = complete("restrict", sender, typed)

    @Sub(value = "vault|confiscated|confiscation [arguments]", help = "View and claim confiscated items", helpKey = "description-vault")
    @Permission("ashlar.inventories.command.vault")
    suspend fun vault(sender: CommandSender, @Arg(greedy = true, completer = "vault") arguments: String?) = run("vault", sender, arguments)

    @Completer("vault")
    fun vaultWords(sender: CommandSender, typed: String): List<String> = complete("vault", sender, typed)

    @Sub(value = "reset|resetinv|resetinventory [arguments]", help = "Reset your inventory to the group template", helpKey = "description-reset")
    @Permission("ashlar.inventories.reset", byDefault = "true")
    suspend fun reset(sender: CommandSender, @Arg(greedy = true, completer = "reset") arguments: String?) = run("reset", sender, arguments)

    @Completer("reset")
    fun resetWords(sender: CommandSender, typed: String): List<String> = complete("reset", sender, typed)

    @Sub(value = "conditions|cond [arguments]", help = "View conditions for a group", helpKey = "description-conditions")
    @Permission("ashlar.inventories.command.group")
    suspend fun conditions(sender: CommandSender, @Arg(greedy = true, completer = "conditions") arguments: String?) = run("conditions", sender, arguments)

    @Completer("conditions")
    fun conditionsWords(sender: CommandSender, typed: String): List<String> = complete("conditions", sender, typed)

    @Sub(value = "whoami|who|me [arguments]", help = "Show your current inventory group and why", helpKey = "description-whoami")
    suspend fun whoami(sender: CommandSender, @Arg(greedy = true, completer = "whoami") arguments: String?) = run("whoami", sender, arguments)

    @Completer("whoami")
    fun whoamiWords(sender: CommandSender, typed: String): List<String> = complete("whoami", sender, typed)

    @Sub(value = "return|back [arguments]", help = "Go back to your last location in another group", helpKey = "description-return")
    @Permission("ashlar.inventories.command.return")
    suspend fun returnBack(sender: CommandSender, @Arg(greedy = true, completer = "return") arguments: String?) = run("return", sender, arguments)

    @Completer("return")
    fun returnBackWords(sender: CommandSender, typed: String): List<String> = complete("return", sender, typed)

    @Sub(value = "mine|my [arguments]", help = "Look at your inventories in other groups, or restore your last death", helpKey = "description-mine")
    @Permission("ashlar.inventories.command.mine", byDefault = "false")
    suspend fun mine(sender: CommandSender, @Arg(greedy = true, completer = "mine") arguments: String?) = run("mine", sender, arguments)

    @Completer("mine")
    fun mineWords(sender: CommandSender, typed: String): List<String> = complete("mine", sender, typed)

    @Sub(value = "lock|freeze [arguments]", help = "Lock a player's inventory", helpKey = "description-lock")
    @Permission("ashlar.inventories.command.lock")
    suspend fun lock(sender: CommandSender, @Arg(greedy = true, completer = "lock") arguments: String?) = run("lock", sender, arguments)

    @Completer("lock")
    fun lockWords(sender: CommandSender, typed: String): List<String> = complete("lock", sender, typed)

    @Sub(value = "unlock|unfreeze [arguments]", help = "Unlock a player's inventory", helpKey = "description-unlock")
    @Permission("ashlar.inventories.command.lock")
    suspend fun unlock(sender: CommandSender, @Arg(greedy = true, completer = "unlock") arguments: String?) = run("unlock", sender, arguments)

    @Completer("unlock")
    fun unlockWords(sender: CommandSender, typed: String): List<String> = complete("unlock", sender, typed)

    @Sub(value = "balance|bal|money [arguments]", help = "Manage per-group economy balances", helpKey = "description-balance")
    @Permission("ashlar.inventories.command.balance")
    suspend fun balance(sender: CommandSender, @Arg(greedy = true, completer = "balance") arguments: String?) = run("balance", sender, arguments)

    @Completer("balance")
    fun balanceWords(sender: CommandSender, typed: String): List<String> = complete("balance", sender, typed)

    @Sub(value = "import [arguments]", help = "Import data from other inventory plugins", helpKey = "description-import")
    @Permission("ashlar.inventories.command.import")
    suspend fun importData(sender: CommandSender, @Arg(greedy = true, completer = "import") arguments: String?) = run("import", sender, arguments)

    @Completer("import")
    fun importDataWords(sender: CommandSender, typed: String): List<String> = complete("import", sender, typed)

    @Sub(value = "merge|combine [arguments]", help = "Merge inventories between groups", helpKey = "description-merge")
    @Permission("ashlar.inventories.admin.merge")
    suspend fun merge(sender: CommandSender, @Arg(greedy = true, completer = "merge") arguments: String?) = run("merge", sender, arguments)

    @Completer("merge")
    fun mergeWords(sender: CommandSender, typed: String): List<String> = complete("merge", sender, typed)

    @Sub(value = "export|exp [arguments]", help = "Export player inventory data to JSON", helpKey = "description-export")
    @Permission("ashlar.inventories.admin.export")
    suspend fun export(sender: CommandSender, @Arg(greedy = true, completer = "export") arguments: String?) = run("export", sender, arguments)

    @Completer("export")
    fun exportWords(sender: CommandSender, typed: String): List<String> = complete("export", sender, typed)

    @Sub(value = "importjson|impjson|jsonimport [arguments]", help = "Import player inventory data from JSON", helpKey = "description-importjson")
    @Permission("ashlar.inventories.admin.import")
    suspend fun importjson(sender: CommandSender, @Arg(greedy = true, completer = "importjson") arguments: String?) = run("importjson", sender, arguments)

    @Completer("importjson")
    fun importjsonWords(sender: CommandSender, typed: String): List<String> = complete("importjson", sender, typed)

    @Sub(value = "bulk [arguments]", help = "Perform bulk operations on inventories", helpKey = "description-bulk")
    @Permission("ashlar.inventories.admin.bulk")
    suspend fun bulk(sender: CommandSender, @Arg(greedy = true, completer = "bulk") arguments: String?) = run("bulk", sender, arguments)

    @Completer("bulk")
    fun bulkWords(sender: CommandSender, typed: String): List<String> = complete("bulk", sender, typed)

    @Sub(value = "audit [arguments]", help = "View and search audit logs", helpKey = "description-audit")
    @Permission("ashlar.inventories.admin.audit")
    suspend fun audit(sender: CommandSender, @Arg(greedy = true, completer = "audit") arguments: String?) = run("audit", sender, arguments)

    @Completer("audit")
    fun auditWords(sender: CommandSender, typed: String): List<String> = complete("audit", sender, typed)

    @Sub(value = "stats|metrics|statistics [arguments]", help = "View plugin statistics", helpKey = "description-stats")
    @Permission("ashlar.inventories.admin.stats")
    suspend fun stats(sender: CommandSender, @Arg(greedy = true, completer = "stats") arguments: String?) = run("stats", sender, arguments)

    @Completer("stats")
    fun statsWords(sender: CommandSender, typed: String): List<String> = complete("stats", sender, typed)

    @Sub(value = "expiration|expire|cleanup [arguments]", help = "Manage player data expiration", helpKey = "description-expiration")
    @Permission("ashlar.inventories.admin.expiration")
    suspend fun expiration(sender: CommandSender, @Arg(greedy = true, completer = "expiration") arguments: String?) = run("expiration", sender, arguments)

    @Completer("expiration")
    fun expirationWords(sender: CommandSender, typed: String): List<String> = complete("expiration", sender, typed)

    @Sub(value = "tempgroup|tg|tempg [arguments]", help = "Manage temporary group assignments", helpKey = "description-tempgroup")
    @Permission("ashlar.inventories.admin.tempgroup")
    suspend fun tempgroup(sender: CommandSender, @Arg(greedy = true, completer = "tempgroup") arguments: String?) = run("tempgroup", sender, arguments)

    @Completer("tempgroup")
    fun tempgroupWords(sender: CommandSender, typed: String): List<String> = complete("tempgroup", sender, typed)

    @Sub(value = "changelog [arguments]", help = "Show the recent Ashlar Inventories releases", helpKey = "description-changelog")
    @Permission("ashlar.inventories.changelog")
    @Feature("changelog", setting = ["service.enabled", "service.changelog"])
    suspend fun changelog(sender: CommandSender, @Arg(greedy = true, completer = "changelog") arguments: String?) = run("changelog", sender, arguments)

    @Completer("changelog")
    fun changelogWords(sender: CommandSender, typed: String): List<String> = complete("changelog", sender, typed)

    @Sub(value = "language [arguments]", help = "Download a translation of the messages", helpKey = "description-language")
    @Permission("ashlar.inventories.language")
    @Feature("language", setting = ["service.enabled", "service.languages"])
    suspend fun language(sender: CommandSender, @Arg(greedy = true, completer = "language") arguments: String?) = run("language", sender, arguments)

    @Completer("language")
    fun languageWords(sender: CommandSender, typed: String): List<String> = complete("language", sender, typed)

    @Sub(value = "report [arguments]", help = "Send the last error to the Ashlar Inventories author (you see it first)", helpKey = "description-report")
    @Permission("ashlar.inventories.report")
    @Feature("report", setting = ["service.enabled", "service.reports"])
    suspend fun report(sender: CommandSender, @Arg(greedy = true, completer = "report") arguments: String?) = run("report", sender, arguments)

    @Completer("report")
    fun reportWords(sender: CommandSender, typed: String): List<String> = complete("report", sender, typed)

    private suspend fun run(name: String, sender: CommandSender, arguments: String?) {
        body.commandManager.run(name, sender, CommandManager.words(arguments))
    }

    private fun complete(name: String, sender: CommandSender, typed: String): List<String> =
        body.commandManager.complete(name, sender, CommandManager.typedWords(typed))
}
