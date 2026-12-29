package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command for managing per-group economy balances.
 *
 * Usage:
 * - /ashinv balance <player> [group] - View balance
 * - /ashinv balance <player> set <group> <amount> - Set balance
 * - /ashinv balance <player> transfer <from> <to> <amount> - Transfer between groups
 */
class BalanceCommand(
    private val economyService: EconomyService,
    private val groupService: GroupService
) : Subcommand {

    override val name = "balance"
    override val aliases = listOf("bal", "money")
    override val permission = "ashlar.inventories.command.balance"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-balance")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-balance")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService

        if (!economyService.isEnabled()) {
            messages.send(sender, "economy-disabled")
            return true
        }

        if (args.isEmpty()) {
            // Show own balance if player
            if (sender is Player) {
                showBalance(sender, sender, null, messages)
                return true
            }
            messages.sendRaw(sender, "balance-usage", "usage" to usage(messages, sender))
            return true
        }

        // First arg is either a player name or subcommand
        val firstArg = args[0].lowercase()

        when (firstArg) {
            "set" -> {
                if (args.size < 4) {
                    messages.sendRaw(sender, "balance-set-usage")
                    return true
                }
                return handleSet(plugin, sender, args.drop(1).toTypedArray(), messages)
            }
            "transfer" -> {
                if (args.size < 5) {
                    messages.sendRaw(sender, "balance-transfer-usage")
                    return true
                }
                return handleTransfer(plugin, sender, args.drop(1).toTypedArray(), messages)
            }
            else -> {
                // First arg is player name
                val target = PlayerLookup.find(plugin, args[0])
                if (target == null) {
                    messages.send(sender, "player-not-found", "player" to args[0])
                    return true
                }

                // Check for nested subcommand
                if (args.size >= 2) {
                    when (args[1].lowercase()) {
                        "set" -> {
                            if (args.size < 4) {
                                messages.sendRaw(sender, "balance-player-set-usage")
                                return true
                            }
                            return handleSetForPlayer(sender, target.uniqueId, args.drop(2).toTypedArray(), messages)
                        }
                        "transfer" -> {
                            if (args.size < 5) {
                                messages.sendRaw(sender, "balance-player-transfer-usage")
                                return true
                            }
                            return handleTransferForPlayer(sender, target.uniqueId, args.drop(2).toTypedArray(), messages)
                        }
                        else -> {
                            // Second arg is group name
                            val group = args[1]
                            if (groupService.getGroup(group) == null) {
                                messages.send(sender, "group-not-found", "group" to group)
                                return true
                            }
                            showBalance(sender, target, group, messages)
                            return true
                        }
                    }
                }

                // Show all balances for player
                showBalance(sender, target, null, messages)
                return true
            }
        }
    }

    private suspend fun showBalance(
        sender: CommandSender,
        target: org.bukkit.OfflinePlayer,
        group: String?,
        messages: sh.pcx.ashlar.inventories.internal.service.MessageService
    ) {
        val isSelf = sender is Player && sender.uniqueId == target.uniqueId

        if (group != null) {
            // Show specific group balance
            val balance = economyService.getBalanceAsync(target.uniqueId, group)
            if (isSelf) {
                messages.sendRaw(sender, "balance-own-group", "amount" to formatCurrency(balance), "group" to group)
            } else {
                messages.sendRaw(sender, "balance-player-group", "player" to target.name.toString(), "group" to group, "amount" to formatCurrency(balance))
            }
        } else {
            // Show all balances
            val balances = economyService.getAllBalancesAsync(target.uniqueId)

            if (balances.isEmpty()) {
                messages.sendRaw(sender, "balance-none")
                return
            }

            if (isSelf) {
                messages.sendRaw(sender, "balance-own-header")
            } else {
                messages.sendRaw(sender, "balance-player-header", "player" to target.name.toString())
            }

            balances.forEach { (groupName, balance) ->
                messages.sendRaw(sender, "balance-entry", "group" to groupName, "amount" to formatCurrency(balance))
            }

            val total = balances.values.sum()
            messages.sendRaw(sender, "balance-total", "amount" to formatCurrency(total))
        }
    }

    private suspend fun handleSet(
        plugin: PluginContext,
        sender: CommandSender,
        args: Array<String>,
        messages: sh.pcx.ashlar.inventories.internal.service.MessageService
    ): Boolean {
        if (!sender.hasPermission("ashlar.inventories.command.balance.set")) {
            messages.send(sender, "no-permission")
            return true
        }

        // args: player, group, amount
        val target = PlayerLookup.find(plugin, args[0])
        if (target == null) {
            messages.send(sender, "player-not-found", "player" to args[0])
            return true
        }

        return handleSetForPlayer(sender, target.uniqueId, args.drop(1).toTypedArray(), messages)
    }

    private fun handleSetForPlayer(
        sender: CommandSender,
        targetUuid: java.util.UUID,
        args: Array<String>,
        messages: sh.pcx.ashlar.inventories.internal.service.MessageService
    ): Boolean {
        if (!sender.hasPermission("ashlar.inventories.command.balance.set")) {
            messages.send(sender, "no-permission")
            return true
        }

        // args: group, amount
        val group = args[0]
        val amount = args.getOrNull(1)?.toDoubleOrNull()

        if (groupService.getGroup(group) == null) {
            messages.send(sender, "group-not-found", "group" to group)
            return true
        }

        if (amount == null || amount < 0) {
            messages.sendRaw(sender, "balance-invalid-amount")
            return true
        }

        val target = Bukkit.getOfflinePlayer(targetUuid)
        val success = economyService.setBalance(targetUuid, group, amount)

        if (success) {
            messages.sendRaw(sender, "balance-set", "player" to target.name.toString(), "group" to group, "amount" to formatCurrency(amount))
        } else {
            messages.sendRaw(sender, "balance-set-failed")
        }

        return true
    }

    private suspend fun handleTransfer(
        plugin: PluginContext,
        sender: CommandSender,
        args: Array<String>,
        messages: sh.pcx.ashlar.inventories.internal.service.MessageService
    ): Boolean {
        if (!sender.hasPermission("ashlar.inventories.command.balance.transfer")) {
            messages.send(sender, "no-permission")
            return true
        }

        // args: player, from, to, amount
        val target = PlayerLookup.find(plugin, args[0])
        if (target == null) {
            messages.send(sender, "player-not-found", "player" to args[0])
            return true
        }

        return handleTransferForPlayer(sender, target.uniqueId, args.drop(1).toTypedArray(), messages)
    }

    private fun handleTransferForPlayer(
        sender: CommandSender,
        targetUuid: java.util.UUID,
        args: Array<String>,
        messages: sh.pcx.ashlar.inventories.internal.service.MessageService
    ): Boolean {
        if (!sender.hasPermission("ashlar.inventories.command.balance.transfer")) {
            messages.send(sender, "no-permission")
            return true
        }

        // args: from, to, amount
        val fromGroup = args[0]
        val toGroup = args[1]
        val amount = args.getOrNull(2)?.toDoubleOrNull()

        if (groupService.getGroup(fromGroup) == null) {
            messages.send(sender, "group-not-found", "group" to fromGroup)
            return true
        }

        if (groupService.getGroup(toGroup) == null) {
            messages.send(sender, "group-not-found", "group" to toGroup)
            return true
        }

        if (amount == null || amount <= 0) {
            messages.sendRaw(sender, "balance-invalid-amount")
            return true
        }

        val target = Bukkit.getOfflinePlayer(targetUuid)
        val success = economyService.transfer(targetUuid, fromGroup, toGroup, amount)

        if (success) {
            messages.sendRaw(sender, "balance-transferred", "amount" to formatCurrency(amount), "from" to fromGroup, "to" to toGroup, "player" to target.name.toString())
        } else {
            messages.sendRaw(sender, "balance-transfer-failed")
        }

        return true
    }

    private fun formatCurrency(amount: Double): String {
        return String.format("$%.2f", amount)
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> {
                // Player names or subcommands
                val completions = mutableListOf("set", "transfer")
                completions.addAll(Bukkit.getOnlinePlayers().map { it.name })
                completions.filter { it.lowercase().startsWith(args[0].lowercase()) }
            }
            2 -> {
                when (args[0].lowercase()) {
                    "set", "transfer" -> {
                        // Player name
                        Bukkit.getOnlinePlayers().map { it.name }
                            .filter { it.lowercase().startsWith(args[1].lowercase()) }
                    }
                    else -> {
                        // Group name or subcommands for player
                        val completions = mutableListOf("set", "transfer")
                        completions.addAll(groupService.getAllGroups().map { it.name })
                        completions.filter { it.lowercase().startsWith(args[1].lowercase()) }
                    }
                }
            }
            3 -> {
                when (args[0].lowercase()) {
                    "set" -> {
                        // Group name
                        groupService.getAllGroups().map { it.name }
                            .filter { it.lowercase().startsWith(args[2].lowercase()) }
                    }
                    "transfer" -> {
                        // From group
                        groupService.getAllGroups().map { it.name }
                            .filter { it.lowercase().startsWith(args[2].lowercase()) }
                    }
                    else -> {
                        when (args[1].lowercase()) {
                            "set" -> {
                                groupService.getAllGroups().map { it.name }
                                    .filter { it.lowercase().startsWith(args[2].lowercase()) }
                            }
                            "transfer" -> {
                                groupService.getAllGroups().map { it.name }
                                    .filter { it.lowercase().startsWith(args[2].lowercase()) }
                            }
                            else -> emptyList()
                        }
                    }
                }
            }
            4 -> {
                when (args[0].lowercase()) {
                    "set" -> listOf("100", "1000", "10000")
                    "transfer" -> {
                        // To group
                        groupService.getAllGroups().map { it.name }
                            .filter { it.lowercase().startsWith(args[3].lowercase()) }
                    }
                    else -> {
                        when (args[1].lowercase()) {
                            "set" -> listOf("100", "1000", "10000")
                            "transfer" -> {
                                groupService.getAllGroups().map { it.name }
                                    .filter { it.lowercase().startsWith(args[3].lowercase()) }
                            }
                            else -> emptyList()
                        }
                    }
                }
            }
            5 -> {
                when (args[0].lowercase()) {
                    "transfer" -> listOf("100", "1000", "10000")
                    else -> {
                        if (args[1].lowercase() == "transfer") {
                            listOf("100", "1000", "10000")
                        } else {
                            emptyList()
                        }
                    }
                }
            }
            else -> emptyList()
        }
    }
}
