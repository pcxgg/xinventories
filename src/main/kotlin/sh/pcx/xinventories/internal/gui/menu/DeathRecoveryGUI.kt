package sh.pcx.xinventories.internal.gui.menu

import sh.pcx.xinventories.internal.util.HistoryText
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import sh.pcx.xinventories.internal.platform.ServerPlatform
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.gui.AbstractGUI
import sh.pcx.xinventories.internal.gui.GUIComponents
import sh.pcx.xinventories.internal.gui.GUIItem
import sh.pcx.xinventories.internal.gui.GUIItemBuilder
import sh.pcx.xinventories.internal.model.DeathRecord
import sh.pcx.xinventories.internal.util.Logging
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import sh.pcx.xinventories.internal.platform.displayName
import sh.pcx.xinventories.internal.platform.lore
import sh.pcx.xinventories.internal.platform.sendMessage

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
    plugin.serviceManager.messageService.get("gui-deaths-title", "player" to targetName),
    54
) {

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())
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
            .lore(messages.lines("gui-deaths-death-recovery-lore", "player" to targetName, "count" to deathRecords.size.toString()))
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
                .lore(messages.lines("gui-deaths-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    DeathRecoveryGUI(plugin, targetUUID, targetName, page - 1).open(player)
                }
                .build()
            )
        }

        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-deaths-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-deaths-page-lore", "count" to deathRecords.size.toString()))
            .build()
        )

        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-deaths-next-page"))
                .lore(messages.lines("gui-deaths-next-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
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

        val item = ItemStack(material)
        val meta = item.itemMeta!!

        meta.displayName(nameOf("gui-deaths-entry", "number" to displayNumber.toString()))
        meta.lore(loreOf("gui-deaths-entry-lore",
            "time" to dateFormatter.format(deathRecord.timestamp),
            "relative" to HistoryText.age(messages, null, deathRecord.timestamp),
            "cause" to HistoryText.deathCause(messages, null, deathRecord),
            "location" to deathRecord.getLocationString(),
            "group" to deathRecord.group,
            "contents" to HistoryText.contents(messages, null, deathRecord.inventoryData)))
        item.itemMeta = meta

        return GUIItem(item) { event ->
            val player = event.whoClicked as Player

            when (event.click) {
                ClickType.LEFT -> {
                    // Preview death inventory
                    DeathPreviewGUI(plugin, targetUUID, targetName, deathRecord).open(player)
                }
                ClickType.RIGHT -> {
                    // Restore death inventory - show confirmation
                    showRestoreConfirmation(player, deathRecord)
                }
                ClickType.SHIFT_RIGHT -> {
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

        ConfirmationGUI(
            plugin,
            messages.get("gui-deaths-restore-title"),
            messages.get("gui-deaths-restore-line1", "time" to HistoryText.age(messages, null, deathRecord.timestamp)),
            messages.get("gui-versions-restore-line2"),
            onConfirm = {
                restoreDeathInventory(player, deathRecord, targetPlayer)
            },
            onCancel = {
                DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(player)
            }
        ).open(player)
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
                        messages.sendRaw(admin, "gui-deaths-restored", "time" to HistoryText.age(messages, admin, deathRecord.timestamp))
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
        ConfirmationGUI(
            plugin,
            messages.get("gui-deaths-delete-title"),
            messages.get("gui-deaths-delete-line1", "time" to HistoryText.age(messages, null, deathRecord.timestamp)),
            messages.get("gui-versions-delete-line2"),
            onConfirm = {
                deleteDeathRecord(player, deathRecord)
            },
            onCancel = {
                DeathRecoveryGUI(plugin, targetUUID, targetName, page).open(player)
            }
        ).open(player)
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
                val player = event.whoClicked as Player
                PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Statistics
        setItem(46, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-deaths-death-statistics"))
            .lore(messages.lines("gui-deaths-death-statistics-lore", "count" to deathRecords.size.toString()))
            .lore(if (deathRecords.isNotEmpty()) {
                messages.lines("gui-deaths-most-recent", "time" to HistoryText.age(messages, null, deathRecords.first().timestamp))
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
                    val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
 * GUI for previewing a death record's inventory contents.
 */
class DeathPreviewGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val deathRecord: DeathRecord
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-deaths-preview-title", "time" to HistoryText.age(plugin.serviceManager.messageService, null, deathRecord.timestamp)),
    54
) {

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    init {
        setupItems()
    }

    private fun setupItems() {
        val data = deathRecord.inventoryData

        // Display inventory contents
        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val item = data.mainInventory[i]
            if (item != null && item.type != Material.AIR) {
                setItem(i, GUIItem(item.clone()))
            }
        }

        // Armor slots
        val armorSlots = listOf(39, 38, 37, 36)
        for ((index, armorSlot) in armorSlots.withIndex()) {
            val item = data.armorInventory[3 - index]
            if (item != null && item.type != Material.AIR) {
                setItem(armorSlot, GUIItem(item.clone()))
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
        val offhandItem = data.offhand
        if (offhandItem != null && offhandItem.type != Material.AIR) {
            setItem(40, GUIItem(offhandItem.clone()))
        } else {
            setItem(40, createArmorPlaceholder(nameOf("gui-empty-offhand"), Material.SHIELD))
        }

        // Info panel
        setupInfoPanel()
    }

    private fun createArmorPlaceholder(name: Component, material: Material): GUIItem {
        val item = ItemStack(material)
        val meta = item.itemMeta!!
        meta.displayName(name)
        item.itemMeta = meta
        return GUIItem(item)
    }

    private fun setupInfoPanel() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler(Material.BLACK_STAINED_GLASS_PANE))
        }

        // Death info
        setItem(45, GUIItemBuilder()
            .material(Material.SKELETON_SKULL)
            .name(messages.get("gui-deaths-death-info"))
            .lore(messages.lines("gui-deaths-death-info-lore", "time" to dateFormatter.format(deathRecord.timestamp), "cause" to HistoryText.deathCause(messages, null, deathRecord), "location" to deathRecord.getLocationString()))
            .build()
        )

        // Stats info
        val data = deathRecord.inventoryData
        setItem(46, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-deaths-player-stats-at-death"))
            .lore(messages.lines("gui-deaths-player-stats-at-death-lore", "level" to data.level.toString(), "xp" to String.format("%.1f", data.experience * 100), "health" to String.format("%.1f", data.health), "food" to data.foodLevel.toString()))
            .build()
        )

        // Item count
        val totalItems = data.mainInventory.size + data.armorInventory.size + (if (data.offhand != null) 1 else 0)
        setItem(47, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-deaths-inventory-contents"))
            .lore(messages.lines("gui-deaths-inventory-contents-lore", "main" to data.mainInventory.size.toString(), "armor" to data.armorInventory.size.toString(), "offhand" to messages.getRaw(if (data.offhand != null) "gui-yes" else "gui-no"), "total" to totalItems.toString()))
            .build()
        )

        // Back button
        setItem(49, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-deaths-back-to-deaths"))
            .lore(messages.lines("gui-deaths-back-to-deaths-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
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
                    val admin = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun showRestoreConfirmation(admin: Player, targetPlayer: Player) {
        ConfirmationGUI(
            plugin,
            messages.get("gui-deaths-restore-title"),
            messages.get("gui-deaths-restore-line1", "time" to HistoryText.age(messages, null, deathRecord.timestamp)),
            messages.get("gui-versions-restore-line2"),
            onConfirm = {
                restoreDeathInventory(admin, targetPlayer)
            },
            onCancel = {
                DeathPreviewGUI(plugin, targetUUID, targetName, deathRecord).open(admin)
            }
        ).open(admin)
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
                        messages.sendRaw(admin, "gui-deaths-restored", "time" to HistoryText.age(messages, admin, deathRecord.timestamp))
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
