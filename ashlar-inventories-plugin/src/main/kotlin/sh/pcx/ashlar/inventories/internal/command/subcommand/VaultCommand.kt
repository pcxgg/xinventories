package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.ConfiscationVault
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.menu.ConfiscationVaultGUI

/**
 * Command for accessing the confiscation vault.
 *
 * Usage:
 * - /ashinv vault - View your confiscated items
 * - /ashinv vault <player> - View another player's confiscated items (admin)
 * - /ashinv vault claim - Claim all your confiscated items
 * - /ashinv vault claim <player> - Claim all confiscated items for a player (admin)
 */
class VaultCommand : Subcommand {

    override val name = "vault"
    override val aliases = listOf("confiscated", "confiscation")
    override val permission = "ashlar.inventories.command.vault"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-vault")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-vault")
    override val playerOnly = true

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val player = sender as Player
        val messages = plugin.serviceManager.messageService
        val restrictionService = plugin.serviceManager.restrictionService

        when {
            args.isEmpty() -> {
                // View own vault
                ConfiscationVaultGUI(plugin, player.uniqueId, player.name, false).open(player)
            }

            args[0].equals("claim", ignoreCase = true) -> {
                if (args.size > 1) {
                    // Claim for another player (admin)
                    if (!player.hasPermission("ashlar.inventories.command.vault.others")) {
                        messages.send(sender, "no-permission")
                        return true
                    }

                    val targetName = args[1]
                    val targetPlayer = Bukkit.getPlayer(targetName)
                    if (targetPlayer == null) {
                        messages.send(sender, "player-not-found", "player" to targetName)
                        return true
                    }

                    reportClaim(messages, player, targetPlayer, restrictionService.claimConfiscated(targetPlayer))
                } else {
                    reportClaim(messages, player, player, restrictionService.claimConfiscated(player))
                }
            }

            args[0].equals("count", ignoreCase = true) -> {
                val targetUuid = if (args.size > 1 && player.hasPermission("ashlar.inventories.command.vault.others")) {
                    val targetPlayer = PlayerLookup.find(plugin, args[1])
                    if (targetPlayer == null) {
                        messages.send(sender, "player-not-found", "player" to args[1])
                        return true
                    }
                    targetPlayer.uniqueId
                } else {
                    player.uniqueId
                }

                val count = restrictionService.getConfiscatedItemCount(targetUuid)
                if (targetUuid == player.uniqueId) {
                    messages.sendRaw(player, "vault-count-self", "count" to count.toString())
                } else {
                    messages.sendRaw(player, "vault-count-other", "player" to args[1], "count" to count.toString())
                }
            }

            else -> {
                // View another player's vault (admin)
                if (!player.hasPermission("ashlar.inventories.command.vault.others")) {
                    messages.send(sender, "no-permission")
                    return true
                }

                val targetName = args[0]
                val targetPlayer = PlayerLookup.find(plugin, targetName)

                if (targetPlayer == null) {
                    messages.send(sender, "player-not-found", "player" to targetName)
                    return true
                }

                ConfiscationVaultGUI(
                    plugin,
                    targetPlayer.uniqueId,
                    targetPlayer.name ?: targetName,
                    true
                ).open(player)
            }
        }

        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> {
                val completions = mutableListOf("claim", "count")
                if (sender.hasPermission("ashlar.inventories.command.vault.others")) {
                    completions.addAll(Bukkit.getOnlinePlayers().map { it.name })
                }
                completions.filter { it.lowercase().startsWith(args[0].lowercase()) }
            }
            2 -> {
                if ((args[0].equals("claim", ignoreCase = true) || args[0].equals("count", ignoreCase = true))
                    && sender.hasPermission("ashlar.inventories.command.vault.others")) {
                    Bukkit.getOnlinePlayers().map { it.name }
                        .filter { it.lowercase().startsWith(args[1].lowercase()) }
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }
    }
}

/** Tells [reader] what a claim of [owner]'s vault items did. */
internal fun reportClaim(messages: MessageService, reader: Player, owner: Player, claim: ConfiscationVault.Claim) = when (claim) {
    ConfiscationVault.Claim.NotNow -> messages.sendRaw(reader, "vault-not-now")
    is ConfiscationVault.Claim.Given -> {
        val count = claim.items.size.toString()
        when {
            claim.items.isEmpty() && claim.left == 0 -> messages.sendRaw(reader, "vault-nothing")
            claim.items.isEmpty() -> Unit
            reader == owner -> messages.sendRaw(reader, "vault-claimed", "count" to count)
            else -> messages.sendRaw(reader, "vault-claimed-for", "count" to count, "player" to owner.name)
        }
        if (claim.left > 0) messages.sendRaw(reader, "vault-kept", "count" to claim.left.toString()) else Unit
    }
}
