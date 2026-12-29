package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Reloads the plugin configuration.
 */
class ReloadCommand : Subcommand {

    override val name = "reload"
    override val permission = "ashlar.inventories.command.reload"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-reload")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-reload")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val serviceManager = plugin.serviceManager
        val messages = serviceManager.messageService

        val success = plugin.reload()

        if (success) {
            messages.send(sender, "reloaded")
        } else {
            messages.send(sender, "reload-failed")
            plugin.configManager.problems.forEach { messages.sendRaw(sender, "reload-problem", "problem" to it) }
            // A failed reload keeps the settings in force; never move storage on a partial one.
            return true
        }

        // storage.type / storage.sqlite / storage.mysql changes (e.g. after /ashinv convert) take
        // effect here instead of silently waiting for a restart.
        try {
            val configured = plugin.configManager.mainConfig.storage.type
            val previous = withContext(Dispatchers.IO) { serviceManager.storageService.switchToConfiguredBackend() }
            if (previous != null) {
                messages.sendRaw(sender, "reload-storage-switched", "previous" to previous.toString(), "configured" to configured.toString())
            }
        } catch (e: Exception) {
            Logging.error("Could not switch the storage backend", e)
            messages.sendRaw(sender, "reload-storage-switch-failed", "error" to messages.describe(sender, e))
        }

        return true
    }
}
