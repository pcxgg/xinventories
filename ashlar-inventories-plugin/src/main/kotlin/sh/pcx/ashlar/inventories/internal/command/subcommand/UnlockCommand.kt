package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.PluginContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command to unlock player inventories.
 * Usage: /ashinv unlock <player>
 */
class UnlockCommand : Subcommand {

    override val name = "unlock"
    override val aliases = listOf("unfreeze")
    override val permission = "ashlar.inventories.command.lock"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-unlock")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-unlock")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val lockingService = plugin.serviceManager.lockingService
        val config = plugin.configManager.mainConfig.locking

        if (!config.enabled) {
            messages.sendRaw(sender, "lock-disabled")
            return true
        }

        if (args.isEmpty()) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }

        val targetName = args[0]
        val target = PlayerLookup.find(plugin, targetName)

        if (target == null) {
            messages.sendRaw(sender, "lock-player-not-found", "player" to targetName)
            return true
        }

        // Check if locked
        if (!lockingService.isLocked(target.uniqueId)) {
            messages.sendRaw(sender, "unlock-not-locked", "player" to (target.name ?: targetName))
            return true
        }

        // Unlock
        val success = lockingService.unlockInventory(target.uniqueId, by = sender)

        if (success) {
            messages.sendRaw(sender, "unlock-unlocked", "player" to (target.name ?: targetName))

            // Notify the unlocked player if online
            target.player?.let { onlineTarget ->
                messages.sendRaw(onlineTarget, "unlock-notify")
            }
        } else {
            messages.sendRaw(sender, "unlock-failed")
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        if (args.size != 1) return emptyList()

        val lockingService = plugin.serviceManager.lockingService
        val lockedPlayers = lockingService.getLockedPlayers()
            .mapNotNull { Bukkit.getOfflinePlayer(it.playerUuid).name }

        return lockedPlayers.filter { it.lowercase().startsWith(args[0].lowercase()) }
    }
}
