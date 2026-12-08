package sh.pcx.xinventories.internal.command.subcommand

import sh.pcx.xinventories.PluginContext
import org.bukkit.command.CommandSender

/**
 * Base interface for all subcommands.
 */
interface Subcommand {

    /**
     * The name of the subcommand.
     */
    val name: String

    /**
     * Aliases for this subcommand.
     */
    val aliases: List<String> get() = emptyList()

    /**
     * Permission required to use this subcommand.
     */
    val permission: String

    /**
     * Usage string for this subcommand.
     */
    val usage: String

    /**
     * Description of this subcommand.
     */
    val description: String

    /**
     * Whether this command can only be run by players.
     */
    val playerOnly: Boolean get() = false

    /**
     * Executes the subcommand.
     *
     * @param plugin The plugin instance
     * @param sender The command sender
     * @param args The arguments (excluding the subcommand name)
     * @return true if the command was handled
     */
    suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean

    /**
     * Provides tab completions for this subcommand.
     *
     * @param plugin The plugin instance
     * @param sender The command sender
     * @param args The arguments (excluding the subcommand name)
     * @return List of completions
     */
    fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> = emptyList()

    /**
     * Whether the feature behind this subcommand is switched on. A subcommand whose feature is
     * switched off in config.yml is not run, listed or completed; typed, it counts as missing
     * unless [offSwitch] names the switch.
     */
    fun isEnabled(plugin: PluginContext): Boolean = true

    /**
     * While [isEnabled] is false because of a switch the admin should be told about: that switch
     * (for example `service.changelog`), so the command can name it instead of counting as
     * missing. Null for a command that is simply not there.
     */
    fun offSwitch(plugin: PluginContext): String? = null

    /**
     * Checks if the sender has permission to use this subcommand.
     */
    fun hasPermission(sender: CommandSender): Boolean = sender.hasPermission(permission)
}
