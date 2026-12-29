package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import kotlinx.coroutines.future.await
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.pcxapi.PluginInfo

/**
 * `/ashinv changelog`: the recent Ashlar Inventories releases, from the PCX service's last answer, or
 * asked for now when there is none yet. Behind `service.changelog`.
 */
class ChangelogCommand : Subcommand {

    override val name = "changelog"
    override val permission = "ashlar.inventories.changelog"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-changelog")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-changelog")

    override fun isEnabled(plugin: PluginContext): Boolean = plugin.configManager.mainConfig.service.changelogOn

    override fun offSwitch(plugin: PluginContext): String? =
        plugin.configManager.mainConfig.service.let { it.offSwitch("changelog", it.changelog) }

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        if (args.isNotEmpty()) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }
        val client = plugin.serviceManager.pcxService.client
        // The HTTP client answers on its own thread; this resumes on the sender's.
        val info = client.info() ?: client.fetch().await()
        if (info == null) {
            messages.send(sender, "service-unreachable", "error" to "no answer")
            return true
        }
        show(plugin, sender, info)
        return true
    }

    private fun show(plugin: PluginContext, sender: CommandSender, info: PluginInfo) {
        val messages = plugin.serviceManager.messageService
        @Suppress("DEPRECATION")
        messages.send(sender, "changelog-header", "version" to plugin.plugin.description.version)
        if (info.changelog.isEmpty()) {
            messages.send(sender, "changelog-empty")
            return
        }
        for (release in info.changelog.take(RELEASES)) {
            messages.sendRaw(sender, "changelog-release", "version" to release.version, "date" to (release.date ?: ""))
            for (note in release.notes) {
                messages.sendRaw(sender, "changelog-note", "note" to note)
            }
        }
    }

    companion object {
        /** Releases the command lists. */
        const val RELEASES = 5
    }
}
