package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.*
import sh.pcx.ashlar.inventories.internal.platform.lore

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
    plugin.serviceManager.messageService.get("gui-ender-title", "player" to targetName),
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
                    val player = event.whoClicked as Player
                    InventoryViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
                }
                .build()
            )
            return
        }

        // Display ender chest contents (27 slots)
        for (i in 0..26) {
            val item = data.enderChest[i] ?: ItemStack(Material.AIR)
            if (item.type != Material.AIR) {
                setItem(i, GUIItem(item.clone()))
            }
        }

        // Bottom row - controls
        for (i in 27..35) {
            setItem(i, GUIComponents.filler())
        }

        // Info
        setItem(27, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-ender-ender-chest"))
            .lore(messages.lines("gui-ender-ender-chest-lore", "group" to groupName.toString(), "gamemode" to Labels.gameMode(messages, gameMode)))
            .build()
        )

        // Back button
        setItem(31, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-ender-back"))
            .lore(messages.lines("gui-ender-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                InventoryViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
            }
            .build()
        )

        // Close button
        setItem(35, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-ender-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: org.bukkit.inventory.Inventory) {
        // Fill any remaining empty slots both visually AND in the items map
        val filler = GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
