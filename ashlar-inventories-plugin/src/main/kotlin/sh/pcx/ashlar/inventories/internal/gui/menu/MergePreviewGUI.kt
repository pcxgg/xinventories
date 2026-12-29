package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.service.ConflictResolution
import sh.pcx.ashlar.inventories.internal.service.MergeConflict
import sh.pcx.ashlar.inventories.internal.service.PendingMerge
import sh.pcx.ashlar.inventories.internal.service.SlotType
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.platform.lore

/**
 * GUI for previewing and resolving merge conflicts.
 *
 * Layout (54 slots - 6 rows):
 * Row 0: Header info
 * Row 1-2: Source inventory preview (18 slots)
 * Row 3: Conflict indicators / divider
 * Row 4-5: Target inventory preview (18 slots) + action buttons
 */
class MergePreviewGUI(
    plugin: PluginContext,
    private val admin: Player,
    private val pendingMerge: PendingMerge
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-merge-title", "source" to pendingMerge.sourceGroup, "target" to pendingMerge.targetGroup),
    54
) {

    private val conflictSlots = mutableSetOf<Int>()

    init {
        setupItems()
    }

    private fun setupItems() {
        // Row 0: Header info
        setupHeaderRow()

        // Row 1-2: Source inventory (slots 9-26)
        setupSourceInventory()

        // Row 3: Divider with conflict indicators
        setupDividerRow()

        // Row 4-5: Target inventory (slots 36-53) with action buttons
        setupTargetInventory()

        // Action buttons
        setupActionButtons()
    }

    private fun setupHeaderRow() {
        // Fill header with decorative glass
        for (i in 0..8) {
            setItem(i, GUIComponents.filler())
        }

        // Player info
        setItem(1, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-merge-player", "player" to pendingMerge.sourceData.playerName.toString()))
            .lore(messages.lines("gui-merge-player-lore"))
            .build()
        )

        // Source group info
        setItem(3, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-merge-source", "group" to pendingMerge.sourceGroup.toString()))
            .lore(messages.lines("gui-merge-source-lore", "items" to countItems(pendingMerge.sourceData.mainInventory).toString(), "armor" to pendingMerge.sourceData.armorInventory.size.toString(), "level" to pendingMerge.sourceData.level.toString()))
            .build()
        )

        // Strategy info
        setItem(4, GUIItemBuilder()
            .material(Material.COMPARATOR)
            .name(messages.get("gui-merge-strategy", "strategy" to strategyName()))
            .lore(getStrategyDescription())
            .build()
        )

        // Target group info
        setItem(5, GUIItemBuilder()
            .material(Material.ENDER_CHEST)
            .name(messages.get("gui-merge-target", "group" to pendingMerge.targetGroup.toString()))
            .lore(messages.lines("gui-merge-target-lore", "items" to countItems(pendingMerge.targetData.mainInventory).toString(), "armor" to pendingMerge.targetData.armorInventory.size.toString(), "level" to pendingMerge.targetData.level.toString()))
            .build()
        )

        // Conflict count
        val conflictCount = pendingMerge.conflicts.size
        val unresolvedCount = pendingMerge.conflicts.count { it.resolution == ConflictResolution.PENDING }
        setItem(7, GUIItemBuilder()
            .material(if (unresolvedCount > 0) Material.ORANGE_WOOL else Material.LIME_WOOL)
            .name((if (conflictCount == 0) messages.get("gui-merge-no-conflicts") else messages.get("gui-merge-conflicts", "count" to conflictCount.toString()))
                .colorIfAbsent(if (unresolvedCount > 0) NamedTextColor.GOLD else NamedTextColor.GREEN))
            .lore(if (unresolvedCount > 0) messages.lines("gui-merge-unresolved", "count" to unresolvedCount.toString()) else messages.lines("gui-merge-all-resolved"))
            .build()
        )
    }

    private fun setupSourceInventory() {
        // Label
        setItem(9, GUIItemBuilder()
            .material(Material.CYAN_STAINED_GLASS_PANE)
            .name(messages.get("gui-merge-source-inventory"))
            .build()
        )

        // Display first 17 slots of source inventory (slots 10-26)
        for (i in 0..16) {
            val guiSlot = 10 + i
            val item = pendingMerge.sourceData.mainInventory[i]

            if (item != null) {
                val isConflict = pendingMerge.conflicts.any { it.slot == i && it.slotType == SlotType.MAIN_INVENTORY }
                if (isConflict) {
                    conflictSlots.add(guiSlot)
                    setItem(guiSlot, createConflictSourceItem(item, i))
                } else {
                    setItem(guiSlot, GUIItem(item.clone()))
                }
            } else {
                setItem(guiSlot, GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE))
            }
        }
    }

    private fun setupDividerRow() {
        // Row 3: Divider (slots 27-35)
        for (i in 27..35) {
            val slotIndex = i - 27

            // Check if this slot has a conflict
            val conflict = pendingMerge.conflicts.find {
                it.slotType == SlotType.MAIN_INVENTORY && it.slot == slotIndex
            }

            if (conflict != null) {
                setItem(i, createConflictIndicator(conflict))
            } else {
                setItem(i, GUIComponents.filler(Material.GRAY_STAINED_GLASS_PANE))
            }
        }
    }

    private fun setupTargetInventory() {
        // Label
        setItem(36, GUIItemBuilder()
            .material(Material.LIME_STAINED_GLASS_PANE)
            .name(messages.get("gui-merge-target-inventory"))
            .build()
        )

        // Display first 17 slots of target inventory (slots 37-53)
        for (i in 0..16) {
            val guiSlot = 37 + i
            val item = pendingMerge.targetData.mainInventory[i]

            if (item != null) {
                val isConflict = pendingMerge.conflicts.any { it.slot == i && it.slotType == SlotType.MAIN_INVENTORY }
                if (isConflict) {
                    conflictSlots.add(guiSlot)
                    setItem(guiSlot, createConflictTargetItem(item, i))
                } else {
                    setItem(guiSlot, GUIItem(item.clone()))
                }
            } else {
                setItem(guiSlot, GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE))
            }
        }
    }

    private fun setupActionButtons() {
        // Confirm button (slot 45)
        val unresolvedCount = pendingMerge.conflicts.count { it.resolution == ConflictResolution.PENDING }
        val canConfirm = unresolvedCount == 0

        setItem(45, GUIItemBuilder()
            .material(if (canConfirm) Material.LIME_WOOL else Material.GRAY_WOOL)
            .name(messages.get(if (canConfirm) "gui-merge-confirm" else "gui-merge-resolve-first"))
            .lore(if (canConfirm) messages.lines("gui-merge-confirm-lore") else messages.lines("gui-merge-resolve-first-lore", "count" to unresolvedCount.toString()))
            .onClick { event ->
                if (canConfirm) {
                    val player = event.whoClicked as Player
                    player.closeInventory()

                    plugin.scope.launch(plugin.dispatcherFor(player)) {
                        val result = offThread { plugin.serviceManager.mergeService.confirmMerge(player.uniqueId) }
                        if (result.success) {
                            plugin.serviceManager.messageService.sendRaw(player, "merge-confirmed",
                                "player" to pendingMerge.sourceData.playerName,
                                "source" to pendingMerge.sourceGroup,
                                "target" to pendingMerge.targetGroup
                            )
                        } else {
                            plugin.serviceManager.messageService.sendRaw(player, "merge-failed",
                                "error" to messages.describe(player, result.failure)
                            )
                        }
                    }
                }
            }
            .build()
        )

        // Cancel button (slot 53)
        setItem(53, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-merge-cancel"))
            .lore(messages.lines("gui-merge-cancel-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                plugin.serviceManager.mergeService.cancelMerge(player.uniqueId)
                player.closeInventory()
                plugin.serviceManager.messageService.sendRaw(player, "merge-cancelled")
            }
            .build()
        )

        // Keep all source button (slot 47)
        if (pendingMerge.conflicts.isNotEmpty()) {
            setItem(47, GUIItemBuilder()
                .material(Material.CYAN_WOOL)
                .name(messages.get("gui-merge-keep-all-source"))
                .lore(messages.lines("gui-merge-keep-all-source-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    resolveAllConflicts(ConflictResolution.KEEP_SOURCE)
                    MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
                }
                .build()
            )

            // Keep all target button (slot 49)
            setItem(49, GUIItemBuilder()
                .material(Material.LIME_WOOL)
                .name(messages.get("gui-merge-keep-all-target"))
                .lore(messages.lines("gui-merge-keep-all-target-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    resolveAllConflicts(ConflictResolution.KEEP_TARGET)
                    MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
                }
                .build()
            )

            // Combine all button (slot 51)
            setItem(51, GUIItemBuilder()
                .material(Material.YELLOW_WOOL)
                .name(messages.get("gui-merge-combine-all"))
                .lore(messages.lines("gui-merge-combine-all-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    resolveAllConflicts(ConflictResolution.COMBINE)
                    MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
                }
                .build()
            )
        }
    }

    private fun createConflictSourceItem(item: ItemStack, slot: Int): GUIItem {
        val displayItem = item.clone()
        val meta = displayItem.itemMeta!!
        val existingLore = meta.lore() ?: mutableListOf()
        if (existingLore.isNotEmpty()) existingLore.add(Component.empty())
        existingLore += loreOf("gui-merge-conflict-source", "slot" to (slot + 1).toString())
        meta.lore(existingLore)
        displayItem.itemMeta = meta

        return GUIItem(displayItem) { event ->
            val player = event.whoClicked as Player
            plugin.serviceManager.mergeService.resolveConflict(player.uniqueId, slot, ConflictResolution.KEEP_SOURCE)
            MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
        }
    }

    private fun createConflictTargetItem(item: ItemStack, slot: Int): GUIItem {
        val displayItem = item.clone()
        val meta = displayItem.itemMeta!!
        val existingLore = meta.lore() ?: mutableListOf()
        if (existingLore.isNotEmpty()) existingLore.add(Component.empty())
        existingLore += loreOf("gui-merge-conflict-target", "slot" to (slot + 1).toString())
        meta.lore(existingLore)
        displayItem.itemMeta = meta

        return GUIItem(displayItem) { event ->
            val player = event.whoClicked as Player
            plugin.serviceManager.mergeService.resolveConflict(player.uniqueId, slot, ConflictResolution.KEEP_TARGET)
            MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
        }
    }

    private fun createConflictIndicator(conflict: MergeConflict): GUIItem {
        val material = when (conflict.resolution) {
            ConflictResolution.PENDING -> Material.ORANGE_STAINED_GLASS_PANE
            ConflictResolution.KEEP_SOURCE -> Material.CYAN_STAINED_GLASS_PANE
            ConflictResolution.KEEP_TARGET -> Material.LIME_STAINED_GLASS_PANE
            ConflictResolution.COMBINE -> Material.YELLOW_STAINED_GLASS_PANE
        }

        val statusText = when (conflict.resolution) {
            ConflictResolution.PENDING -> messages.getRaw("gui-merge-resolution-pending")
            ConflictResolution.KEEP_SOURCE -> messages.getRaw("gui-merge-resolution-source")
            ConflictResolution.KEEP_TARGET -> messages.getRaw("gui-merge-resolution-target")
            ConflictResolution.COMBINE -> messages.getRaw("gui-merge-resolution-combine")
        }

        return GUIItemBuilder()
            .material(material)
            // Slots are counted from 1 for people, as the player's inventory screen has no numbers.
            .name(messages.get("gui-merge-slot", "slot" to (conflict.slot + 1).toString(), "status" to statusText).colorIfAbsent(
                when (conflict.resolution) {
                    ConflictResolution.PENDING -> NamedTextColor.GOLD
                    ConflictResolution.KEEP_SOURCE -> NamedTextColor.AQUA
                    ConflictResolution.KEEP_TARGET -> NamedTextColor.GREEN
                    ConflictResolution.COMBINE -> NamedTextColor.YELLOW
                }
            ))
            .lore(loreOf("gui-merge-lore-source-x-target",
                "source_amount" to (conflict.sourceItem?.amount ?: 0).toString(),
                "target_amount" to (conflict.targetItem?.amount ?: 0).toString()).map { line ->
                // Minecraft's own item names, in the viewer's language
                val empty = messages.getRaw("gui-merge-empty")
                Labels.withItem(Labels.withItem(line, conflict.sourceItem?.type, empty, "{source}"), conflict.targetItem?.type, empty, "{target}")
            })
            .onClick { event ->
                val player = event.whoClicked as Player
                val nextResolution = when (conflict.resolution) {
                    ConflictResolution.PENDING -> ConflictResolution.KEEP_SOURCE
                    ConflictResolution.KEEP_SOURCE -> ConflictResolution.KEEP_TARGET
                    ConflictResolution.KEEP_TARGET -> ConflictResolution.COMBINE
                    ConflictResolution.COMBINE -> ConflictResolution.KEEP_SOURCE
                }
                plugin.serviceManager.mergeService.resolveConflict(player.uniqueId, conflict.slot, nextResolution)
                MergePreviewGUI(plugin, admin, plugin.serviceManager.mergeService.getPendingMerge(player.uniqueId)!!).open(player)
            }
            .build()
    }

    private fun resolveAllConflicts(resolution: ConflictResolution) {
        for (conflict in pendingMerge.conflicts) {
            plugin.serviceManager.mergeService.resolveConflict(admin.uniqueId, conflict.slot, resolution)
        }
    }

    private fun countItems(inventory: Map<Int, ItemStack>): Int {
        return inventory.values.sumOf { it.amount }
    }

    private fun strategyName(): String = when (pendingMerge.strategy) {
        sh.pcx.ashlar.inventories.internal.service.MergeStrategy.COMBINE -> messages.getRaw("label-merge-strategy-combine")
        sh.pcx.ashlar.inventories.internal.service.MergeStrategy.REPLACE -> messages.getRaw("label-merge-strategy-replace")
        sh.pcx.ashlar.inventories.internal.service.MergeStrategy.KEEP_HIGHER -> messages.getRaw("label-merge-strategy-keep-higher")
        sh.pcx.ashlar.inventories.internal.service.MergeStrategy.MANUAL -> messages.getRaw("label-merge-strategy-manual")
    }

    private fun getStrategyDescription(): List<Component> {
        return when (pendingMerge.strategy) {
            sh.pcx.ashlar.inventories.internal.service.MergeStrategy.COMBINE -> messages.lines("gui-merge-strategy-combine")
            sh.pcx.ashlar.inventories.internal.service.MergeStrategy.REPLACE -> messages.lines("gui-merge-strategy-replace")
            sh.pcx.ashlar.inventories.internal.service.MergeStrategy.KEEP_HIGHER -> messages.lines("gui-merge-strategy-keep-higher")
            sh.pcx.ashlar.inventories.internal.service.MergeStrategy.MANUAL -> messages.lines("gui-merge-strategy-manual")
        }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        // Don't fill - we handle all slots explicitly
    }
}
