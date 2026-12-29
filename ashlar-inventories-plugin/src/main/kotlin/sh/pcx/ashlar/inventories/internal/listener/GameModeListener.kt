package sh.pcx.ashlar.inventories.internal.listener

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.launch
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerGameModeChangeEvent

/**
 * Handles gamemode change events for separate gamemode inventories.
 */
class GameModeListener(private val plugin: PluginContext) : Listener {

    private val inventoryService get() = plugin.serviceManager.inventoryService
    private val config get() = plugin.configManager.mainConfig

    /**
     * Handles gamemode changes.
     *
     * The switch is started within the event, through the player's switch queue (see
     * PlayerSwitchGuard): it waits for a world switch in flight instead of running in the middle
     * of it, and the player is guarded from this tick on. The service decides by the group the
     * player is tracked in, and applies the new slot once the gamemode has actually changed.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onGameModeChange(event: PlayerGameModeChangeEvent) {
        val player = event.player
        val oldGameMode = player.gameMode
        val newGameMode = event.newGameMode

        // Same gamemode (shouldn't happen, but check anyway)
        if (oldGameMode == newGameMode) return

        // Check if separate gamemode inventories is enabled globally
        if (!config.features.separateGamemodeInventories) return

        Logging.debug { "Player ${player.name} changing gamemode: $oldGameMode -> $newGameMode" }

        plugin.launch(plugin.dispatcherFor(player)) {
            try {
                inventoryService.handleGameModeChange(player, oldGameMode, newGameMode)
            } catch (e: Exception) {
                Logging.error("Failed to handle gamemode change for ${player.name}", e)
            }
        }
    }
}
