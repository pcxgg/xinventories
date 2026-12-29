package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.storage.StorageFactory
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.toReadableSize
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * Debug and diagnostic commands.
 */
class DebugCommand : Subcommand {

    override val name = "debug"
    override val permission = "ashlar.inventories.command.debug"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-debug")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-debug")

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val action = args.getOrNull(0)?.lowercase() ?: "info"

        when (action) {
            "info" -> showInfo(plugin, sender)
            "player" -> showPlayerInfo(plugin, sender, args.getOrNull(1))
            "storage" -> showStorageInfo(plugin, sender)
            else -> showInfo(plugin, sender)
        }

        return true
    }

    private suspend fun showInfo(plugin: PluginContext, sender: CommandSender) {
        val config = plugin.configManager.mainConfig
        val groupService = plugin.serviceManager.groupService
        val storageService = plugin.serviceManager.storageService
        val messages = plugin.serviceManager.messageService

        messages.sendRaw(sender, "debug-info-header")
        messages.sendRaw(sender, "debug-version", "version" to plugin.plugin.description.version)
        messages.sendRaw(sender, "debug-storage-type", "type" to config.storage.type.toString())
        messages.sendRaw(sender, "debug-cache-enabled", "enabled" to config.cache.enabled.toString())
        messages.sendRaw(sender, "debug-groups", "count" to groupService.getAllGroups().size.toString())
        messages.sendRaw(sender, "debug-default-group", "group" to groupService.getDefaultGroup().name)
        messages.sendRaw(sender, "debug-online-players", "count" to Bukkit.getOnlinePlayers().size.toString())

        // Cache stats
        val cacheStats = storageService.getCacheStats()
        messages.sendRaw(sender, "debug-cache-size", "size" to cacheStats.size.toString(), "max" to cacheStats.maxSize.toString())
        messages.sendRaw(sender, "debug-cache-hit-rate", "rate" to String.format("%.1f", cacheStats.hitRate * 100))

        // Storage stats
        val entryCount = storageService.getEntryCount()
        val storageSize = storageService.getStorageSize()
        messages.sendRaw(sender, "debug-storage-entries", "count" to entryCount.toString())
        if (storageSize >= 0) {
            messages.sendRaw(sender, "debug-storage-size", "size" to storageSize.toReadableSize())
        }

        // Health
        val healthy = storageService.isHealthy()
        messages.sendRaw(sender, if (healthy) "debug-storage-healthy" else "debug-storage-unhealthy")
    }

    private fun showPlayerInfo(plugin: PluginContext, sender: CommandSender, playerName: String?) {
        val messages = plugin.serviceManager.messageService
        val target = if (playerName != null) {
            Bukkit.getPlayer(playerName)
        } else if (sender is Player) {
            sender
        } else {
            messages.sendRaw(sender, "debug-specify-player")
            return
        }

        if (target == null) {
            messages.sendRaw(sender, "debug-player-not-found")
            return
        }

        val inventoryService = plugin.serviceManager.inventoryService
        val groupService = plugin.serviceManager.groupService

        val currentGroup = inventoryService.getCurrentGroup(target)
            ?: groupService.getGroupForWorld(target.world).name
        val activeSnapshot = inventoryService.getActiveSnapshot(target)
        val hasBypass = inventoryService.hasBypass(target)

        messages.sendRaw(sender, "debug-player-header", "player" to target.name)
        messages.sendRaw(sender, "debug-uuid", "uuid" to target.uniqueId.toString())
        messages.sendRaw(sender, "debug-world", "world" to target.world.name)
        messages.sendRaw(sender, "debug-gamemode", "gamemode" to target.gameMode.toString())
        messages.sendRaw(sender, "debug-current-group", "group" to currentGroup)
        messages.sendRaw(sender, "debug-bypass", "bypass" to hasBypass.toString())

        if (activeSnapshot != null) {
            messages.sendRaw(sender, "debug-snapshot-group", "group" to activeSnapshot.group)
            messages.sendRaw(sender, "debug-snapshot-gamemode", "gamemode" to activeSnapshot.gameMode.toString())
            messages.sendRaw(sender, "debug-snapshot-items", "count" to activeSnapshot.contents.totalItems().toString())
            messages.sendRaw(sender, "debug-snapshot-time", "time" to activeSnapshot.timestamp.toString())
        } else {
            messages.sendRaw(sender, "debug-snapshot-none")
        }

        // Group info
        val group = groupService.getGroupForWorld(target.world)
        messages.sendRaw(sender, "debug-world-group", "group" to group.name)
        messages.sendRaw(sender, "debug-separate-gamemodes", "value" to group.settings.separateGameModeInventories.toString())
    }

    private suspend fun showStorageInfo(plugin: PluginContext, sender: CommandSender) {
        val storageService = plugin.serviceManager.storageService
        val config = plugin.configManager.mainConfig
        val messages = plugin.serviceManager.messageService

        messages.sendRaw(sender, "debug-storage-header")
        messages.sendRaw(sender, "debug-type", "type" to config.storage.type.toString())

        when (config.storage.type) {
            sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType.YAML -> {
                messages.sendRaw(sender, "debug-location", "path" to "plugins/Ashlar-Inventories/data/players/")
            }
            sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType.SQLITE -> {
                messages.sendRaw(sender, "debug-file", "file" to config.storage.sqlite.file)
                messages.sendRaw(sender, "debug-table-prefix", "prefix" to config.storage.tablePrefix)
            }
            else -> {
                val server = StorageFactory.sqlServer(config.storage.type)!!
                val settings = StorageFactory.serverConfig(config.storage, server)
                messages.sendRaw(sender, "debug-host", "host" to settings.host, "port" to settings.port.toString())
                messages.sendRaw(sender, "debug-database", "database" to settings.database)
                messages.sendRaw(sender, "debug-pool-size", "size" to settings.pool.maximumPoolSize.toString())
                messages.sendRaw(sender, "debug-table-prefix", "prefix" to config.storage.tablePrefix)
            }
        }

        val entryCount = storageService.getEntryCount()
        val storageSize = storageService.getStorageSize()
        val playerCount = storageService.getAllPlayerUUIDs().size
        val healthy = storageService.isHealthy()

        messages.sendRaw(sender, "debug-total-entries", "count" to entryCount.toString())
        messages.sendRaw(sender, "debug-unique-players", "count" to playerCount.toString())
        if (storageSize >= 0) {
            messages.sendRaw(sender, "debug-storage-size", "size" to storageSize.toReadableSize())
        }
        messages.sendRaw(sender, if (healthy) "debug-health-healthy" else "debug-health-unhealthy")

        // Cache info
        messages.sendRaw(sender, "debug-dirty-entries", "count" to storageService.cache.getDirtyCount().toString())
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> {
        return when (args.size) {
            1 -> listOf("info", "player", "storage")
                .filter { it.startsWith(args[0].lowercase()) }
            2 -> when (args[0].lowercase()) {
                "player" -> Bukkit.getOnlinePlayers()
                    .map { it.name }
                    .filter { it.lowercase().startsWith(args[1].lowercase()) }
                else -> emptyList()
            }
            else -> emptyList()
        }
    }
}
