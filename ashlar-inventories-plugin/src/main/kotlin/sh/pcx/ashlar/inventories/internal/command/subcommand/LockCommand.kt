package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.InventoryLock
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Duration
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Command to lock player inventories.
 * Usage: /ashinv lock <player> [reason] [duration]
 *        /ashinv lock list
 *        /ashinv lock status <player>
 */
class LockCommand : Subcommand {

    override val name = "lock"
    override val aliases = listOf("freeze")
    override val permission = "ashlar.inventories.command.lock"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-lock")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-lock")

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

        when (args[0].lowercase()) {
            "list" -> {
                // List all locked players
                val locks = lockingService.getLockedPlayers()

                if (locks.isEmpty()) {
                    messages.sendRaw(sender, "lock-list-none")
                    return true
                }

                messages.sendRaw(sender, "lock-list-header", "count" to locks.size.toString())

                for (lock in locks) {
                    val playerName = Bukkit.getOfflinePlayer(lock.playerUuid).name ?: lock.playerUuid.toString()
                    val lockedByName = lock.lockedBy?.let { Bukkit.getOfflinePlayer(it).name }
                        ?: messages.getRawFor(sender, "lock-by-system")

                    messages.sendRaw(sender, "lock-list-entry",
                        "player" to playerName, "by" to lockedByName, "time" to lock.getRemainingTimeString())

                    lock.reason?.let { reason ->
                        messages.sendRaw(sender, "lock-list-reason", "reason" to reason)
                    }
                }

                return true
            }

            "status" -> {
                // Check status of a specific player
                if (args.size < 2) {
                    messages.send(sender, "invalid-syntax", "usage" to messages.getRawFor(sender, "usage-lock-status"))
                    return true
                }

                val targetName = args[1]
                val target = PlayerLookup.find(plugin, targetName)

                if (target == null) {
                    messages.sendRaw(sender, "lock-player-not-found", "player" to targetName)
                    return true
                }

                val lock = lockingService.getLock(target.uniqueId)

                if (lock == null) {
                    messages.sendRaw(sender, "lock-status-unlocked", "player" to (target.name ?: targetName))
                } else {
                    val lockedByName = lock.lockedBy?.let { Bukkit.getOfflinePlayer(it).name }
                        ?: messages.getRawFor(sender, "lock-by-system")

                    messages.sendRaw(sender, "lock-status-locked",
                        "player" to (target.name ?: targetName), "by" to lockedByName,
                        "time" to lock.getRemainingTimeString(), "scope" to lock.scope.name)

                    lock.reason?.let { reason ->
                        messages.sendRaw(sender, "lock-reason", "reason" to reason)
                    }
                }

                return true
            }

            else -> {
                // Lock a player: /ashinv lock <player> [reason] [duration]
                val targetName = args[0]
                val target = PlayerLookup.find(plugin, targetName)

                if (target == null) {
                    messages.sendRaw(sender, "lock-player-not-found", "player" to targetName)
                    return true
                }

                // Check if already locked
                if (lockingService.isLocked(target.uniqueId)) {
                    messages.sendRaw(sender, "lock-already-locked", "player" to (target.name ?: targetName))
                    return true
                }

                // Parse optional arguments
                var reason: String? = null
                var duration: Duration? = null

                if (args.size >= 2) {
                    // Check if second arg is a duration
                    val parsed = InventoryLock.parseDuration(args[1])
                    if (parsed != null) {
                        duration = parsed
                        // Remaining args are reason
                        if (args.size > 2) {
                            reason = args.drop(2).joinToString(" ")
                        }
                    } else {
                        // Check if last arg is duration
                        val lastArg = args.last()
                        val lastParsed = InventoryLock.parseDuration(lastArg)
                        if (lastParsed != null && args.size > 2) {
                            duration = lastParsed
                            reason = args.drop(1).dropLast(1).joinToString(" ")
                        } else {
                            reason = args.drop(1).joinToString(" ")
                        }
                    }
                }

                // Get locker UUID
                val lockedBy = if (sender is Player) sender.uniqueId else null

                // Create lock
                val lock = lockingService.lockInventoryAsync(target.uniqueId, lockedBy, duration, reason)

                if (lock == null) {
                    messages.sendRaw(sender, "lock-failed")
                    return true
                }

                // Success message
                messages.sendRaw(sender, "lock-locked",
                    "player" to (target.name ?: targetName), "time" to lock.getRemainingTimeString())

                if (reason != null) {
                    messages.sendRaw(sender, "lock-reason", "reason" to reason)
                }

                // Notify the locked player if online
                target.player?.let { onlineTarget ->
                    lockingService.showLockMessage(onlineTarget)
                }

                return true
            }
        }
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> {
                val options = mutableListOf("list", "status")
                options.addAll(Bukkit.getOnlinePlayers().map { it.name })
                options.filter { it.lowercase().startsWith(args[0].lowercase()) }
            }
            2 -> when (args[0].lowercase()) {
                "status" -> Bukkit.getOnlinePlayers().map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
                "list" -> emptyList()
                else -> listOf("30s", "5m", "1h", "1d")
                    .filter { it.startsWith(args[1].lowercase()) }
            }
            else -> emptyList()
        }
    }
}
