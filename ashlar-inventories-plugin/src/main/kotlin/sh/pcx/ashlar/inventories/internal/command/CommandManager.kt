package sh.pcx.ashlar.inventories.internal.command

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * The subcommands of 1.x by name; [InventoriesCommand] is the command itself.
 */
class CommandManager(private val plugin: PluginContext) {

    private val subcommands = mutableMapOf<String, Subcommand>()
    private val aliases = mutableMapOf<String, String>()

    fun initialize() {
        // Register all subcommands
        registerSubcommand(ReloadCommand())
        registerSubcommand(SaveCommand())
        registerSubcommand(LoadCommand())
        registerSubcommand(GroupCommand())
        registerSubcommand(WorldCommand())
        registerSubcommand(PatternCommand())
        registerSubcommand(CacheCommand())
        registerSubcommand(BackupCommand())
        registerSubcommand(ConvertCommand())
        registerSubcommand(ItemFormatCommand())
        registerSubcommand(DebugCommand())
        registerSubcommand(StatusCommand())
        registerSubcommand(GUICommand())
        registerSubcommand(SyncCommand())

        // Data Foundation commands
        registerSubcommand(HistoryCommand())
        registerSubcommand(RestoreCommand())
        registerSubcommand(SnapshotCommand())
        registerSubcommand(DeathsCommand())

        // Content Control commands
        registerSubcommand(TemplateCommand())
        registerSubcommand(RestrictCommand())
        registerSubcommand(VaultCommand())
        registerSubcommand(ResetCommand())

        // Advanced Groups commands
        registerSubcommand(ConditionsCommand())
        registerSubcommand(WhoamiCommand())
        registerSubcommand(ReturnCommand())
        registerSubcommand(MineCommand())
        registerSubcommand(LockCommand())
        registerSubcommand(UnlockCommand())

        // External Integrations commands
        registerSubcommand(BalanceCommand(
            plugin.serviceManager.economyService,
            plugin.serviceManager.groupService
        ))
        registerSubcommand(ImportCommand(plugin.serviceManager.importService))

        // Quality of Life commands
        registerSubcommand(MergeCommand())
        registerSubcommand(ExportCommand())
        registerSubcommand(ImportJsonCommand())

        // Admin Tools commands
        registerSubcommand(BulkCommand())
        registerSubcommand(AuditCommand())
        registerSubcommand(StatsCommand())

        // Advanced Features commands
        registerSubcommand(ExpirationCommand())
        registerSubcommand(TempGroupCommand())

        // PCX service (api.pcx.sh), each behind its switch under service: in config.yml
        registerSubcommand(ChangelogCommand())
        registerSubcommand(LanguageCommand())
        registerSubcommand(ReportCommand())
    }

    private fun registerSubcommand(subcommand: Subcommand) {
        subcommands[subcommand.name.lowercase()] = subcommand

        // Register aliases
        subcommand.aliases.forEach { alias ->
            aliases[alias.lowercase()] = subcommand.name.lowercase()
        }
    }

    fun getSubcommand(name: String): Subcommand? {
        val key = name.lowercase()
        return subcommands[key] ?: aliases[key]?.let { subcommands[it] }
    }

    fun getAllSubcommands(): Collection<Subcommand> = subcommands.values

    fun getSubcommandNames(): Set<String> = subcommands.keys

    fun shutdown() {
        subcommands.clear()
        aliases.clear()
    }

    /**
     * Runs the subcommand [name] for [sender], who has its permission, and tells them when it
     * fails. Starts on the sender's thread.
     */
    suspend fun run(name: String, sender: CommandSender, args: Array<String>) {
        val messages = plugin.serviceManager.messageService
        val subcommand = getSubcommand(name)?.takeIf { it.isEnabled(plugin) }
            ?: return messages.send(sender, "unknown-command", "command" to name)
        // Player-only subcommands cast the sender to Player, so console and command blocks stop here.
        if (subcommand.playerOnly && sender !is Player) return messages.send(sender, "player-only")
        try {
            // On the sender's thread or, for one that leaves meanwhile, the global one, as in 1.x.
            withContext(plugin.dispatcherForSender(sender)) { subcommand.execute(plugin, sender, args) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StorageUnavailableException) {
            // Protected mode: say so, rather than "no data" or a generic error.
            messages.send(sender, "storage-unavailable-command", "reason" to plugin.serviceManager.storageService.unavailableReason())
        } catch (e: Exception) {
            Logging.error("/ashinv $name failed", e)
            messages.send(sender, "command-error")
        }
    }

    /** What can follow in the last of [args]. */
    fun complete(name: String, sender: CommandSender, args: Array<String>): List<String> =
        getSubcommand(name)?.takeIf { it.isEnabled(plugin) }?.tabComplete(plugin, sender, args) ?: emptyList()

    companion object {
        private val spaces = Regex(" +")

        /** The words of a command line after the subcommand. */
        fun words(line: String?): Array<String> =
            line?.trim()?.takeIf { it.isNotEmpty() }?.split(spaces)?.toTypedArray() ?: emptyArray()

        /** The words typed so far; the last one, still being typed, may be empty. */
        fun typedWords(typed: String): Array<String> = typed.trimStart().split(spaces).toTypedArray()
    }
}
