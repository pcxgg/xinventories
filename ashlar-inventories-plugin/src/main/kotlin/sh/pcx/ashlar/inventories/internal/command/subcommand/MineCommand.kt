package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import kotlinx.coroutines.withContext
import org.bukkit.GameMode
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.menu.MineGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SelfViewGUI
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService.Result
import sh.pcx.ashlar.inventories.internal.storage.LoadResult

/**
 * A player's own inventories (`self-service` in config.yml):
 * - `/ashinv mine`: the menu of everything a player can do with their own inventories.
 * - `/ashinv mine view <group>`: look at what they have stored in another group (read-only menu).
 * - `/ashinv mine death`: get back what they lost at their last death (see [DeathRestoreService]).
 */
class MineCommand : Subcommand {

    override val name = "mine"
    override val aliases = listOf("my")
    override val permission = "ashlar.inventories.command.mine"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-mine")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-mine")
    override val playerOnly = true

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val player = sender as Player
        val messages = plugin.serviceManager.messageService
        when (args.firstOrNull()?.lowercase()) {
            "view" -> {
                val group = args.getOrNull(1) ?: return usage(plugin, player)
                view(plugin, player, group)
            }
            "death" -> {
                if (!player.hasPermission(DeathRestoreService.PERMISSION)) {
                    messages.send(player, "no-permission")
                    return true
                }
                restoreDeath(plugin, player)
            }
            null -> withContext(plugin.dispatcherFor(player)) { MineGUI(plugin, player).open(player) }
            else -> usage(plugin, player)
        }
        return true
    }

    private fun usage(plugin: PluginContext, player: Player): Boolean {
        val messages = plugin.serviceManager.messageService
        messages.send(player, "self-view-usage")
        messages.sendRaw(player, "self-view-groups", "groups" to MineGUI.otherGroups(plugin, player).joinToString(", "))
        return true
    }


    private suspend fun view(plugin: PluginContext, player: Player, groupName: String) {
        val messages = plugin.serviceManager.messageService
        if (!plugin.configManager.mainConfig.selfService.viewEnabled) {
            messages.send(player, "self-service-disabled")
            return
        }
        val group = plugin.serviceManager.groupService.getGroup(groupName)
        if (group == null) {
            messages.send(player, "group-not-found", "group" to groupName)
            return
        }
        if (plugin.serviceManager.inventoryService.getCurrentGroup(player) == group.name) {
            messages.send(player, "self-view-current", "group" to group.name)
            return
        }
        // Creative players could copy what they see into their own inventory.
        if (player.gameMode == GameMode.CREATIVE) {
            messages.send(player, "self-view-creative")
            return
        }
        val result = plugin.serviceManager.storageService.loadPlayerDataResult(player.uniqueId, group.name, player.gameMode)
        withContext(plugin.dispatcherFor(player)) {
            if (!player.isOnline) return@withContext
            val data = when (result) {
                is LoadResult.Failed -> return@withContext messages.send(player, "self-view-unreadable", "group" to group.name)
                else -> result.dataOrNull
            }
            if (data == null || data.mainInventory.isEmpty() && data.armorInventory.isEmpty() && data.offhand == null) {
                messages.send(player, "self-view-empty", "group" to group.name)
                return@withContext
            }
            if (player.gameMode == GameMode.CREATIVE) return@withContext messages.send(player, "self-view-creative")
            val title = Words.of("self-view-title", "group" to group.name)
            SelfViewGUI(plugin, title, data).open(player)
        }
    }

    private suspend fun restoreDeath(plugin: PluginContext, player: Player) {
        val messages = plugin.serviceManager.messageService
        val outcome = withContext(plugin.dispatcherFor(player)) { plugin.serviceManager.deathRestoreService.restore(player) }
        val value = outcome.value
        val cost = formatCost(outcome.cost)
        when (outcome.result) {
            Result.DISABLED -> messages.send(player, "self-service-disabled")
            Result.NOTHING_TO_RESTORE -> messages.send(player, "self-death-none")
            Result.TOO_OLD -> messages.send(player, "self-death-too-old")
            Result.OTHER_GROUP -> messages.send(player, "self-death-other-group", "group" to value)
            Result.COOLDOWN -> messages.send(player, "self-death-cooldown", "seconds" to value)
            Result.NO_SPACE -> messages.send(player, "self-death-no-space", "count" to value)
            Result.NO_ECONOMY -> messages.send(player, "self-death-no-economy")
            Result.CANNOT_PAY -> messages.send(player, "self-death-cannot-pay", "cost" to cost)
            Result.NOTHING_LEFT -> messages.send(player, "self-death-nothing-left")
            Result.NOT_RECORDED -> messages.send(player, "self-death-not-recorded")
            Result.RESTORED -> {
                messages.send(player, "self-death-restored", "count" to value)
                if (outcome.cost > 0) messages.sendRaw(player, "self-death-paid", "cost" to cost)
            }
        }
    }

    private fun formatCost(cost: Double): String =
        if (cost == Math.floor(cost)) cost.toLong().toString() else String.format(java.util.Locale.ROOT, "%.2f", cost)

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        val player = sender as? Player ?: return emptyList()
        return when (args.size) {
            1 -> listOf("view", "death").filter { it.startsWith(args[0], ignoreCase = true) }
            2 -> if (args[0].equals("view", ignoreCase = true)) {
                MineGUI.otherGroups(plugin, player).filter { it.startsWith(args[1], ignoreCase = true) }
            } else emptyList()
            else -> emptyList()
        }
    }
}
