package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.hideDefaultTooltip
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.*
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore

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
    plugin.serviceManager.messageService.get("gui-view-title", "player" to targetName, "group" to groupName),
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
                    val player = event.whoClicked as Player
                    PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
                }
                .build()
            )
            return
        }

        // Display inventory contents
        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val item = data.mainInventory[i] ?: ItemStack(Material.AIR)
            if (item.type != Material.AIR) {
                setItem(i, GUIItem(item.clone()))
            }
        }

        // Armor slots (displayed in column 8)
        val armorSlots = listOf(39, 38, 37, 36) // Helmet, chest, legs, boots
        for ((index, armorSlot) in armorSlots.withIndex()) {
            val item = data.armorInventory[3 - index] ?: ItemStack(Material.AIR)
            if (item.type != Material.AIR) {
                setItem(armorSlot, GUIItem(item.clone()))
            } else {
                val placeholder = when (index) {
                    0 -> createArmorPlaceholder(nameOf("gui-empty-helmet"), Material.LEATHER_HELMET)
                    1 -> createArmorPlaceholder(nameOf("gui-empty-chestplate"), Material.LEATHER_CHESTPLATE)
                    2 -> createArmorPlaceholder(nameOf("gui-empty-leggings"), Material.LEATHER_LEGGINGS)
                    3 -> createArmorPlaceholder(nameOf("gui-empty-boots"), Material.LEATHER_BOOTS)
                    else -> GUIComponents.filler()
                }
                setItem(armorSlot, placeholder)
            }
        }

        // Offhand
        val offhandItem = data.offhand ?: ItemStack(Material.AIR)
        if (offhandItem.type != Material.AIR) {
            setItem(40, GUIItem(offhandItem.clone()))
        } else {
            setItem(40, createArmorPlaceholder(nameOf("gui-empty-offhand"), Material.SHIELD))
        }

        // Info panel (bottom row)
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Stats info
        setItem(45, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-view-experience"))
            .lore(messages.lines("gui-view-experience-lore", "level" to data.level.toString(), "progress" to String.format("%.1f", data.experience * 100)))
            .build()
        )

        setItem(46, GUIItemBuilder()
            .material(Material.GOLDEN_APPLE)
            .name(messages.get("gui-view-health-food"))
            .lore(messages.lines("gui-view-health-food-lore", "health" to String.format("%.1f", data.health), "food" to data.foodLevel.toString(), "saturation" to String.format("%.1f", data.saturation)))
            .build()
        )

        // GameMode selector
        setItem(47, GUIItemBuilder()
            .material(getMaterialForGameMode(gameMode))
            .name(messages.get("gui-view-gamemode", "gamemode" to Labels.gameMode(messages, gameMode)))
            .lore(messages.lines("gui-view-gamemode-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
                EnderChestViewGUI(plugin, targetUUID, targetName, groupName, gameMode).open(player)
            }
            .build()
        )

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-view-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createArmorPlaceholder(name: Component, material: Material): GUIItem {
        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(name)
        item.itemMeta = meta
        return GUIItem(item)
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

    override fun fillEmptySlots(inventory: Inventory) {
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
