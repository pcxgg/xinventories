package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.mortar.menus.SlotClick
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.ComparisonOperator
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.GroupConditions
import sh.pcx.ashlar.inventories.internal.model.PlaceholderCondition
import sh.pcx.ashlar.inventories.internal.model.TimeRange
import sh.pcx.ashlar.inventories.internal.util.Logging
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.mortar.menus.FormValues
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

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
    Words.of("gui-conditions-title", "group" to groupName),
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
            setItem(49, GUIComponents.closeButton())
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
                    SlotClick.RIGHT, SlotClick.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(permission = null)
                        hasChanges = true
                        setupItems()
                        redraw()
                    }
                    else -> {
                        val player = event.player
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
                        val start = messages.dateTime(range.getStartZoned())
                        val end = messages.dateTime(range.getEndZoned())
                        lore(messages.lines("gui-conditions-schedule-entry", "start" to start, "end" to end))
                    }
                    if (schedules.size > 5) {
                        lore(messages.lines("gui-conditions-more", "count" to (schedules.size - 5)))
                    }
                }
            }
            .lore(messages.lines("gui-conditions-lore-left-click-add"))
            .onClick { event ->
                when (event.click) {
                    SlotClick.RIGHT, SlotClick.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(schedule = null)
                        hasChanges = true
                        setupItems()
                        redraw()
                    }
                    else -> {
                        val player = event.player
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
                    SlotClick.RIGHT, SlotClick.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(cron = null)
                        hasChanges = true
                        setupItems()
                        redraw()
                    }
                    else -> {
                        val player = event.player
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
                        lore(messages.lines("gui-conditions-more", "count" to (placeholders.size - 5)))
                    }
                }
            }
            .lore(messages.lines("gui-conditions-lore-left-click-add-2"))
            .onClick { event ->
                when (event.click) {
                    SlotClick.RIGHT, SlotClick.SHIFT_RIGHT -> {
                        workingConditions = workingConditions.copy(
                            placeholder = null,
                            placeholders = null
                        )
                        hasChanges = true
                        setupItems()
                        redraw()
                    }
                    else -> {
                        val player = event.player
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
                val player = event.player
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
                val player = event.player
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
                redraw()
                val player = event.player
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
                    val player = event.player
                    messages.sendRaw(player, "gui-conditions-saved")
                    setupItems()
                    redraw()
                }
            }
            .build()
        )

        // Close button
        setItem(53, GUIComponents.closeButton())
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
                redraw()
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
                    .name(condition.placeholder, Shade.YELLOW)
                    .lore(messages.lines("gui-conditions-lore-operator-value-click", "operator" to condition.operator.name, "value" to condition.value))
                    .onClick { event ->
                        removePlaceholderCondition(condition)
                        hasChanges = true
                        setupItems()
                        redraw()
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

    private fun startPermissionInput(player: Player) = change(
        player, "condition-permission", "gui-conditions-permission-condition",
        Field("permission", messages.get("gui-conditions-enter-permission"), 128, workingConditions.permission ?: "")
    ) { answer ->
        val permission = answer.text("permission").trim()
        if (permission.isNotEmpty()) {
            workingConditions = workingConditions.copy(permission = permission)
            hasChanges = true
            messages.sendRaw(player, "gui-conditions-permission-set", "permission" to permission)
        }
    }

    private fun startScheduleInput(player: Player) = change(
        player, "condition-schedule", "gui-conditions-schedule-conditions",
        Field("start", messages.get("gui-conditions-enter-start")), Field("end", messages.get("gui-conditions-enter-end"))
    ) { answer ->
        val start = answer.text("start").trim()
        val end = answer.text("end").trim()
        val range = TimeRange.fromStrings(
            start.replace(" ", "T") + if (!start.contains(":")) "T00:00:00" else ":00",
            end.replace(" ", "T") + if (!end.contains(":")) "T23:59:59" else ":00"
        ) ?: TimeRange.fromStrings(start, end)
        if (range != null) {
            workingConditions = workingConditions.copy(schedule = workingConditions.schedule.orEmpty() + range)
            hasChanges = true
            messages.sendRaw(player, "gui-conditions-schedule-added")
        } else {
            messages.sendRaw(player, "gui-conditions-invalid-date")
        }
    }

    private fun startCronInput(player: Player) = change(
        player, "condition-cron", "gui-conditions-cron-condition", body = messages.get("gui-conditions-cron-example"),
        fields = arrayOf(Field("cron", messages.get("gui-conditions-enter-cron"), 128, workingConditions.cron ?: ""))
    ) { answer ->
        val cron = answer.text("cron").trim()
        if (cron.isNotEmpty()) {
            workingConditions = workingConditions.copy(cron = cron)
            hasChanges = true
            messages.sendRaw(player, "gui-conditions-cron-set", "cron" to cron)
        }
    }

    private fun startPlaceholderInput(player: Player) = change(
        player, "condition-placeholder", "gui-conditions-placeholder-conditions",
        Field("placeholder", messages.get("gui-conditions-enter-placeholder"), 128),
        Field("operator", messages.get("gui-conditions-enter-operator"), options = OPERATORS.map { (id, _) -> id to Words.plain(id) }),
        Field("value", messages.get("gui-conditions-enter-value"), 128)
    ) { answer ->
        val condition = PlaceholderCondition(answer.text("placeholder").trim(), OPERATORS.getValue(answer.option("operator")), answer.text("value").trim())
        val conditions = workingConditions.getAllPlaceholderConditions() + condition
        workingConditions = if (conditions.size == 1) {
            workingConditions.copy(placeholder = condition, placeholders = null)
        } else {
            workingConditions.copy(placeholder = null, placeholders = conditions)
        }
        hasChanges = true
        messages.sendRaw(player, "gui-conditions-placeholder-added", "condition" to condition.toDisplayString())
    }

    /** Asks for [fields], hands the answer to [set] and comes back here, changes kept, either way. */
    private fun change(player: Player, id: String, title: String, vararg fields: Field, body: Words? = null, set: (FormValues) -> Unit) =
        ask(player, id, messages.get(title), *fields, body = body) { answer ->
            answer?.let(set)
            setupItems()
            plugin.guiManager.open(player, this)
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

    private companion object {
        /** The operators as people write them. */
        val OPERATORS = linkedMapOf(
            "=" to ComparisonOperator.EQUALS, "!=" to ComparisonOperator.NOT_EQUALS, ">" to ComparisonOperator.GREATER_THAN,
            "<" to ComparisonOperator.LESS_THAN, ">=" to ComparisonOperator.GREATER_OR_EQUAL, "<=" to ComparisonOperator.LESS_OR_EQUAL,
            "contains" to ComparisonOperator.CONTAINS
        )
    }

    override fun onClose(player: Player) {
        if (hasChanges) {
            messages.sendRaw(player, "gui-conditions-unsaved-close")
        }
    }
}
