package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.*

/**
 * GUI for viewing a player's stored inventory contents.
 */
class InventoryViewGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val groupName: String,
    private val gameMode: GameMode = GameMode.SURVIVAL
) : AbstractGUI(
    plugin,
    Words.of("gui-view-title", "player" to targetName, "group" to groupName),
    54
) {

    private var playerData: PlayerData? = null

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        // A staff view of someone's inventory (logged with audit.log-views)
        if (player.uniqueId != targetUUID) plugin.serviceManager.auditService?.logAdminView(player, targetUUID, targetName, groupName)
        loadData()
        setupItems()
    }

    private suspend fun loadData() {
        playerData = offThread {
            plugin.serviceManager.storageService.load(targetUUID, groupName, gameMode)
        }
    }

    private fun setupItems() {
        val data = playerData

        if (data == null) {
            // No data
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-view-no-data"))
                .lore(messages.lines("gui-view-no-data-lore"))
                .build()
            )

            // Back button - even when no data exists
            setItem(49, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-view-back"))
                .lore(messages.lines("gui-view-back-lore"))
                .onClick { event ->
                    val player = event.player
                    PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
                }
                .build()
            )
            return
        }

        // Display inventory contents
        setStoredItems(data)

        // Info panel (bottom row)
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Stats info
        setItem(45, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-view-experience"))
            .lore(messages.lines("gui-view-experience-lore", "level" to data.level, "progress" to String.format("%.1f", data.experience * 100)))
            .build()
        )

        setItem(46, GUIItemBuilder()
            .material(Material.GOLDEN_APPLE)
            .name(messages.get("gui-view-health-food"))
            .lore(messages.lines("gui-view-health-food-lore", "health" to String.format("%.1f", data.health), "food" to data.foodLevel, "saturation" to String.format("%.1f", data.saturation)))
            .build()
        )

        // GameMode selector
        setItem(47, GUIItemBuilder()
            .material(getMaterialForGameMode(gameMode))
            .name(messages.get("gui-view-gamemode", "gamemode" to Labels.gameMode(messages, gameMode)))
            .lore(messages.lines("gui-view-gamemode-lore"))
            .onClick { event ->
                val player = event.player
                val nextMode = getNextGameMode(gameMode)
                InventoryViewGUI(plugin, targetUUID, targetName, groupName, nextMode).open(player)
            }
            .build()
        )

        // Back button
        setItem(49, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-view-back"))
            .lore(messages.lines("gui-view-back-lore"))
            .onClick { event ->
                val player = event.player
                PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Ender chest button
        setItem(51, GUIItemBuilder()
            .material(Material.ENDER_CHEST)
            .name(messages.get("gui-view-view-ender-chest"))
            .lore(messages.lines("gui-view-view-ender-chest-lore"))
            .onClick { event ->
                val player = event.player
                EnderChestViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
            }
            .build()
        )

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-view-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun getMaterialForGameMode(mode: GameMode): Material = when (mode) {
        GameMode.SURVIVAL -> Material.IRON_SWORD
        GameMode.CREATIVE -> Material.COMMAND_BLOCK
        GameMode.ADVENTURE -> Material.MAP
        GameMode.SPECTATOR -> Material.ENDER_EYE
    }

    private fun getNextGameMode(current: GameMode): GameMode = when (current) {
        GameMode.SURVIVAL -> GameMode.CREATIVE
        GameMode.CREATIVE -> GameMode.ADVENTURE
        GameMode.ADVENTURE -> GameMode.SPECTATOR
        GameMode.SPECTATOR -> GameMode.SURVIVAL
    }

    override val emptySlots: Material? = Material.LIGHT_GRAY_STAINED_GLASS_PANE
}
