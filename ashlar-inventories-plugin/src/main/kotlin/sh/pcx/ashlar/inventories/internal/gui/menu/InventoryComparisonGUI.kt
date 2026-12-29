package sh.pcx.ashlar.inventories.internal.gui.menu

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import java.util.UUID
import sh.pcx.ashlar.inventories.internal.platform.lore

/**
 * View mode for inventory comparison.
 */
enum class ComparisonViewMode {
    MAIN_INVENTORY,
    ARMOR,
    ENDER_CHEST
}

/**
 * GUI for comparing two players' inventories side-by-side.
 * Shows items from player 1 on the left and player 2 on the right,
 * highlighting differences between them.
 */
class InventoryComparisonGUI(
    plugin: PluginContext,
    private val player1Uuid: UUID,
    private val player1Name: String,
    private val player2Uuid: UUID,
    private val player2Name: String,
    private val groupName: String,
    private val gameMode: GameMode = GameMode.SURVIVAL,
    private val viewMode: ComparisonViewMode = ComparisonViewMode.MAIN_INVENTORY
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-compare-title", "player" to player1Name, "other" to player2Name),
    54
) {

    private var player1Data: PlayerData? = null
    private var player2Data: PlayerData? = null

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        loadData()
        setupItems()
    }

    private suspend fun loadData() {
        offThread {
            player1Data = plugin.serviceManager.storageService.load(player1Uuid, groupName, gameMode)
            player2Data = plugin.serviceManager.storageService.load(player2Uuid, groupName, gameMode)
        }
    }

    private fun setupItems() {
        // Fill background
        for (i in 0 until size) {
            setItem(i, GUIComponents.filler())
        }

        // Divider column (column 4)
        for (row in 0 until 5) {
            setItem(row, 4, GUIComponents.filler())
        }

        // Player info headers
        setItem(0, 1, createPlayerHeader(player1Name, player1Data != null))
        setItem(0, 7, createPlayerHeader(player2Name, player2Data != null))

        when (viewMode) {
            ComparisonViewMode.MAIN_INVENTORY -> setupMainInventoryComparison()
            ComparisonViewMode.ARMOR -> setupArmorComparison()
            ComparisonViewMode.ENDER_CHEST -> setupEnderChestComparison()
        }

        // Navigation buttons (bottom row)
        setupNavigationButtons()
    }

    private fun setupMainInventoryComparison() {
        val data1 = player1Data
        val data2 = player2Data

        // Compare main inventory (first 36 slots in two columns)
        // Left side: Player 1 (columns 0-3)
        // Right side: Player 2 (columns 5-8)

        for (i in 0..35) {
            val row = (i / 9) + 1 // Rows 1-4
            val col = i % 9

            if (col < 4) {
                // Player 1 side (columns 0-3)
                val item1 = data1?.mainInventory?.get(i)
                val item2 = data2?.mainInventory?.get(i)
                val guiRow = row
                val guiCol = col

                setItem(guiRow, guiCol, createComparisonItem(item1, item2, i, true))
            }
        }

        // Player 2 inventory display
        for (i in 0..35) {
            val row = (i / 9) + 1
            val col = i % 9

            if (col < 4) {
                val item1 = player1Data?.mainInventory?.get(i)
                val item2 = player2Data?.mainInventory?.get(i)
                val guiRow = row
                val guiCol = col + 5 // Offset to right side

                setItem(guiRow, guiCol, createComparisonItem(item2, item1, i, false))
            }
        }
    }

    private fun setupArmorComparison() {
        val data1 = player1Data
        val data2 = player2Data

        // Armor slots: 0=boots, 1=leggings, 2=chestplate, 3=helmet
        val armorNames = listOf(
            messages.getRaw("gui-compare-slot-boots"), messages.getRaw("gui-compare-slot-leggings"),
            messages.getRaw("gui-compare-slot-chestplate"), messages.getRaw("gui-compare-slot-helmet")
        )

        for (i in 0..3) {
            val row = i + 1

            // Player 1 armor (column 1)
            val armor1 = data1?.armorInventory?.get(i)
            val armor2 = data2?.armorInventory?.get(i)

            setItem(row, 1, createArmorComparisonItem(armor1, armor2, armorNames[i], true))

            // Player 2 armor (column 7)
            setItem(row, 7, createArmorComparisonItem(armor2, armor1, armorNames[i], false))
        }

        // Offhand (row 5)
        val offhand1 = data1?.offhand
        val offhand2 = data2?.offhand

        setItem(5, 1, createOffhandComparisonItem(offhand1, offhand2, true))
        setItem(5, 7, createOffhandComparisonItem(offhand2, offhand1, false))
    }

    private fun setupEnderChestComparison() {
        val data1 = player1Data
        val data2 = player2Data

        // Ender chest has 27 slots (3 rows of 9)
        for (i in 0..26) {
            val row = (i / 9) + 1
            val col = i % 9

            if (col < 4) {
                // Player 1 (left side)
                val item1 = data1?.enderChest?.get(i)
                val item2 = data2?.enderChest?.get(i)
                setItem(row, col, createComparisonItem(item1, item2, i, true))
            }
        }

        for (i in 0..26) {
            val row = (i / 9) + 1
            val col = i % 9

            if (col < 4) {
                // Player 2 (right side)
                val item1 = player1Data?.enderChest?.get(i)
                val item2 = player2Data?.enderChest?.get(i)
                setItem(row, col + 5, createComparisonItem(item2, item1, i, false))
            }
        }
    }

    private fun setupNavigationButtons() {
        // Main Inventory button
        setItem(5, 0, GUIItemBuilder()
            .material(if (viewMode == ComparisonViewMode.MAIN_INVENTORY) Material.CHEST else Material.TRAPPED_CHEST)
            .name(messages.get(if (viewMode == ComparisonViewMode.MAIN_INVENTORY) "gui-compare-view-main-active" else "gui-compare-view-main"))
            .lore(messages.lines("gui-compare-lore-click-to-view"))
            .onClick { event ->
                if (viewMode != ComparisonViewMode.MAIN_INVENTORY) {
                    val player = event.whoClicked as Player
                    InventoryComparisonGUI(plugin, player1Uuid, player1Name, player2Uuid, player2Name, groupName, gameMode, ComparisonViewMode.MAIN_INVENTORY).open(player)
                }
            }
            .build()
        )

        // Armor button
        setItem(5, 1, GUIItemBuilder()
            .material(if (viewMode == ComparisonViewMode.ARMOR) Material.DIAMOND_CHESTPLATE else Material.LEATHER_CHESTPLATE)
            .name(messages.get(if (viewMode == ComparisonViewMode.ARMOR) "gui-compare-view-armor-active" else "gui-compare-view-armor"))
            .lore(messages.lines("gui-compare-lore-click-to-view-2"))
            .onClick { event ->
                if (viewMode != ComparisonViewMode.ARMOR) {
                    val player = event.whoClicked as Player
                    InventoryComparisonGUI(plugin, player1Uuid, player1Name, player2Uuid, player2Name, groupName, gameMode, ComparisonViewMode.ARMOR).open(player)
                }
            }
            .build()
        )

        // Ender Chest button
        setItem(5, 2, GUIItemBuilder()
            .material(if (viewMode == ComparisonViewMode.ENDER_CHEST) Material.ENDER_CHEST else Material.ENDER_EYE)
            .name(messages.get(if (viewMode == ComparisonViewMode.ENDER_CHEST) "gui-compare-view-ender-active" else "gui-compare-view-ender"))
            .lore(messages.lines("gui-compare-lore-click-to-view-3"))
            .onClick { event ->
                if (viewMode != ComparisonViewMode.ENDER_CHEST) {
                    val player = event.whoClicked as Player
                    InventoryComparisonGUI(plugin, player1Uuid, player1Name, player2Uuid, player2Name, groupName, gameMode, ComparisonViewMode.ENDER_CHEST).open(player)
                }
            }
            .build()
        )

        // GameMode selector
        setItem(5, 4, GUIItemBuilder()
            .material(getMaterialForGameMode(gameMode))
            .name(messages.get("gui-compare-gamemode", "gamemode" to Labels.gameMode(messages, gameMode)))
            .lore(messages.lines("gui-compare-gamemode-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                val nextMode = getNextGameMode(gameMode)
                InventoryComparisonGUI(plugin, player1Uuid, player1Name, player2Uuid, player2Name, groupName, nextMode, viewMode).open(player)
            }
            .build()
        )

        // Stats comparison
        setItem(5, 6, createStatsComparisonItem())

        // Close button
        setItem(5, 8, GUIComponents.closeButton(messages))
    }

    private fun createPlayerHeader(name: String, hasData: Boolean): GUIItem {
        return GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(Component.text(name, if (hasData) NamedTextColor.GREEN else NamedTextColor.RED))
            .lore(messages.lines(if (hasData) "gui-compare-data-loaded" else "gui-compare-no-data"))
            .lore(messages.lines("gui-compare-lore-group-gamemode", "group" to groupName.toString(), "gamemode" to Labels.gameMode(messages, gameMode)))
            .build()
    }

    private fun createComparisonItem(thisItem: ItemStack?, otherItem: ItemStack?, slot: Int, isPlayer1: Boolean): GUIItem {
        if (thisItem == null || thisItem.type.isAir) {
            // Empty slot
            if (otherItem != null && !otherItem.type.isAir) {
                // Other player has item, highlight as missing
                return GUIItemBuilder()
                    .material(Material.RED_STAINED_GLASS_PANE)
                    .name(messages.get("gui-compare-empty"))
                    .lore(messages.lines("gui-compare-other-has", "amount" to otherItem.amount.toString()).map { Labels.withItem(it, otherItem.type, "") })
                    .build()
            } else {
                // Both empty
                return GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
            }
        }

        // Has item
        val itemClone = thisItem.clone()
        val meta = itemClone.itemMeta!!

        val lore = meta.lore()?.toMutableList() ?: mutableListOf()
        if (lore.isNotEmpty()) lore.add(Component.empty())
        lore += loreOf("gui-compare-heading")

        if (otherItem == null || otherItem.type.isAir) {
            // Only this player has the item
            lore += loreOf("gui-compare-unique-missing")
        } else if (thisItem.isSimilar(otherItem)) {
            if (thisItem.amount == otherItem.amount) {
                // Identical
                lore += loreOf("gui-compare-match-identical")
            } else {
                // Same item, different amount
                val diff = thisItem.amount - otherItem.amount
                val diffStr = if (diff > 0) "+$diff" else "$diff"
                lore += loreOf("gui-compare-differ-amount", "difference" to diffStr)
            }
        } else if (thisItem.type == otherItem.type) {
            // Same type, different metadata
            lore += loreOf("gui-compare-differ-metadata")
        } else {
            // Different item entirely
            lore += loreOf("gui-compare-differ-type").map { Labels.withItem(it, otherItem.type, "") }
        }

        meta.lore(lore)
        itemClone.itemMeta = meta

        return GUIItem(itemClone)
    }

    private fun createArmorComparisonItem(thisItem: ItemStack?, otherItem: ItemStack?, slotName: String, isPlayer1: Boolean): GUIItem {
        if (thisItem == null || thisItem.type.isAir) {
            if (otherItem != null && !otherItem.type.isAir) {
                return GUIItemBuilder()
                    .material(Material.RED_STAINED_GLASS_PANE)
                    .name(messages.get("gui-compare-empty-slot-missing", "slot" to slotName))
                    .lore(messages.lines("gui-compare-lore-other-player-has").map { Labels.withItem(it, otherItem.type, "", "{type}") })
                    .build()
            }
            return GUIItemBuilder()
                .material(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
                .name(messages.get("gui-compare-empty-slot", "slot" to slotName))
                .build()
        }

        val item = thisItem.clone()
        val meta = item.itemMeta!!
        val lore = meta.lore()?.toMutableList() ?: mutableListOf()
        if (lore.isNotEmpty()) lore.add(Component.empty())

        if (otherItem == null || otherItem.type.isAir) {
            lore += loreOf("gui-compare-unique")
        } else if (thisItem.isSimilar(otherItem)) {
            lore += loreOf("gui-compare-match")
        } else {
            lore += loreOf("gui-compare-differ")
        }

        meta.lore(lore)
        item.itemMeta = meta
        return GUIItem(item)
    }

    private fun createOffhandComparisonItem(thisItem: ItemStack?, otherItem: ItemStack?, isPlayer1: Boolean): GUIItem {
        return createArmorComparisonItem(thisItem, otherItem, messages.getRaw("gui-compare-slot-offhand"), isPlayer1)
    }

    private fun createStatsComparisonItem(): GUIItem {
        val data1 = player1Data
        val data2 = player2Data

        return GUIItemBuilder()
            .material(Material.COMPARATOR)
            .name(messages.get("gui-compare-stats-comparison"))
            .lore("")
            .lore(messages.lines("gui-compare-stats-lore",
                "health" to "${data1?.health ?: 0}", "other_health" to "${data2?.health ?: 0}",
                "food" to "${data1?.foodLevel ?: 0}", "other_food" to "${data2?.foodLevel ?: 0}",
                "level" to "${data1?.level ?: 0}", "other_level" to "${data2?.level ?: 0}",
                "xp" to String.format("%.1f", (data1?.experience ?: 0f) * 100),
                "other_xp" to String.format("%.1f", (data2?.experience ?: 0f) * 100)))
            .build()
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
        // Already filled in setupItems
    }
}
