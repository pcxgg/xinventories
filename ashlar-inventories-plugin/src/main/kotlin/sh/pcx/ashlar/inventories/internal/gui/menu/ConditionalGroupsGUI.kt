package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.ComparisonOperator
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.GroupConditions
import sh.pcx.ashlar.inventories.internal.model.PlaceholderCondition
import sh.pcx.ashlar.inventories.internal.model.TimeRange
import sh.pcx.ashlar.inventories.internal.util.Logging
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for editing conditional group assignments.
 *
 * Features:
 * - Select group to configure conditions
 * - Visual condition builder:
 *   - Permission condition (anvil input for permission node)
 *   - Schedule condition (time range selector)
 *   - Placeholder condition (placeholder + operator + value)
 * - Add/remove conditions
 * - Toggle require-all vs require-any
 * - Test condition against a player
 * - Save/cancel buttons
 */
class ConditionalGroupsGUI(
    plugin: PluginContext,
    private val groupName: String
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-conditions-title", "group" to groupName),
    54
) {
    private val group: Group? = plugin.serviceManager.groupService.getGroup(groupName)

    // Working copy of conditions for editing
    private var workingConditions: GroupConditions = group?.conditions?.copy() ?: GroupConditions.empty()

    // Track if changes have been made
    private var hasChanges: Boolean = false

    // Current page for placeholder conditions list
    private var currentPage: Int = 0

    // Date/time formatter

    init {
        setupItems()
    }

    private fun setupItems() {
        items.clear()

        if (group == null) {
            // Group not found
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-conditions-group-not-found"))
                .lore(messages.lines("gui-conditions-group-not-found-lore", "group" to groupName))
                .build()
            )
            setItem(49, GUIComponents.closeButton(messages))
            return
        }

        // Fill border
        fillBorder(GUIComponents.filler())

        // === Row 0: Mode toggle ===

        // Require all/any toggle
        setItem(4, createRequireModeToggle())

        // === Row 1: Permission condition ===

        setItem(10, GUIItemBuilder()
            .material(Material.NAME_TAG)
            .name(messages.get("gui-conditions-permission-condition"))
            .lore(workingConditions.permission?.let { messages.lines("gui-conditions-current", "value" to it) }
                ?: messages.lines("gui-conditions-not-set"))
            .lore(messages.lines("gui-conditions-lore-left-click-set"))
            .onClick { event ->
                when (event.click) {
                    ClickType.RIGHT, ClickType.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(permission = null)
                        hasChanges = true
                        setupItems()
                        refreshInventory()
                    }
                    else -> {
                        val player = event.whoClicked as Player
                        startPermissionInput(player)
                    }
                }
            }
            .build()
        )

        // Permission info
        setItem(11, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-conditions-permission-info"))
            .lore(messages.lines("gui-conditions-permission-info-lore"))
            .build()
        )

        // === Row 2: Schedule conditions ===

        setItem(19, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-conditions-schedule-conditions"))
            .lore(messages.lines("gui-conditions-schedule-conditions-lore"))
            .apply {
                val schedules = workingConditions.schedule
                if (schedules.isNullOrEmpty()) {
                    lore(messages.lines("gui-conditions-no-schedules"))
                } else {
                    schedules.take(5).forEach { range ->
                        val start = HistoryText.dateTime(messages, null, range.getStartZoned())
                        val end = HistoryText.dateTime(messages, null, range.getEndZoned())
                        lore(messages.lines("gui-conditions-schedule-entry", "start" to start, "end" to end))
                    }
                    if (schedules.size > 5) {
                        lore(messages.lines("gui-conditions-more", "count" to (schedules.size - 5).toString()))
                    }
                }
            }
            .lore(messages.lines("gui-conditions-lore-left-click-add"))
            .onClick { event ->
                when (event.click) {
                    ClickType.RIGHT, ClickType.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(schedule = null)
                        hasChanges = true
                        setupItems()
                        refreshInventory()
                    }
                    else -> {
                        val player = event.whoClicked as Player
                        startScheduleInput(player)
                    }
                }
            }
            .build()
        )

        // Schedule info
        setItem(20, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-conditions-schedule-info"))
            .lore(messages.lines("gui-conditions-schedule-info-lore"))
            .build()
        )

        // === Row 2 continued: Cron condition ===

        setItem(23, GUIItemBuilder()
            .material(Material.REPEATER)
            .name(messages.get("gui-conditions-cron-condition"))
            .lore(workingConditions.cron?.let { messages.lines("gui-conditions-current", "value" to it) }
                ?: messages.lines("gui-conditions-not-set"))
            .lore(messages.lines("gui-conditions-lore-left-click-set-2"))
            .onClick { event ->
                when (event.click) {
                    ClickType.RIGHT, ClickType.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(cron = null)
                        hasChanges = true
                        setupItems()
                        refreshInventory()
                    }
                    else -> {
                        val player = event.whoClicked as Player
                        startCronInput(player)
                    }
                }
            }
            .build()
        )

        // Cron info
        setItem(24, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-conditions-cron-info"))
            .lore(messages.lines("gui-conditions-cron-info-lore"))
            .build()
        )

        // === Row 3: Placeholder conditions ===

        setItem(28, GUIItemBuilder()
            .material(Material.OAK_SIGN)
            .name(messages.get("gui-conditions-placeholder-conditions"))
            .lore(messages.lines("gui-conditions-placeholder-conditions-lore"))
            .apply {
                val placeholders = workingConditions.getAllPlaceholderConditions()
                if (placeholders.isEmpty()) {
                    lore(messages.lines("gui-conditions-no-placeholders"))
                } else {
                    placeholders.take(5).forEach { cond ->
                        lore(messages.lines("gui-conditions-placeholder-entry", "condition" to cond.toDisplayString()))
                    }
                    if (placeholders.size > 5) {
                        lore(messages.lines("gui-conditions-more", "count" to (placeholders.size - 5).toString()))
                    }
                }
            }
            .lore(messages.lines("gui-conditions-lore-left-click-add-2"))
            .onClick { event ->
                when (event.click) {
                    ClickType.RIGHT, ClickType.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(
                            placeholder = null,
                            placeholders = null
                        )
                        hasChanges = true
                        setupItems()
                        refreshInventory()
                    }
                    else -> {
                        val player = event.whoClicked as Player
                        startPlaceholderInput(player)
                    }
                }
            }
            .build()
        )

        // Placeholder info
        setItem(29, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-conditions-placeholder-info"))
            .lore(messages.lines("gui-conditions-placeholder-info-lore"))
            .build()
        )

        // === Row 3 continued: Placeholder list (paginated) ===
        setupPlaceholderList()

        // === Row 4: Test condition ===

        setItem(40, GUIItemBuilder()
            .material(Material.ENDER_EYE)
            .name(messages.get("gui-conditions-test-conditions"))
            .lore(messages.lines("gui-conditions-test-conditions-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                testConditionsAgainstPlayer(player, player)
            }
            .build()
        )

        // === Row 5: Navigation and actions ===

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-conditions-back"))
            .lore(messages.lines("gui-conditions-back-lore"))
            .lore(messages.lines(if (hasChanges) "gui-conditions-unsaved-warning" else "gui-conditions-no-unsaved"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupListGUI(plugin).open(player)
            }
            .build()
        )

        // Cancel button
        setItem(47, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-conditions-cancel"))
            .lore(messages.lines("gui-conditions-cancel-lore"))
            .onClick { event ->
                hasChanges = false
                workingConditions = group.conditions?.copy() ?: GroupConditions.empty()
                setupItems()
                refreshInventory()
                val player = event.whoClicked as Player
                messages.sendRaw(player, "gui-conditions-discarded")
            }
            .build()
        )

        // Save button
        setItem(51, GUIItemBuilder()
            .material(if (hasChanges) Material.LIME_WOOL else Material.GRAY_WOOL)
            .name(messages.get(if (hasChanges) "gui-conditions-save" else "gui-conditions-no-changes"))
            .lore(messages.lines(if (hasChanges) "gui-conditions-save-lore" else "gui-conditions-no-changes-lore"))
            .onClick { event ->
                if (hasChanges) {
                    saveChanges()
                    val player = event.whoClicked as Player
                    messages.sendRaw(player, "gui-conditions-saved")
                    setupItems()
                    refreshInventory()
                }
            }
            .build()
        )

        // Close button
        setItem(53, GUIComponents.closeButton(messages))
    }

    private fun createRequireModeToggle(): GUIItem {
        val requireAll = workingConditions.requireAll
        return GUIItemBuilder()
            .material(if (requireAll) Material.IRON_BARS else Material.STRING)
            .name(messages.get(if (requireAll) "gui-conditions-mode-all" else "gui-conditions-mode-any"))
            .lore(messages.lines(if (requireAll) "gui-conditions-mode-all-lore" else "gui-conditions-mode-any-lore"))
            .lore(messages.lines("gui-conditions-lore-click-to-toggle"))
            .onClick { event ->
                workingConditions = workingConditions.copy(requireAll = !workingConditions.requireAll)
                hasChanges = true
                setupItems()
                refreshInventory()
            }
            .build()
    }

    private fun setupPlaceholderList() {
        val placeholders = workingConditions.getAllPlaceholderConditions()
        val placeholderSlots = listOf(32, 33, 34)  // Small display area for individual placeholders

        placeholders.take(3).forEachIndexed { index, condition ->
            if (index < placeholderSlots.size) {
                val slot = placeholderSlots[index]
                setItem(slot, GUIItemBuilder()
                    .material(Material.COMPARATOR)
                    .name(condition.placeholder, NamedTextColor.YELLOW)
                    .lore(messages.lines("gui-conditions-lore-operator-value-click", "operator" to condition.operator.name, "value" to condition.value))
                    .onClick { event ->
                        removePlaceholderCondition(condition)
                        hasChanges = true
                        setupItems()
                        refreshInventory()
                    }
                    .build()
                )
            }
        }

        // Fill remaining slots
        for (i in placeholders.size until placeholderSlots.size) {
            val slot = placeholderSlots[i]
            setItem(slot, GUIItemBuilder()
                .material(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
                .name(messages.get("gui-conditions-empty-slot"))
                .build()
            )
        }
    }

    private fun removePlaceholderCondition(condition: PlaceholderCondition) {
        val current = workingConditions.getAllPlaceholderConditions().toMutableList()
        current.remove(condition)

        workingConditions = if (current.isEmpty()) {
            workingConditions.copy(placeholder = null, placeholders = null)
        } else if (current.size == 1) {
            workingConditions.copy(placeholder = current[0], placeholders = null)
        } else {
            workingConditions.copy(placeholder = null, placeholders = current)
        }
    }

    private fun startPermissionInput(player: Player) {
        player.closeInventory()
        messages.sendRaw(player, "gui-conditions-enter-permission")

        plugin.inputManager.awaitChatInput(player) { input ->
            val permission = input.trim()
            if (permission.isNotEmpty()) {
                workingConditions = workingConditions.copy(permission = permission)
                hasChanges = true
                messages.sendRaw(player, "gui-conditions-permission-set", "permission" to permission)
            }
            reopenGUI(player)
        }
    }

    private fun startScheduleInput(player: Player) {
        player.closeInventory()
        messages.sendRaw(player, "gui-conditions-enter-start")

        plugin.inputManager.awaitChatInput(player) { startInput ->
            messages.sendRaw(player, "gui-conditions-enter-end")

            plugin.inputManager.awaitChatInput(player) { endInput ->
                val range = TimeRange.fromStrings(
                    startInput.trim().replace(" ", "T") + if (!startInput.contains(":")) "T00:00:00" else ":00",
                    endInput.trim().replace(" ", "T") + if (!endInput.contains(":")) "T23:59:59" else ":00"
                )

                if (range != null) {
                    val currentSchedules = workingConditions.schedule?.toMutableList() ?: mutableListOf()
                    currentSchedules.add(range)
                    workingConditions = workingConditions.copy(schedule = currentSchedules)
                    hasChanges = true
                    messages.sendRaw(player, "gui-conditions-schedule-added")
                } else {
                    messages.sendRaw(player, "gui-conditions-invalid-date")
                }

                reopenGUI(player)
            }
        }
    }

    private fun startCronInput(player: Player) {
        player.closeInventory()
        messages.sendRaw(player, "gui-conditions-enter-cron")
        messages.sendRaw(player, "gui-conditions-cron-example")

        plugin.inputManager.awaitChatInput(player) { input ->
            val cron = input.trim()
            if (cron.isNotEmpty()) {
                workingConditions = workingConditions.copy(cron = cron)
                hasChanges = true
                messages.sendRaw(player, "gui-conditions-cron-set", "cron" to cron)
            }
            reopenGUI(player)
        }
    }

    private fun startPlaceholderInput(player: Player) {
        player.closeInventory()
        messages.sendRaw(player, "gui-conditions-enter-placeholder")

        plugin.inputManager.awaitChatInput(player) { placeholderInput ->
            val placeholder = placeholderInput.trim()

            messages.sendRaw(player, "gui-conditions-enter-operator")

            plugin.inputManager.awaitChatInput(player) { operatorInput ->
                val operator = ComparisonOperator.fromString(operatorInput.trim())

                if (operator == null) {
                    messages.sendRaw(player, "gui-conditions-invalid-operator")
                    reopenGUI(player)
                    return@awaitChatInput
                }

                messages.sendRaw(player, "gui-conditions-enter-value")

                plugin.inputManager.awaitChatInput(player) { valueInput ->
                    val value = valueInput.trim()

                    val condition = PlaceholderCondition(placeholder, operator, value)
                    val currentConditions = workingConditions.getAllPlaceholderConditions().toMutableList()
                    currentConditions.add(condition)

                    workingConditions = if (currentConditions.size == 1) {
                        workingConditions.copy(placeholder = currentConditions[0], placeholders = null)
                    } else {
                        workingConditions.copy(placeholder = null, placeholders = currentConditions)
                    }

                    hasChanges = true
                    messages.sendRaw(player, "gui-conditions-placeholder-added", "condition" to condition.toDisplayString())

                    reopenGUI(player)
                }
            }
        }
    }

    private fun testConditionsAgainstPlayer(viewer: Player, target: Player) {
        if (!workingConditions.hasConditions()) {
            messages.sendRaw(viewer, "gui-conditions-test-none")
            return
        }

        // Create a temporary group with working conditions for testing
        val testGroup = Group(
            name = groupName,
            conditions = workingConditions
        )

        val result = plugin.serviceManager.conditionEvaluator.evaluateConditions(target, testGroup, useCache = false)

        messages.sendRaw(viewer, if (result.matches) "gui-conditions-test-match" else "gui-conditions-test-no-match",
            "player" to target.name, "group" to groupName)

        if (result.matchedConditions.isNotEmpty()) {
            messages.sendRaw(viewer, "gui-conditions-test-matched", "conditions" to result.matchedConditions.joinToString(", "))
        }
        if (result.failedConditions.isNotEmpty()) {
            messages.sendRaw(viewer, "gui-conditions-test-failed", "conditions" to result.failedConditions.joinToString(", "))
        }

        messages.sendRaw(viewer, if (workingConditions.requireAll) "gui-conditions-test-mode-all" else "gui-conditions-test-mode-any")
    }

    private fun reopenGUI(player: Player) {
        val newGUI = ConditionalGroupsGUI(plugin, groupName).apply {
            this.workingConditions = this@ConditionalGroupsGUI.workingConditions
            this.hasChanges = this@ConditionalGroupsGUI.hasChanges
        }
        newGUI.open(player)
    }

    private fun saveChanges() {
        if (group == null) return

        // Update the group's conditions
        group.conditions = if (workingConditions.hasConditions()) workingConditions else null

        // Save to config
        plugin.serviceManager.groupService.saveToConfig()

        // Clear the condition evaluator cache
        plugin.serviceManager.conditionEvaluator.clearCache()

        hasChanges = false
        Logging.info("Saved conditions for group '$groupName'")
    }

    private fun refreshInventory() {
        val inv = inventory ?: return
        for (i in 0 until size) {
            val guiItem = items[i]
            inv.setItem(i, guiItem?.itemStack)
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

    override fun onClose(event: InventoryCloseEvent) {
        if (hasChanges) {
            val player = event.player as? Player ?: return
            messages.sendRaw(player, "gui-conditions-unsaved-close")
        }
    }
}
