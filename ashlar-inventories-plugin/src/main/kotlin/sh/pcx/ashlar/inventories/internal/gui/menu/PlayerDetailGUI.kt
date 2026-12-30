package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * GUI showing details and inventory snapshots for a player.
 */
class PlayerDetailGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String
) : AbstractGUI(
    plugin,
    Words.of("gui-player-title", "player" to targetName),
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
        val isOnline = Bukkit.getPlayer(targetUUID) != null
        setItem(1, 4, GUIItemBuilder().head(targetUUID).name(targetName, Shade.GOLD).lore(messages.lines(if (isOnline) "gui-player-head-online" else "gui-player-head-offline", "uuid" to targetUUID)).build())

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
                hasData -> Shade.GOLD
                else -> Shade.GRAY
            }

            setItem(slot, GUIItemBuilder()
                .material(material)
                .name(group.name, color)
                .lore(messages.lines(if (hasData) "gui-player-group-data" else "gui-player-group-no-data"))
                .onClick { event ->
                    if (hasData) {
                        val player = event.player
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
                    val player = event.player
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
                    val player = event.player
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
                val player = event.player
                PlayerListGUI(plugin).open(player)
            }
            .build()
        setItem(45, backButton) // Row 5, Col 0 = slot 45

        // Close button
        setItem(5, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-player-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }
}
