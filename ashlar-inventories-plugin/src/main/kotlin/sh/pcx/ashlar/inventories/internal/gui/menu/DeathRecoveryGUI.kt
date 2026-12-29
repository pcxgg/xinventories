package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.mortar.menus.SlotClick
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

/**
 * GUI for viewing and recovering player death records.
 * Shows death history with locations, causes, and inventory contents.
 */
class DeathRecoveryGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-deaths-title", "player" to targetName),
    54
) {

    private val itemsPerPage = 28 // 4 rows x 7 columns
    private var deathRecords: List<DeathRecord> = emptyList()

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        loadDeathRecords()
        setupItems()
    }

    private suspend fun loadDeathRecords() {
        deathRecords = offThread {
            plugin.serviceManager.deathRecoveryService.getDeathRecords(targetUUID, 100)
        }
    }

    private fun setupItems() {
        // Fill border
        fillBorder(GUIComponents.filler())

        // Header info
        setItem(4, GUIItemBuilder()
            .material(Material.SKELETON_SKULL)
            .name(messages.get("gui-deaths-death-recovery"))
            .lore(messages.lines("gui-deaths-death-recovery-lore", "player" to targetName, "count" to deathRecords.size))
            .build()
        )

        // Populate death records
        if (deathRecords.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.TOTEM_OF_UNDYING)
                .name(messages.get("gui-deaths-no-deaths-recorded"))
                .lore(messages.lines("gui-deaths-no-deaths-recorded-lore"))
                .build()
            )
        } else {
            displayDeathRecords()
        }

        // Navigation and controls
        setupNavigationRow()
    }

    private fun displayDeathRecords() {
        val maxPage = if (deathRecords.isEmpty()) 0 else (deathRecords.size - 1) / itemsPerPage
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, deathRecords.size)

        // Create slot grid (rows 1-4, columns 1-7)
        val recordSlots = mutableListOf<Int>()
        for (row in 1..4) {
            for (col in 1..7) {
                recordSlots.add(row * 9 + col)
            }
        }

        for (i in startIndex until endIndex) {
            val slotIndex = i - startIndex
            if (slotIndex >= recordSlots.size) break

            val deathRecord = deathRecords[i]
            setItem(recordSlots[slotIndex], createDeathRecordItem(deathRecord, i + 1))
        }

        // Page controls
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-deaths-previous-page"))
                .lore(messages.lines("gui-deaths-previous-page-lore", "page" to page))
                .onClick { event ->
                    val player = event.player
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page - 1).open(player)
                }
                .build()
            )
        }

        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-deaths-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-deaths-page-lore", "count" to deathRecords.size))
            .build()
        )

        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-deaths-next-page"))
                .lore(messages.lines("gui-deaths-next-page-lore", "page" to (page + 2)))
                .onClick { event ->
                    val player = event.player
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page + 1).open(player)
                }
                .build()
            )
        }
    }

    private fun createDeathRecordItem(deathRecord: DeathRecord, displayNumber: Int): GUIItem {
        // Choose material based on death cause
        val material = when {
            deathRecord.killerUuid != null -> Material.IRON_SWORD // PvP death
            deathRecord.killerName != null -> Material.ZOMBIE_HEAD // Mob kill
            deathRecord.deathCause?.contains("FALL") == true -> Material.FEATHER
            deathRecord.deathCause?.contains("LAVA") == true -> Material.LAVA_BUCKET
            deathRecord.deathCause?.contains("FIRE") == true -> Material.BLAZE_POWDER
            deathRecord.deathCause?.contains("DROWN") == true -> Material.WATER_BUCKET
            deathRecord.deathCause?.contains("VOID") == true -> Material.END_PORTAL_FRAME
            deathRecord.deathCause?.contains("EXPLOSION") == true -> Material.TNT
            deathRecord.deathCause?.contains("MAGIC") == true -> Material.SPLASH_POTION
            deathRecord.deathCause?.contains("WITHER") == true -> Material.WITHER_SKELETON_SKULL
            else -> Material.BONE
        }

        return GUIItemBuilder(material)
            .name(messages.get("gui-deaths-entry", "number" to displayNumber))
            .lore(messages.lines("gui-deaths-entry-lore",
            "time" to dateTime(deathRecord.timestamp),
            "relative" to messages.age(deathRecord.timestamp),
            "cause" to messages.deathCause(deathRecord),
            "location" to deathRecord.getLocationString(),
            "group" to deathRecord.group,
            "contents" to messages.contents(deathRecord.inventoryData)))
            .build().onClick { event ->
            val player = event.player

            when (event.click) {
                SlotClick.LEFT -> {
                    // Preview death inventory
                    DeathPreviewGUI(plugin, targetUUID, targetName, deathRecord).open(player)
                }
                SlotClick.RIGHT -> {
                    // Restore death inventory - show confirmation
                    showRestoreConfirmation(player, deathRecord)
                }
                SlotClick.SHIFT_RIGHT -> {
                    // Delete death record - show confirmation
                    showDeleteConfirmation(player, deathRecord)
                }
                else -> {
                    // Ignore other click types
                }
            }
        }
    }

    private fun showRestoreConfirmation(player: Player, deathRecord: DeathRecord) {
        // Check if player is online
        val targetPlayer = Bukkit.getPlayer(targetUUID)
        if (targetPlayer == null) {
            messages.sendRaw(player, "gui-deaths-restore-offline", "player" to targetName)
            return
        }

        confirm(
            player, "death-restore", messages.get("gui-deaths-restore-title"),
            messages.get("gui-deaths-restore-line1", "time" to messages.age(deathRecord.timestamp)).below(messages.get("gui-versions-restore-line2")),
            no = { DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(player) }
        ) {
            restoreDeathInventory(player, deathRecord, targetPlayer)
        }
    }

    private fun restoreDeathInventory(admin: Player, deathRecord: DeathRecord, targetPlayer: Player) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val result = plugin.serviceManager.deathRecoveryService.restoreDeathInventory(
                    player = targetPlayer,
                    deathId = deathRecord.id
                )

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (result.isSuccess) {
                        messages.sendRaw(admin, "gui-deaths-restored", "time" to messages.age(deathRecord.timestamp))
                        messages.sendRaw(targetPlayer, "gui-deaths-restored-target", "admin" to admin.name)

                        // Log to audit
                        plugin.serviceManager.auditService?.logDeathRestore(
                            admin = admin,
                            targetUuid = targetUUID,
                            targetName = targetName,
                            group = deathRecord.group,
                            deathId = 0 // Death ID is a string, using 0 as placeholder
                        )
                    } else {
                        messages.sendRaw(admin, "gui-deaths-restore-failed", "error" to messages.describe(admin, result.exceptionOrNull()))
                    }

                    // Reopen the death recovery GUI
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to restore death inventory for $targetName", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-deaths-restore-error", "error" to messages.describe(admin, e))
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(admin)
                }
            }
        }
    }

    private fun showDeleteConfirmation(player: Player, deathRecord: DeathRecord) {
        confirm(
            player, "death-delete", messages.get("gui-deaths-delete-title"),
            messages.get("gui-deaths-delete-line1", "time" to messages.age(deathRecord.timestamp)).below(messages.get("gui-versions-delete-line2")),
            no = { DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(player) }
        ) {
            deleteDeathRecord(player, deathRecord)
        }
    }

    private fun deleteDeathRecord(admin: Player, deathRecord: DeathRecord) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val deleted = plugin.serviceManager.deathRecoveryService.deleteDeathRecord(deathRecord.id)

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (deleted) {
                        messages.sendRaw(admin, "gui-deaths-deleted")
                    } else {
                        messages.sendRaw(admin, "gui-deaths-delete-failed")
                    }

                    // Reload and reopen
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to delete death record", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-deaths-delete-error", "error" to messages.describe(admin, e))
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(admin)
                }
            }
        }
    }

    private fun setupNavigationRow() {
        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-deaths-back"))
            .lore(messages.lines("gui-deaths-back-lore"))
            .onClick { event ->
                val player = event.player
                PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Statistics
        setItem(46, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-deaths-death-statistics"))
            .lore(messages.lines("gui-deaths-death-statistics-lore", "count" to deathRecords.size))
            .lore(if (deathRecords.isNotEmpty()) {
                messages.lines("gui-deaths-most-recent", "time" to messages.age(deathRecords.first().timestamp))
            } else {
                messages.lines("gui-deaths-none-recorded")
            })
            .build()
        )

        // Teleport to most recent death (if admin has permission)
        if (deathRecords.isNotEmpty()) {
            val mostRecent = deathRecords.first()
            setItem(52, GUIItemBuilder()
                .material(Material.ENDER_PEARL)
                .name(messages.get("gui-deaths-teleport-to-death-location"))
                .lore(messages.lines("gui-deaths-teleport-to-death-location-lore", "location" to mostRecent.getLocationString()))
                .onClick { event ->
                    val player = event.player
                    teleportToDeathLocation(player, mostRecent)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-deaths-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun teleportToDeathLocation(player: Player, deathRecord: DeathRecord) {
        val world = Bukkit.getWorld(deathRecord.world)
        if (world == null) {
            messages.sendRaw(player, "gui-deaths-world-not-found", "world" to deathRecord.world)
            return
        }

        val location = org.bukkit.Location(world, deathRecord.x, deathRecord.y, deathRecord.z)
        // Asynchronous where the server supports it: on Folia the target may be in another region,
        // which a synchronous teleport cannot reach.
        ServerPlatform.bridge.teleport(player, location).whenComplete { moved, error ->
            if (moved == true) {
                messages.sendRaw(player, "gui-deaths-teleported", "location" to deathRecord.getLocationString())
            } else if (error?.message != null) {
                messages.sendRaw(player, "gui-deaths-teleport-failed-reason", "error" to messages.describe(player, error))
            } else {
                messages.sendRaw(player, "gui-deaths-teleport-failed")
            }
        }
    }
}

/**
 * GUI for previewing a death record's inventory contents.
 */
class DeathPreviewGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val deathRecord: DeathRecord
) : AbstractGUI(
    plugin,
    Words.of("gui-deaths-preview-title", "time" to Words.stamp(deathRecord.timestamp)),
    54
) {


    init {
        setupItems()
    }

    private fun setupItems() {
        val data = deathRecord.inventoryData

        // Display inventory contents
        setStoredItems(data)

        // Info panel
        setupInfoPanel()
    }

    private fun setupInfoPanel() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Death info
        setItem(45, GUIItemBuilder()
            .material(Material.SKELETON_SKULL)
            .name(messages.get("gui-deaths-death-info"))
            .lore(messages.lines("gui-deaths-death-info-lore", "time" to dateTime(deathRecord.timestamp), "cause" to messages.deathCause(deathRecord), "location" to deathRecord.getLocationString()))
            .build()
        )

        // Stats info
        val data = deathRecord.inventoryData
        setItem(46, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-deaths-player-stats-at-death"))
            .lore(messages.lines("gui-deaths-player-stats-at-death-lore", "level" to data.level, "xp" to String.format("%.1f", data.experience * 100), "health" to String.format("%.1f", data.health), "food" to data.foodLevel))
            .build()
        )

        // Item count
        val totalItems = data.mainInventory.size + data.armorInventory.size + (if (data.offhand != null) 1 else 0)
        setItem(47, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-deaths-inventory-contents"))
            .lore(messages.lines("gui-deaths-inventory-contents-lore", "main" to data.mainInventory.size, "armor" to data.armorInventory.size, "offhand" to messages.getRaw(if (data.offhand != null) "gui-yes" else "gui-no"), "total" to totalItems))
            .build()
        )

        // Back button
        setItem(49, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-deaths-back-to-deaths"))
            .lore(messages.lines("gui-deaths-back-to-deaths-lore"))
            .onClick { event ->
                val player = event.player
                DeathRecoveryGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Restore button (if target is online)
        val targetPlayer = Bukkit.getPlayer(targetUUID)
        if (targetPlayer != null) {
            setItem(52, GUIItemBuilder()
                .material(Material.LIME_WOOL)
                .name(messages.get("gui-deaths-restore-this-death"))
                .lore(messages.lines("gui-deaths-restore-this-death-lore"))
                .onClick { event ->
                    val admin = event.player
                    showRestoreConfirmation(admin, targetPlayer)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-deaths-close-2"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun showRestoreConfirmation(admin: Player, targetPlayer: Player) {
        confirm(
            admin, "death-restore", messages.get("gui-deaths-restore-title"),
            messages.get("gui-deaths-restore-line1", "time" to messages.age(deathRecord.timestamp)).below(messages.get("gui-versions-restore-line2")),
            no = { DeathPreviewGUI(plugin, targetUUID, targetName, deathRecord).open(admin) }
        ) {
            restoreDeathInventory(admin, targetPlayer)
        }
    }

    private fun restoreDeathInventory(admin: Player, targetPlayer: Player) {
        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                val result = plugin.serviceManager.deathRecoveryService.restoreDeathInventory(
                    player = targetPlayer,
                    deathId = deathRecord.id
                )

                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    if (result.isSuccess) {
                        messages.sendRaw(admin, "gui-deaths-restored", "time" to messages.age(deathRecord.timestamp))
                        messages.sendRaw(targetPlayer, "gui-deaths-restored-target", "admin" to admin.name)

                        // Log to audit
                        plugin.serviceManager.auditService?.logDeathRestore(
                            admin = admin,
                            targetUuid = targetUUID,
                            targetName = targetName,
                            group = deathRecord.group,
                            deathId = 0
                        )
                    } else {
                        messages.sendRaw(admin, "gui-deaths-restore-failed", "error" to messages.describe(admin, result.exceptionOrNull()))
                    }

                    // Return to death list
                    DeathRecoveryGUI(plugin, targetUUID, targetName).open(admin)
                }
            } catch (e: Exception) {
                Logging.error("Failed to restore death inventory for $targetName", e)
                kotlinx.coroutines.withContext(plugin.dispatcherFor(admin)) {
                    messages.sendRaw(admin, "gui-deaths-restore-error", "error" to messages.describe(admin, e))
                    DeathRecoveryGUI(plugin, targetUUID, targetName).open(admin)
                }
            }
        }
    }

    override val emptySlots: Material? = Material.LIGHT_GRAY_STAINED_GLASS_PANE
}
