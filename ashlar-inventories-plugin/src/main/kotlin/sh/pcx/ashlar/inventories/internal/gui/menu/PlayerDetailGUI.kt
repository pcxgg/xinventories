package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.hideDefaultTooltip
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI showing details and inventory snapshots for a player.
 */
class PlayerDetailGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-player-title", "player" to targetName),
    54
) {


    // Which of the shown groups hold stored data for the player, read before the menu opens.
    private var hasDataIn: Map<String, Boolean> = emptyMap()

    override fun open(player: Player) = openAfterLoading(player) {
        val storageService = plugin.serviceManager.storageService
        hasDataIn = plugin.serviceManager.groupService.getAllGroups().take(7)
            .associate { it.name to offThread { storageService.hasData(targetUUID, it.name) } }
        setupItems()
    }

    private fun setupItems() {
        // Fill border
        fillBorder(GUIComponents.filler())

        // Player head info
        val headItem = ItemStack(Material.PLAYER_HEAD)
        val headMeta = headItem.itemMeta as SkullMeta
        headMeta.hideDefaultTooltip()
        headMeta.owningPlayer = Bukkit.getOfflinePlayer(targetUUID)
        headMeta.displayName(
            Component.text(targetName)
                .color(NamedTextColor.GOLD)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)
        )

        val isOnline = Bukkit.getPlayer(targetUUID) != null
        headMeta.lore(loreOf(if (isOnline) "gui-player-head-online" else "gui-player-head-offline", "uuid" to targetUUID.toString()))
        headItem.itemMeta = headMeta
        setItem(1, 4, GUIItem(headItem))

        // Show the groups and whether they hold data (read in open)
        val groupService = plugin.serviceManager.groupService
        val groups = groupService.getAllGroups()

        var slot = 19 // Start position for group items

        for (group in groups.take(7)) { // Show up to 7 groups in the middle rows
            val hasData = hasDataIn[group.name] ?: false

            val material = when {
                hasData -> Material.CHEST
                else -> Material.GRAY_SHULKER_BOX
            }

            val color = when {
                hasData -> NamedTextColor.GOLD
                else -> NamedTextColor.GRAY
            }

            setItem(slot, GUIItemBuilder()
                .material(material)
                .name(group.name, color)
                .lore(messages.lines(if (hasData) "gui-player-group-data" else "gui-player-group-no-data"))
                .onClick { event ->
                    if (hasData) {
                        val player = event.whoClicked as Player
                        InventoryViewGUI(plugin, targetUUID, targetName, group.name).open(player)
                    }
                }
                .build()
            )

            slot++
            if ((slot - 19) % 7 == 0) {
                slot += 2 // Skip to next row
            }
        }

        // Actions row
        if (isOnline) {
            setItem(5, 2, GUIItemBuilder()
                .material(Material.CHEST_MINECART)
                .name(messages.get("gui-player-force-save"))
                .lore(messages.lines("gui-player-force-save-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    val target = Bukkit.getPlayer(targetUUID)
                    if (target != null) {
                        plugin.scope.launch(plugin.dispatcherFor(target)) {
                            plugin.serviceManager.inventoryService.saveInventory(target)
                            kotlinx.coroutines.withContext(plugin.dispatcherFor(player)) {
                                messages.sendRaw(player, "gui-player-saved", "player" to targetName)
                            }
                        }
                    }
                }
                .build()
            )

            setItem(5, 4, GUIItemBuilder()
                .material(Material.HOPPER_MINECART)
                .name(messages.get("gui-player-force-load"))
                .lore(messages.lines("gui-player-force-load-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    val target = Bukkit.getPlayer(targetUUID)
                    if (target != null) {
                        // On the target's own thread (their region on Folia): their world is read here.
                        plugin.scope.launch(plugin.dispatcherFor(target)) {
                            if (!target.isOnline) return@launch
                            val group = plugin.serviceManager.groupService.getGroupForWorld(target.world)
                            plugin.serviceManager.inventoryService.loadInventory(
                                target,
                                group.toApiModel(),
                                sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLoadEvent.LoadReason.COMMAND
                            )
                            kotlinx.coroutines.withContext(plugin.dispatcherFor(player)) {
                                messages.sendRaw(player, "gui-player-reloaded", "player" to targetName)
                            }
                        }
                    }
                }
                .build()
            )
        }

        // Back button - explicitly set after all other items to ensure it's not overwritten
        val backButton = GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-player-back"))
            .lore(messages.lines("gui-player-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                PlayerListGUI(plugin).open(player)
            }
            .build()
        setItem(45, backButton) // Row 5, Col 0 = slot 45

        // Close button
        setItem(5, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-player-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        // Fill any remaining empty slots both visually AND in the items map
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
