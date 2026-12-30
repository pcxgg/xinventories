package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.mortar.menus.SlotClick
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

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
    Words.of("gui-versions-title", "player" to targetName),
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
            .lore(messages.lines("gui-versions-version-history-lore-2", "versions" to versions.size))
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
                .lore(messages.lines("gui-versions-previous-page-lore", "page" to page))
                .onClick { event ->
                    val player = event.player
                    VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page - 1).open(player)
                }
                .build()
            )
        }

        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-versions-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-versions-page-lore", "versions" to versions.size))
            .build()
        )

        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-versions-next-page"))
                .lore(messages.lines("gui-versions-next-page-lore", "page" to (page + 2)))
                .onClick { event ->
                    val player = event.player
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

        val lore = mutableListOf<Words>()
        lore += messages.lines("gui-versions-entry-time",
            "time" to dateTime(version.timestamp), "relative" to messages.age(version.timestamp))
        lore += messages.get("gui-versions-entry-trigger") + triggerWords(version.trigger)
        lore += messages.lines("gui-versions-entry-group", "group" to version.group)
        version.gameMode?.let { gm ->
            lore += messages.lines("gui-versions-entry-gamemode", "gamemode" to Labels.gameMode(messages, gm))
        }
        lore += messages.lines("gui-versions-entry-contents", "contents" to messages.contents(version.data))

        // Metadata
        if (version.metadata.isNotEmpty()) {
            lore.add(Words.none)
            version.metadata["world"]?.let { world ->
                lore += messages.lines("gui-versions-entry-world", "world" to world)
            }
            version.metadata["reason"]?.let { reason ->
                lore += messages.lines("gui-versions-entry-reason", "reason" to reason)
            }
        }

        lore += messages.lines("gui-versions-entry-actions")

        return GUIItemBuilder(material)
            .name(messages.get("gui-versions-entry", "number" to displayNumber))
            .lore(*lore.toTypedArray())
            .build().onClick { event ->
            val player = event.player

            when (event.click) {
                SlotClick.LEFT -> {
                    // Preview version
                    VersionPreviewGUI(plugin, targetUUID, targetName, version).open(player)
                }
                SlotClick.RIGHT -> {
                    // Restore version - show confirmation
                    showRestoreConfirmation(player, version)
                }
                SlotClick.SHIFT_RIGHT -> {
                    // Delete version - show confirmation
                    showDeleteConfirmation(player, version)
                }
                else -> {
                    // Ignore other click types
                }
            }
        }
    }

    private fun showRestoreConfirmation(player: Player, version: InventoryVersion) {
        // Check if player is online
        val targetPlayer = Bukkit.getPlayer(targetUUID)
        if (targetPlayer == null) {
            messages.sendRaw(player, "gui-versions-restore-offline", "player" to targetName)
            return
        }

        confirm(
            player, "version-restore", messages.get("gui-versions-restore-title"),
            messages.get("gui-versions-restore-line1", "time" to messages.age(version.timestamp)).below(messages.get("gui-versions-restore-line2")),
            no = { VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(player) }
        ) {
            restoreVersion(player, version, targetPlayer)
        }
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
                        messages.sendRaw(admin, "gui-versions-restored", "time" to messages.age(version.timestamp))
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
        confirm(
            player, "version-delete", messages.get("gui-versions-delete-title"),
            messages.get("gui-versions-delete-line1", "time" to messages.age(version.timestamp)).below(messages.get("gui-versions-delete-line2")),
            no = { VersionBrowserGUI(plugin, targetUUID, targetName, groupFilter, page).open(player) }
        ) {
            deleteVersion(player, version)
        }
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
                val player = event.player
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
                val player = event.player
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
                    val admin = event.player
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
                event.close()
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
    Words.of("gui-versions-preview-title", "time" to Words.stamp(version.timestamp)),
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
        setStoredItems(
            data,
            // Item was added since this version
            gone = { stored -> stored.of(currentData)?.let(::createRemovedIndicator) },
            shown = { item, stored -> createPreviewItem(item, stored.of(currentData)) }
        )

        // Info panel
        setupInfoPanel()
    }

    private fun itemsMatch(item1: ItemStack?, item2: ItemStack?): Boolean {
        if (item1 == null && item2 == null) return true
        if (item1 == null || item2 == null) return false
        return item1.type == item2.type && item1.amount == item2.amount
    }

    private fun createPreviewItem(item: ItemStack, currentItem: ItemStack?): GUIItem = GUIItem(item, when {
        itemsMatch(item, currentItem) -> messages.lines("gui-versions-unchanged")
        currentItem == null -> messages.lines("gui-versions-changed").below(messages.lines("gui-versions-currently-empty"))
        else -> messages.lines("gui-versions-changed").below(
            messages.lines("gui-versions-currently", "amount" to currentItem.amount).withItem(currentItem.type)
        )
    })

    private fun createRemovedIndicator(currentItem: ItemStack): GUIItem = GUIItemBuilder(Material.RED_STAINED_GLASS_PANE)
        .name(messages.get("gui-versions-added-since"))
        .lore(messages.lines("gui-versions-added-since-lore", "amount" to currentItem.amount).withItem(currentItem.type))
        .build()

    private fun setupInfoPanel() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Version info
        setItem(45, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-versions-version-info"))
            .lore(messages.lines("gui-versions-version-info-lore", "time" to dateTime(version.timestamp), "trigger" to triggerWords(version.trigger), "group" to version.group))
            .build()
        )

        // Stats info
        val data = version.data
        setItem(46, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-versions-player-stats"))
            .lore(messages.lines("gui-versions-player-stats-lore", "level" to data.level, "health" to String.format("%.1f", data.health), "max_health" to String.format("%.1f", data.maxHealth), "food" to data.foodLevel))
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
                val player = event.player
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
                    val player = event.player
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
                event.close()
            }
            .build()
        )
    }

    override val emptySlots: Material? = Material.LIGHT_GRAY_STAINED_GLASS_PANE
}

private fun triggerWords(trigger: VersionTrigger): Words = Words.of(when (trigger) {
    VersionTrigger.WORLD_CHANGE -> "gui-versions-trigger-world-change"
    VersionTrigger.DISCONNECT -> "gui-versions-trigger-disconnect"
    VersionTrigger.MANUAL -> "gui-versions-trigger-manual"
    VersionTrigger.DEATH -> "gui-versions-trigger-death"
    VersionTrigger.SCHEDULED -> "gui-versions-trigger-scheduled"
})
