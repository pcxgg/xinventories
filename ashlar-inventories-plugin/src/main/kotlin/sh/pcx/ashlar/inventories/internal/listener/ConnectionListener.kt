package sh.pcx.ashlar.inventories.internal.listener

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex
import kotlinx.coroutines.launch
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Handles player connection events (join/quit).
 */
class ConnectionListener(private val plugin: PluginContext) : Listener {

    private val inventoryService get() = plugin.serviceManager.inventoryService

    /**
     * Handles player join - loads their inventory for the current world.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player

        Logging.debug { "Player ${player.name} joining, loading inventory..." }

        // Name lookups (commands, Vault by name, menu prompts) answer from memory.
        PlayerNameIndex.record(player.uniqueId, player.name)

        // Their per-group balances, so Vault and placeholders answer from memory. On a network they
        // are read again: the player may come from a server that changed them.
        val network = plugin.serviceManager.syncService?.isEnabled == true
        plugin.serviceManager.economyService.warm(player.uniqueId, refresh = network)

        // Use a coroutine to handle async loading
        plugin.launch(plugin.dispatcherFor(player)) {
            try {
                inventoryService.handlePlayerJoin(player)
            } catch (e: Exception) {
                Logging.error("Failed to load inventory for ${player.name} on join", e)
            }
        }
    }

    /**
     * Handles player quit - saves their inventory.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPlayerQuit(event: PlayerQuitEvent) {
        val player = event.player

        Logging.debug { "Player ${player.name} quitting, saving inventory..." }

        // Capture the inventory snapshot synchronously, here on the main thread, while the player is
        // still fully valid. Persisting happens asynchronously below. If we instead read the player
        // inside the coroutine, it could run on a later tick (after the player is removed) and save
        // an empty/partial inventory - a data-loss-on-logout bug.
        val captured = try {
            inventoryService.capturePlayerData(player)
        } catch (e: Exception) {
            Logging.error("Failed to capture inventory snapshot for ${player.name} on quit", e)
            null
        }
        inventoryService.markLeaving(player)

        // Use a coroutine to handle async saving
        plugin.launch(plugin.dispatcherFor(player)) {
            try {
                inventoryService.handlePlayerQuit(player, captured)
            } catch (e: Exception) {
                Logging.error("Failed to save inventory for ${player.name} on quit", e)
            }
        }
    }
}
