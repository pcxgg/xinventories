package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.InventoryTemplate
import sh.pcx.ashlar.inventories.internal.service.BulkOperationProgress
import sh.pcx.ashlar.inventories.internal.service.BulkOperationType
import java.io.File
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for performing bulk operations on player inventories.
 *
 * Features:
 * - Select target group from list
 * - Select operation type (clear, apply template, reset stats, export)
 * - For template operations: select template
 * - Confirmation dialog with affected player count
 * - Progress indicator during operation
 * - Results summary when complete
 * - Cancel button for running operations
 */
class BulkOperationsGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Clear inventories
        setItem(1, 2, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-bulk-clear-inventories"))
            .lore(messages.lines("gui-bulk-clear-inventories-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationGroupSelectGUI(plugin, BulkOperationType.CLEAR).open(player)
            }
            .build()
        )

        // Apply template
        setItem(1, 4, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-bulk-apply-template"))
            .lore(messages.lines("gui-bulk-apply-template-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationGroupSelectGUI(plugin, BulkOperationType.APPLY_TEMPLATE).open(player)
            }
            .build()
        )

        // Reset stats
        setItem(1, 6, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-bulk-reset-stats"))
            .lore(messages.lines("gui-bulk-reset-stats-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationGroupSelectGUI(plugin, BulkOperationType.RESET_STATS).open(player)
            }
            .build()
        )

        // Export data
        setItem(2, 4, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-bulk-export-data"))
            .lore(messages.lines("gui-bulk-export-data-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationGroupSelectGUI(plugin, BulkOperationType.EXPORT).open(player)
            }
            .build()
        )

        // Active operations
        val activeOps = plugin.serviceManager.bulkOperationService.getActiveOperations()
        if (activeOps.isNotEmpty()) {
            setItem(0, 4, GUIItemBuilder()
                .material(Material.CLOCK)
                .name(messages.get("gui-bulk-active-operations"))
                .lore(messages.lines("gui-bulk-active-operations-lore", "count" to activeOps.size.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkOperationStatusGUI(plugin).open(player)
                }
                .build()
            )
        }

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-bulk-back"))
            .lore(messages.lines("gui-bulk-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-bulk-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for selecting a group for bulk operations.
 */
class BulkOperationGroupSelectGUI(
    plugin: PluginContext,
    private val operationType: BulkOperationType,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-select-group-title", "operation" to operationType.name),
    54
) {

    private val itemsPerPage = 45
    private val groups = plugin.serviceManager.groupService.getAllGroups()
        .sortedBy { it.name.lowercase() }

    // Players with data per group, read before the menu opens.
    private var playerCounts: Map<String, Int> = emptyMap()

    override fun open(player: Player) = openAfterLoading(player) {
        playerCounts = offThread { playerCountsByGroup(plugin) }
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (groups.isEmpty()) 0 else (groups.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-bulk-back"))
            .lore(messages.lines("gui-bulk-back-to-operations-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationsGUI(plugin).open(player)
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-bulk-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkOperationGroupSelectGUI(plugin, operationType, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-bulk-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-bulk-groups-page-lore", "count" to groups.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-bulk-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkOperationGroupSelectGUI(plugin, operationType, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-bulk-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate groups
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, groups.size)

        for (i in startIndex until endIndex) {
            val group = groups[i]
            val slot = i - startIndex

            val playerCount = playerCounts[group.name] ?: 0
            val material = if (group.isDefault) Material.ENDER_CHEST else Material.CHEST
            val color = if (group.isDefault) NamedTextColor.LIGHT_PURPLE else NamedTextColor.AQUA

            setItem(slot, GUIItemBuilder()
                .material(material)
                .name(group.name, color)
                .lore(messages.lines("gui-bulk-group-lore", "players" to playerCount.toString(), "worlds" to group.worlds.size.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    when (operationType) {
                        BulkOperationType.APPLY_TEMPLATE -> {
                            BulkTemplateSelectGUI(plugin, group).open(player)
                        }
                        else -> {
                            BulkOperationConfirmGUI(plugin, group, operationType).open(player)
                        }
                    }
                }
                .build()
            )
        }
    }


    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for selecting a template for bulk apply operations.
 */
class BulkTemplateSelectGUI(
    plugin: PluginContext,
    private val group: Group,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-select-template-title", "group" to group.name),
    54
) {

    private val itemsPerPage = 45
    private val templates = plugin.serviceManager.templateService.getAllTemplates()
        .sortedBy { it.name.lowercase() }

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (templates.isEmpty()) 0 else (templates.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-bulk-back"))
            .lore(messages.lines("gui-bulk-back-to-groups-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationGroupSelectGUI(plugin, BulkOperationType.APPLY_TEMPLATE).open(player)
            }
            .build()
        )

        // Info if no templates
        if (templates.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-bulk-no-templates"))
                .lore(messages.lines("gui-bulk-no-templates-lore"))
                .build()
            )
        }

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-bulk-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkTemplateSelectGUI(plugin, group, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-bulk-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-bulk-templates-page-lore", "count" to templates.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-bulk-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkTemplateSelectGUI(plugin, group, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-bulk-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate templates
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, templates.size)

        for (i in startIndex until endIndex) {
            val template = templates[i]
            val slot = i - startIndex

            setItem(slot, GUIItemBuilder()
                .material(Material.CHEST)
                .name(template.getEffectiveDisplayName(), NamedTextColor.GOLD)
                .lore(messages.lines("gui-bulk-template-id", "template" to template.name))
                .apply {
                    template.description?.let { lore(it) }
                }
                .lore(messages.lines("gui-bulk-click-to-select"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    BulkOperationConfirmGUI(plugin, group, BulkOperationType.APPLY_TEMPLATE, template).open(player)
                }
                .build()
            )
        }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for confirming a bulk operation.
 */
class BulkOperationConfirmGUI(
    plugin: PluginContext,
    private val group: Group,
    private val operationType: BulkOperationType,
    private val template: InventoryTemplate? = null
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-confirm-title", "operation" to operationType.name),
    27
) {

    private var playerCount: Int = 0

    override fun open(player: Player) = openAfterLoading(player) {
        playerCount = offThread { playerCountsByGroup(plugin)[group.name] ?: 0 }
        setupItems()
    }


    private fun setupItems() {
        val warningColor = when (operationType) {
            BulkOperationType.CLEAR -> Material.RED_STAINED_GLASS_PANE
            else -> Material.YELLOW_STAINED_GLASS_PANE
        }

        fillBorder(GUIComponents.filler(warningColor))

        // Operation info
        val infoMaterial = when (operationType) {
            BulkOperationType.CLEAR -> Material.TNT
            BulkOperationType.APPLY_TEMPLATE -> Material.CHEST
            BulkOperationType.RESET_STATS -> Material.EXPERIENCE_BOTTLE
            BulkOperationType.EXPORT -> Material.WRITABLE_BOOK
        }

        val infoColor = when (operationType) {
            BulkOperationType.CLEAR -> NamedTextColor.RED
            BulkOperationType.APPLY_TEMPLATE -> NamedTextColor.GREEN
            BulkOperationType.RESET_STATS -> NamedTextColor.YELLOW
            BulkOperationType.EXPORT -> NamedTextColor.AQUA
        }

        setItem(1, 4, GUIItemBuilder()
            .material(infoMaterial)
            .name(messages.get("gui-bulk-confirm-operation", "operation" to getOperationName()).colorIfAbsent(infoColor))
            .lore(messages.lines("gui-bulk-confirm-group", "group" to group.name, "players" to playerCount.toString()))
            .apply {
                if (template != null) {
                    lore(messages.lines("gui-bulk-confirm-template", "template" to template.name))
                }
            }
            .lore(messages.lines("gui-bulk-blank"))
            .apply {
                when (operationType) {
                    BulkOperationType.CLEAR -> {
                        lore(messages.lines("gui-bulk-warning-clear"))
                    }
                    BulkOperationType.APPLY_TEMPLATE -> {
                        lore(messages.lines("gui-bulk-warning-template"))
                    }
                    BulkOperationType.RESET_STATS -> {
                        lore(messages.lines("gui-bulk-warning-stats"))
                    }
                    BulkOperationType.EXPORT -> {
                        lore(messages.lines("gui-bulk-warning-export"))
                    }
                }
            }
            .build()
        )

        // Confirm button
        setItem(1, 2, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-bulk-confirm"))
            .lore(messages.lines("gui-bulk-confirm-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                executeOperation(player)
            }
            .build()
        )

        // Cancel button
        setItem(1, 6, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-bulk-cancel"))
            .lore(messages.lines("gui-bulk-cancel-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationsGUI(plugin).open(player)
            }
            .build()
        )
    }

    private fun getOperationName(): String = when (operationType) {
        BulkOperationType.CLEAR -> messages.getRaw("gui-bulk-operation-clear")
        BulkOperationType.APPLY_TEMPLATE -> messages.getRaw("gui-bulk-operation-template")
        BulkOperationType.RESET_STATS -> messages.getRaw("gui-bulk-operation-stats")
        BulkOperationType.EXPORT -> messages.getRaw("gui-bulk-operation-export")
    }

    private fun executeOperation(player: Player) {
        player.closeInventory()
        messages.sendRaw(player, "gui-bulk-starting", "operation" to getOperationName().lowercase())

        // The operation runs in the background; its report comes back on the player's thread.
        launchFor(player) {
            val result = when (operationType) {
                BulkOperationType.CLEAR -> {
                    plugin.serviceManager.bulkOperationService.clearGroup(player, group.name)
                }
                BulkOperationType.APPLY_TEMPLATE -> {
                    plugin.serviceManager.bulkOperationService.applyTemplateToGroup(
                        player, group.name, template!!.name
                    )
                }
                BulkOperationType.RESET_STATS -> {
                    plugin.serviceManager.bulkOperationService.resetStatsForGroup(player, group.name)
                }
                BulkOperationType.EXPORT -> {
                    val exportFile = File(plugin.plugin.dataFolder, "exports/${group.name}-${System.currentTimeMillis()}.json")
                    plugin.serviceManager.bulkOperationService.exportGroup(player, group.name, exportFile)
                }
            }

            val counts = arrayOf(
                "operation" to getOperationName(), "success" to result.successCount.toString(),
                "total" to result.totalPlayers.toString(), "duration" to result.durationMs.toString()
            )
            if (result.failCount > 0) {
                messages.sendRaw(player, "gui-bulk-complete-with-failures", *counts)
                messages.sendRaw(player, "gui-bulk-failed-players", "count" to result.failCount.toString())
            } else {
                messages.sendRaw(player, "gui-bulk-complete", *counts)
            }

            if (result.error != null) {
                messages.sendRaw(player, "gui-bulk-error", "error" to messages.describe(player, result.problem))
            }
        }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val warningColor = when (operationType) {
            BulkOperationType.CLEAR -> Material.RED_STAINED_GLASS_PANE
            else -> Material.YELLOW_STAINED_GLASS_PANE
        }
        val filler = GUIComponents.filler(warningColor)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for viewing active bulk operation status.
 */
class BulkOperationStatusGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-bulk-status-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        val activeOps = plugin.serviceManager.bulkOperationService.getActiveOperations()

        if (activeOps.isEmpty()) {
            setItem(1, 4, GUIItemBuilder()
                .material(Material.CLOCK)
                .name(messages.get("gui-bulk-no-active-operations"))
                .lore(messages.lines("gui-bulk-no-active-operations-lore"))
                .build()
            )
        } else {
            // Show first few active operations
            var slot = 10
            for (op in activeOps.take(5)) {
                setItem(slot, createOperationItem(op))
                slot++
            }
        }

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-bulk-back"))
            .lore(messages.lines("gui-bulk-back-to-operations-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationsGUI(plugin).open(player)
            }
            .build()
        )

        // Refresh button
        setItem(2, 4, GUIItemBuilder()
            .material(Material.SUNFLOWER)
            .name(messages.get("gui-bulk-refresh"))
            .lore(messages.lines("gui-bulk-refresh-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationStatusGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-bulk-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createOperationItem(progress: BulkOperationProgress) = GUIItemBuilder()
        .material(Material.CLOCK)
        .name(progress.operationType.name, NamedTextColor.GOLD)
        .lore(messages.lines("gui-bulk-progress-lore", "group" to progress.group, "percent" to progress.percentComplete.toString(), "processed" to progress.processed.toString(), "total" to progress.totalPlayers.toString(), "successful" to progress.successful.toString(), "failed" to progress.failed.toString()))
        .onClick { event ->
            val player = event.whoClicked as Player
            plugin.scope.launch(plugin.dispatcherFor(player)) {
                val cancelled = plugin.serviceManager.bulkOperationService.cancelOperation(progress.operationId)
                if (cancelled) {
                    messages.sendRaw(player, "gui-bulk-cancelled")
                } else {
                    messages.sendRaw(player, "gui-bulk-cancel-failed")
                }
                BulkOperationStatusGUI(plugin).open(player)
            }
        }
        .build()

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/** How many stored players have data in each group (reads every stored player: call off-thread). */
private suspend fun playerCountsByGroup(plugin: PluginContext): Map<String, Int> {
    val storageService = plugin.serviceManager.storageService
    val counts = mutableMapOf<String, Int>()
    for (uuid in storageService.getAllPlayerUUIDs()) {
        storageService.getPlayerGroups(uuid).forEach { counts[it] = (counts[it] ?: 0) + 1 }
    }
    return counts
}
