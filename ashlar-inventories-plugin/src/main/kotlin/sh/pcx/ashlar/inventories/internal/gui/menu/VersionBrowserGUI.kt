package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.util.HistoryText
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.hideDefaultTooltip
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for browsing and restoring inventory versions.
 * Shows all saved versions with timestamps, allows previewing and restoring.
 */
class VersionBrowserGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val groupFilter: String? = null,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-versions-title", "player" to targetName),
    54
) {

    private val itemsPerPage = 28 // 4 rows x 7 columns
    private var versions: List<InventoryVersion> = emptyList()
    private var selectedVersion: InventoryVersion? = null

    override fun open(player: Player) = openAfterLoading(player) {
        loadVersions()
        setupItems()
    }

    private suspend fun loadVersions() {
        versions = plugin.serviceManager.versioningService.getVersions(
            playerUuid = targetUUID,
            group = groupFilter,
            limit = 100 // Load more for pagination
        )
    }

    private fun setupItems() {
        // Fill border
        fillBorder(GUIComponents.filler())

        // Header info
        setItem(4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-versions-version-history"))
            .lore(messages.lines("gui-versions-version-history-lore", "player" to targetName))
            .lore(if (groupFilter != null) messages.lines("gui-versions-filter-group", "group" to groupFilter) else messages.lines("gui-versions-filter-all"))
            .lore(messages.lines("gui-versions-version-history-lore-2", "versions" to versions.size.toString()))
            .build()
        )

        // Populate versions
        if (versions.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-versions-no-versions"))
                .lore(messages.lines("gui-versions-no-versions-lore"))
                .build()
            )
        } else {
            displayVersions()
        }

        // Navigation and controls
        setupNavigationRow()
    }

    private fun displayVersions() {
        val maxPage = if (versions.isEmpty()) 0 else (versions.size - 1) / itemsPerPage
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, versions.size)

        // Create slot grid (rows 1-4, columns 1-7)
        val versionSlots = mutableListOf<Int>()
        for (row in 1..4) {
            for (col in 1..7) {
                versionSlots.add(row * 9 + col)
            }
        }

        for (i in startIndex until endIndex) {
            val slotIndex = i - startIndex
            if (slotIndex >= versionSlots.size) break

            val version = versions[i]
            setItem(versionSlots[slotIndex], createVersionItem(version, i + 1))
        }

        // Page controls
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-versions-previous-page"))
                .lore(messages.lines("gui-versions-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page - 1).open(player)
                }
                .build()
            )
        }

        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-versions-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-versions-page-lore", "versions" to versions.size.toString()))
            .build()
        )

        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-versions-next-page"))
                .lore(messages.lines("gui-versions-next-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page + 1).open(player)
                }
                .build()
            )
        }
    }

    private fun createVersionItem(version: InventoryVersion, displayNumber: Int): GUIItem {
        val material = when (version.trigger) {
            VersionTrigger.WORLD_CHANGE -> Material.COMPASS
            VersionTrigger.DISCONNECT -> Material.ENDER_PEARL
            VersionTrigger.MANUAL -> Material.WRITABLE_BOOK
            VersionTrigger.DEATH -> Material.BONE
            VersionTrigger.SCHEDULED -> Material.CLOCK
        }

        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()

        meta.displayName(nameOf("gui-versions-entry", "number" to displayNumber.toString()))

        val lore = mutableListOf<Component>()
        lore += loreOf("gui-versions-entry-time",
            "time" to dateTime(version.timestamp), "relative" to HistoryText.age(messages, null, version.timestamp))
        lore += Component.text()
            .append(messages.get("gui-versions-entry-trigger"))
            .append(formatTrigger(version.trigger))
            .build()
            .decoration(TextDecoration.ITALIC, false)
        lore += loreOf("gui-versions-entry-group", "group" to version.group)
        version.gameMode?.let { gm ->
            lore += loreOf("gui-versions-entry-gamemode", "gamemode" to Labels.gameMode(messages, gm))
        }
        lore += loreOf("gui-versions-entry-contents", "contents" to HistoryText.contents(messages, null, version.data))

        // Metadata
        if (version.metadata.isNotEmpty()) {
            lore.add(Component.empty())
            version.metadata["world"]?.let { world ->
                lore += loreOf("gui-versions-entry-world", "world" to world)
            }
            version.metadata["reason"]?.let { reason ->
                lore += loreOf("gui-versions-entry-reason", "reason" to reason)
            }
        }

        lore += loreOf("gui-versions-entry-actions")

        meta.lore(lore)
        item.itemMeta = meta

        return GUIItem(item) { event ->
            val player = event.whoClicked as Player

            when (event.click) {
                ClickType.LEFT -> {
                    // Preview version
                    VersionPreviewGUI(plugin, targetUUID, targetName, version).open(player)
                }
                ClickType.RIGHT -> {
                    // Restore version - show confirmation
                    showRestoreConfirmation(player, version)
                }
                ClickType.SHIFT_RIGHT -> {
                    // Delete version - show confirmation
                    showDeleteConfirmation(player, version)
                }
                else -> {
                    // Ignore other click types
                }
            }
        }
    }

    private fun formatTrigger(trigger: VersionTrigger): Component {
        return when (trigger) {
            VersionTrigger.WORLD_CHANGE -> messages.get("gui-versions-trigger-world-change")
            VersionTrigger.DISCONNECT -> messages.get("gui-versions-trigger-disconnect")
            VersionTrigger.MANUAL -> messages.get("gui-versions-trigger-manual")
            VersionTrigger.DEATH -> messages.get("gui-versions-trigger-death")
            VersionTrigger.SCHEDULED -> messages.get("gui-versions-trigger-scheduled")
        }
    }

    private fun showRestoreConfirmation(player: Player, version: InventoryVersion) {
        // Check if player is online
        val targetPlayer = Bukkit.getPlayer(targetUUID)
        if (targetPlayer == null) {
            messages.sendRaw(player, "gui-versions-restore-offline", "player" to targetName)
            return
        }

        ConfirmationGUI(
            plugin,
            messages.get("gui-versions-restore-title"),
            messages.get("gui-versions-restore-line1", "time" to HistoryText.age(messages, null, version.timestamp)),
            messages.get("gui-versions-restore-line2"),
            onConfirm = {
                restoreVersion(player, version, targetPlayer)
            },
            onCancel = {
                VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(player)
            }
        ).open(player)
    }

    private fun restoreVersion(admin: Player, version: InventoryVersion, targetPlayer: Player) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val result = plugin.serviceManager.versioningService.restoreVersion(
                    player = targetPlayer,
                    versionId = version.id,
                    createBackup = true
                )

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (result.isSuccess) {
                        messages.sendRaw(admin, "gui-versions-restored", "time" to HistoryText.age(messages, admin, version.timestamp))
                        messages.sendRaw(targetPlayer, "gui-versions-restored-target", "admin" to admin.name)

                        // Log to audit
                        plugin.serviceManager.auditService?.logVersionRestore(
                            admin = admin,
                            targetUuid = targetUUID,
                            targetName = targetName,
                            group = version.group,
                            versionId = 0 // Version ID is a string, using 0 as placeholder
                        )
                    } else {
                        messages.sendRaw(admin, "gui-versions-restore-failed", "error" to messages.describe(admin, result.exceptionOrNull()))
                    }

                    // Reopen the browser
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to restore version for $targetName", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-versions-restore-error", "error" to messages.describe(admin, e))
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(admin)
                }
            }
        }
    }

    private fun showDeleteConfirmation(player: Player, version: InventoryVersion) {
        ConfirmationGUI(
            plugin,
            messages.get("gui-versions-delete-title"),
            messages.get("gui-versions-delete-line1", "time" to HistoryText.age(messages, null, version.timestamp)),
            messages.get("gui-versions-delete-line2"),
            onConfirm = {
                deleteVersion(player, version)
            },
            onCancel = {
                VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(player)
            }
        ).open(player)
    }

    private fun deleteVersion(admin: Player, version: InventoryVersion) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val deleted = plugin.serviceManager.versioningService.deleteVersion(version.id)

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (deleted) {
                        messages.sendRaw(admin, "gui-versions-deleted")
                    } else {
                        messages.sendRaw(admin, "gui-versions-delete-failed")
                    }

                    // Reload and reopen
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to delete version", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-versions-delete-error", "error" to messages.describe(admin, e))
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(admin)
                }
            }
        }
    }

    private fun setupNavigationRow() {
        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-versions-back"))
            .lore(messages.lines("gui-versions-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Filter by group
        setItem(46, GUIItemBuilder()
            .material(Material.HOPPER)
            .name(messages.get("gui-versions-filter-by-group"))
            .lore(if (groupFilter != null) messages.lines("gui-versions-filter-current", "group" to groupFilter) else messages.lines("gui-versions-filter-showing-all"))
            .lore(messages.lines("gui-versions-filter-by-group-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                // Toggle between showing all and filtering by current world's group
                val newFilter = if (groupFilter == null) {
                    plugin.serviceManager.groupService.getGroupForWorld(player.world).name
                } else {
                    null
                }
                VersionBrowserGUI(plugin, targetUUID, targetName, newFilter, 0).open(player)
            }
            .build()
        )

        // Create manual snapshot (if target is online)
        val targetOnline = Bukkit.getPlayer(targetUUID) != null
        if (targetOnline) {
            setItem(52, GUIItemBuilder()
                .material(Material.SPYGLASS)
                .name(messages.get("gui-versions-create-snapshot"))
                .lore(messages.lines("gui-versions-create-snapshot-lore"))
                .onClick { event ->
                    val admin = event.whoClicked as Player
                    val target = Bukkit.getPlayer(targetUUID)
                    if (target != null) {
                        createManualSnapshot(admin, target)
                    } else {
                        messages.sendRaw(admin, "gui-versions-player-offline")
                    }
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-versions-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createManualSnapshot(admin: Player, target: Player) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val version = plugin.serviceManager.versioningService.createVersion(
                    player = target,
                    trigger = VersionTrigger.MANUAL,
                    metadata = mapOf("created_by" to admin.name),
                    force = true
                )

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (version != null) {
                        messages.sendRaw(admin, "gui-versions-snapshot-created", "player" to target.name)
                    } else {
                        messages.sendRaw(admin, "gui-versions-snapshot-failed")
                    }

                    // Reload and reopen
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, 0).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to create manual snapshot", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-versions-snapshot-error", "error" to messages.describe(admin, e))
                }
            }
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
 * GUI for previewing a specific version's contents.
 */
class VersionPreviewGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val version: InventoryVersion
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-versions-preview-title", "time" to HistoryText.stamp(plugin.serviceManager.messageService, version.timestamp)),
    54
) {


    // Store current player data for diff comparison
    private var currentData: sh.pcx.ashlar.inventories.internal.model.PlayerData? = null

    override fun open(player: Player) = openAfterLoading(player) {
        loadCurrentData()
        setupItems()
    }

    private suspend fun loadCurrentData() {
        currentData = plugin.serviceManager.storageService.load(
            targetUUID,
            version.group,
            version.gameMode ?: org.bukkit.GameMode.SURVIVAL
        )
    }

    private fun setupItems() {
        val data = version.data

        // Display inventory contents
        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val versionItem = data.mainInventory[i]
            val currentItem = currentData?.mainInventory?.get(i)
            val isDifferent = !itemsMatch(versionItem, currentItem)

            if (versionItem != null && versionItem.type != Material.AIR) {
                setItem(i, createPreviewItem(versionItem, isDifferent, currentItem))
            } else if (isDifferent && currentItem != null) {
                // Item was added since this version (show as removed in preview)
                setItem(i, createRemovedIndicator(currentItem))
            }
        }

        // Armor slots
        val armorSlots = listOf(39, 38, 37, 36)
        for ((index, armorSlot) in armorSlots.withIndex()) {
            val versionItem = data.armorInventory[3 - index]
            val currentItem = currentData?.armorInventory?.get(3 - index)
            val isDifferent = !itemsMatch(versionItem, currentItem)

            if (versionItem != null && versionItem.type != Material.AIR) {
                setItem(armorSlot, createPreviewItem(versionItem, isDifferent, currentItem))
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
        val versionOffhand = data.offhand
        val currentOffhand = currentData?.offhand
        val offhandDifferent = !itemsMatch(versionOffhand, currentOffhand)

        if (versionOffhand != null && versionOffhand.type != Material.AIR) {
            setItem(40, createPreviewItem(versionOffhand, offhandDifferent, currentOffhand))
        } else {
            setItem(40, createArmorPlaceholder(nameOf("gui-empty-offhand"), Material.SHIELD))
        }

        // Info panel
        setupInfoPanel()
    }

    private fun itemsMatch(item1: ItemStack?, item2: ItemStack?): Boolean {
        if (item1 == null && item2 == null) return true
        if (item1 == null || item2 == null) return false
        return item1.type == item2.type && item1.amount == item2.amount
    }

    private fun createPreviewItem(item: ItemStack, isDifferent: Boolean, currentItem: ItemStack?): GUIItem {
        val displayItem = item.clone()
        val meta = displayItem.itemMeta!!

        val existingLore = meta.lore()?.toMutableList() ?: mutableListOf()
        if (existingLore.isNotEmpty()) existingLore.add(Component.empty())

        if (isDifferent) {
            existingLore += loreOf("gui-versions-changed")
            if (currentItem == null || currentItem.type == Material.AIR) {
                existingLore += loreOf("gui-versions-currently-empty")
            } else {
                existingLore += loreOf("gui-versions-currently", "amount" to currentItem.amount.toString())
                    .map { Labels.withItem(it, currentItem.type, "") }
            }
        } else {
            existingLore += loreOf("gui-versions-unchanged")
        }

        meta.lore(existingLore)
        displayItem.itemMeta = meta

        return GUIItem(displayItem)
    }

    private fun createRemovedIndicator(currentItem: ItemStack): GUIItem {
        val item = ItemStack(Material.RED_STAINED_GLASS_PANE)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(nameOf("gui-versions-added-since"))
        meta.lore(loreOf("gui-versions-added-since-lore", "amount" to currentItem.amount.toString())
            .map { Labels.withItem(it, currentItem.type, "") })
        item.itemMeta = meta
        return GUIItem(item)
    }

    private fun createArmorPlaceholder(name: Component, material: Material): GUIItem {
        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(name)
        item.itemMeta = meta
        return GUIItem(item)
    }

    private fun triggerName(trigger: VersionTrigger): String = PlainTextComponentSerializer.plainText().serialize(
        when (trigger) {
            VersionTrigger.WORLD_CHANGE -> messages.get("gui-versions-trigger-world-change")
            VersionTrigger.DISCONNECT -> messages.get("gui-versions-trigger-disconnect")
            VersionTrigger.MANUAL -> messages.get("gui-versions-trigger-manual")
            VersionTrigger.DEATH -> messages.get("gui-versions-trigger-death")
            VersionTrigger.SCHEDULED -> messages.get("gui-versions-trigger-scheduled")
        }
    )

    private fun setupInfoPanel() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Version info
        setItem(45, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-versions-version-info"))
            .lore(messages.lines("gui-versions-version-info-lore", "time" to dateTime(version.timestamp), "trigger" to triggerName(version.trigger), "group" to version.group))
            .build()
        )

        // Stats info
        val data = version.data
        setItem(46, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-versions-player-stats"))
            .lore(messages.lines("gui-versions-player-stats-lore", "level" to data.level.toString(), "health" to String.format("%.1f", data.health), "max_health" to String.format("%.1f", data.maxHealth), "food" to data.foodLevel.toString()))
            .build()
        )

        // Diff legend
        setItem(48, GUIItemBuilder()
            .material(Material.YELLOW_WOOL)
            .name(messages.get("gui-versions-changed-items"))
            .lore(messages.lines("gui-versions-changed-items-lore"))
            .build()
        )

        // Back button
        setItem(49, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-versions-back-to-versions"))
            .lore(messages.lines("gui-versions-back-to-versions-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                VersionBrowserGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Restore button
        val targetOnline = Bukkit.getPlayer(targetUUID) != null
        if (targetOnline) {
            setItem(52, GUIItemBuilder()
                .material(Material.LIME_WOOL)
                .name(messages.get("gui-versions-restore-this-version"))
                .lore(messages.lines("gui-versions-restore-this-version-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    // Navigate back to browser which handles restoration
                    messages.sendRaw(player, "gui-versions-preview-restore-hint")
                    VersionBrowserGUI(plugin, targetUUID, targetName).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-versions-close-2"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
