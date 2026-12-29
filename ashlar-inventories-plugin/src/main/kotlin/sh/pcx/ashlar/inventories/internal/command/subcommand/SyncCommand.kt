package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import sh.pcx.ashlar.inventories.internal.platform.sendMessage
import net.kyori.adventure.text.Component
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.SyncService

/**
 * Command for viewing sync status and managing network synchronization.
 *
 * Usage:
 *   /ashinv sync status - Show sync status and connected servers
 *   /ashinv sync servers - List all connected servers
 *   /ashinv sync locks - Show active locks
 *   /ashinv sync lock <player> - Check lock status for a player
 *   /ashinv sync unlock <player> - Force unlock a player (admin)
 *   /ashinv sync invalidate <player> - Invalidate cache for a player
 *   /ashinv sync stats - Show sync statistics
 */
class SyncCommand : Subcommand {

    override val name = "sync"
    override val aliases = listOf("network")
    override val permission = "ashlar.inventories.command.sync"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-sync")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-sync")

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val syncService = plugin.serviceManager.syncService
        val messages = plugin.serviceManager.messageService

        if (syncService == null || !syncService.isEnabled) {
            messages.sendRaw(sender, "sync-not-enabled")
            return true
        }

        val action = args.getOrNull(0)?.lowercase() ?: "status"

        when (action) {
            "status" -> showStatus(plugin, messages, sender, syncService)
            "servers" -> showServers(messages, sender, syncService)
            "locks" -> showLocks(messages, sender, syncService)
            "lock" -> checkLock(messages, sender, plugin, syncService, args.getOrNull(1))
            "unlock" -> forceUnlock(messages, sender, plugin, args.getOrNull(1))
            "invalidate" -> invalidateCache(messages, sender, plugin, args.getOrNull(1))
            "stats" -> showStats(messages, sender, syncService)
            else -> messages.sendRaw(sender, "sync-unknown-action", "action" to action, "usage" to usage(messages, sender))
        }

        return true
    }

    /** [holder] with "(this server)" when it is this server. */
    private fun holderText(messages: MessageService, sender: CommandSender, holder: String, syncService: SyncService): Component =
        if (holder == syncService.serverId) {
            messages.getFor(sender, "sync-holder-this-server", "server" to holder)
        } else {
            messages.getFor(sender, "sync-holder-other", "server" to holder)
        }

    private fun showStatus(plugin: PluginContext, messages: MessageService, sender: CommandSender, syncService: SyncService) {
        val stats = syncService.getStats()
        // Only reached while sync is enabled (execute checks), so the status is always "connected".
        messages.sendRaw(sender, "sync-status",
            "server" to syncService.serverId,
            "servers" to syncService.getConnectedServers().size.toString(),
            "sent" to stats.messagesPublished.toString(),
            "received" to stats.messagesReceived.toString(),
            "conflicts" to stats.lockConflicts.toString())

        if (stats.lastHeartbeat > 0) {
            val lastHeartbeat = Instant.ofEpochMilli(stats.lastHeartbeat)
            messages.sendRaw(sender, "sync-last-heartbeat", "time" to timeFormatter.format(lastHeartbeat))
        }

        // Show config summary
        val syncConfig = plugin.serviceManager.syncConfig
        if (syncConfig != null) {
            messages.sendRaw(sender, "sync-status-config",
                "host" to syncConfig.redis.host, "port" to syncConfig.redis.port.toString(),
                "channel" to syncConfig.redis.channel,
                "interval" to syncConfig.heartbeat.intervalSeconds.toString())
        }
    }

    private fun showServers(messages: MessageService, sender: CommandSender, syncService: SyncService) {
        val servers = syncService.getConnectedServers()

        messages.sendRaw(sender, "sync-servers-header", "count" to servers.size.toString())

        if (servers.isEmpty()) {
            messages.sendRaw(sender, "sync-servers-none", "server" to syncService.serverId)
            return
        }

        // Add this server first
        messages.sendRaw(sender, "sync-servers-this", "server" to syncService.serverId)

        servers.sortedBy { it.serverId }.forEach { server ->
            val lastSeen = formatTimeSince(messages, sender, server.lastHeartbeat.toEpochMilli())
            messages.sendRaw(sender, if (server.isHealthy) "sync-servers-healthy" else "sync-servers-unhealthy",
                "server" to server.serverId, "players" to server.playerCount.toString(), "seen" to lastSeen)
        }
    }

    // Lock lookups are Redis round trips; commands run on the main thread, so they go to IO.

    private suspend fun showLocks(messages: MessageService, sender: CommandSender, syncService: SyncService) {
        // Get locks from distributed lock manager if available
        messages.sendRaw(sender, "sync-locks-header")

        // Check online players for locks
        val online = Bukkit.getOnlinePlayers().map { it.uniqueId to it.name }
        val unknown = messages.getRawFor(sender, "sync-holder-unknown")
        val lockedPlayers = withContext(Dispatchers.IO) {
            online.mapNotNull { (uuid, name) ->
                if (syncService.isPlayerLocked(uuid)) name to (syncService.getLockHolder(uuid) ?: unknown) else null
            }
        }

        if (lockedPlayers.isEmpty()) {
            messages.sendRaw(sender, "sync-locks-none")
            return
        }

        lockedPlayers.forEach { (name, holder) ->
            sender.sendMessage(messages.getFor(sender, "sync-locks-entry", "player" to name)
                .append(holderText(messages, sender, holder, syncService)))
        }
    }

    private suspend fun checkLock(
        messages: MessageService,
        sender: CommandSender,
        plugin: PluginContext,
        syncService: SyncService,
        playerName: String?
    ) {
        if (playerName == null) {
            messages.sendRaw(sender, "sync-lock-usage")
            return
        }

        // Try to find player by name or UUID
        val uuid = PlayerLookup.findUuid(plugin, playerName)
        if (uuid == null) {
            messages.sendRaw(sender, "sync-player-not-found", "player" to playerName)
            return
        }

        val (isLocked, holder) = withContext(Dispatchers.IO) {
            syncService.isPlayerLocked(uuid) to syncService.getLockHolder(uuid)
        }

        messages.sendRaw(sender, if (isLocked) "sync-lock-status-locked" else "sync-lock-status-unlocked",
            "player" to playerName, "uuid" to uuid.toString())

        if (holder != null) {
            sender.sendMessage(messages.getFor(sender, "sync-lock-held-by").append(holderText(messages, sender, holder, syncService)))
        }
    }

    private suspend fun forceUnlock(messages: MessageService, sender: CommandSender, plugin: PluginContext, playerName: String?) {
        if (!sender.hasPermission("ashlar.inventories.command.sync.unlock")) {
            messages.sendRaw(sender, "sync-unlock-no-permission")
            return
        }

        if (playerName == null) {
            messages.sendRaw(sender, "sync-unlock-usage")
            return
        }

        val syncService = plugin.serviceManager.syncService
        if (syncService == null || !syncService.isEnabled) {
            messages.sendRaw(sender, "sync-unavailable")
            return
        }

        val uuid = PlayerLookup.findUuid(plugin, playerName)
        if (uuid == null) {
            messages.sendRaw(sender, "sync-player-not-found", "player" to playerName)
            return
        }

        if (!withContext(Dispatchers.IO) { syncService.isPlayerLocked(uuid) }) {
            messages.sendRaw(sender, "sync-unlock-not-locked", "player" to playerName)
            return
        }

        syncService.releaseLock(uuid)
        messages.sendRaw(sender, "sync-unlocked", "player" to playerName, "uuid" to uuid.toString())
    }

    private suspend fun invalidateCache(messages: MessageService, sender: CommandSender, plugin: PluginContext, playerName: String?) {
        if (playerName == null) {
            messages.sendRaw(sender, "sync-invalidate-usage")
            return
        }

        val syncService = plugin.serviceManager.syncService
        if (syncService == null || !syncService.isEnabled) {
            messages.sendRaw(sender, "sync-unavailable")
            return
        }

        val uuid = PlayerLookup.findUuid(plugin, playerName)
        if (uuid == null) {
            messages.sendRaw(sender, "sync-player-not-found", "player" to playerName)
            return
        }

        // Invalidate locally
        plugin.serviceManager.storageService.invalidateCache(uuid)

        // Broadcast to other servers
        syncService.broadcastInvalidation(uuid)

        messages.sendRaw(sender, "sync-invalidated", "player" to playerName, "uuid" to uuid.toString())
    }

    private fun showStats(messages: MessageService, sender: CommandSender, syncService: SyncService) {
        val stats = syncService.getStats()

        messages.sendRaw(sender, "sync-stats",
            "published" to stats.messagesPublished.toString(),
            "received" to stats.messagesReceived.toString(),
            "acquired" to stats.locksAcquired.toString(),
            "released" to stats.locksReleased.toString(),
            "conflicts" to stats.lockConflicts.toString(),
            "servers" to stats.connectedServers.toString())

        if (stats.lastHeartbeat > 0) {
            val lastHeartbeat = Instant.ofEpochMilli(stats.lastHeartbeat)
            messages.sendRaw(sender, "sync-last-heartbeat", "time" to timeFormatter.format(lastHeartbeat))
        }
    }

    private fun formatTimeSince(messages: MessageService, sender: CommandSender, timestamp: Long): String {
        val seconds = (System.currentTimeMillis() - timestamp) / 1000
        return when {
            seconds < 60 -> messages.getRawFor(sender, "sync-seconds-ago").replace("{count}", seconds.toString())
            seconds < 3600 -> messages.getRawFor(sender, "sync-minutes-ago").replace("{count}", (seconds / 60).toString())
            else -> messages.getRawFor(sender, "sync-hours-ago").replace("{count}", (seconds / 3600).toString())
        }
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> listOf("status", "servers", "locks", "lock", "unlock", "invalidate", "stats")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "lock", "unlock", "invalidate" -> Bukkit.getOnlinePlayers()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}
