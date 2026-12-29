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
 * GUI for viewing a player's stored ender chest contents.
 */
class EnderChestViewGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val groupName: String,
    private val gameMode: GameMode
) : AbstractGUI(
    plugin,
    Words.of("gui-ender-title", "player" to targetName),
    36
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
            setItem(13, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-ender-no-data"))
                .lore(messages.lines("gui-ender-no-data-lore"))
                .build()
            )

            setItem(31, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-ender-back"))
                .lore(messages.lines("gui-ender-back-lore"))
                .onClick { event ->
                    val player = event.player
                    InventoryViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
                }
                .build()
            )
            return
        }

        // Display ender chest contents (27 slots)
        for (i in 0..26) {
            data.enderChest[i]?.takeUnless { it.type.isAir }?.let { setItem(i, GUIItem(it)) }
        }

        // Bottom row - controls
        for (i in 27..35) {
            setItem(i, GUIComponents.filler())
        }

        // Info
        setItem(27, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-ender-ender-chest"))
            .lore(messages.lines("gui-ender-ender-chest-lore", "group" to groupName, "gamemode" to Labels.gameMode(messages, gameMode)))
            .build()
        )

        // Back button
        setItem(31, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-ender-back"))
            .lore(messages.lines("gui-ender-back-lore"))
            .onClick { event ->
                val player = event.player
                InventoryViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
            }
            .build()
        )

        // Close button
        setItem(35, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-ender-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    override val emptySlots: Material? = Material.LIGHT_GRAY_STAINED_GLASS_PANE
}
