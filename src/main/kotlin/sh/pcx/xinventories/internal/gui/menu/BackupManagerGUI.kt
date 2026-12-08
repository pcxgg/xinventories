package sh.pcx.xinventories.internal.gui.menu

import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.api.model.BackupMetadata
import sh.pcx.xinventories.internal.gui.AbstractGUI
import sh.pcx.xinventories.internal.gui.GUIComponents
import sh.pcx.xinventories.internal.gui.GUIItem
import sh.pcx.xinventories.internal.gui.GUIItemBuilder
import sh.pcx.xinventories.internal.util.toReadableSize
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import sh.pcx.xinventories.internal.platform.lore
import sh.pcx.xinventories.internal.platform.sendMessage

/**
 * Backup manager GUI for viewing and managing backups.
 *
 * Features:
 * - List all backups (newest first)
 * - Show: date, size, player count
 * - Create new backup button
 * - Restore backup (with confirmation)
 * - Delete old backups
 * - Pagination
 */
class BackupManagerGUI(
    plugin: PluginContext,
    private var currentPage: Int = 0,
    private val confirmingRestore: String? = null,
    private val confirmingDelete: String? = null
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-backups-title"),
    54
) {
    companion object {
        private const val BACKUPS_PER_PAGE = 21
        private val DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault())
    }

    private var backups: List<BackupMetadata> = emptyList()
    private var totalPages: Int = 1

    // Read in the background and filled on the viewer's thread, then opened (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) { loadBackups() }

    private suspend fun loadBackups() {
        val backupService = plugin.serviceManager.backupService
        backups = backupService.listBackups()

        totalPages = maxOf(1, (backups.size + BACKUPS_PER_PAGE - 1) / BACKUPS_PER_PAGE)
        if (currentPage >= totalPages) currentPage = totalPages - 1

        setupItems()
    }

    private fun setupItems() {
        items.clear()
        fillBorder(GUIComponents.filler())

        // Top row - actions
        setupActionButtons()

        // Main content - backup list
        if (confirmingRestore != null) {
            setupRestoreConfirmation()
        } else if (confirmingDelete != null) {
            setupDeleteConfirmation()
        } else {
            setupBackupList()
        }

        // Bottom row - navigation
        setupNavigation()
    }

    private fun setupActionButtons() {
        // Create backup button
        setItem(0, 2, GUIItemBuilder()
            .material(Material.EMERALD)
            .name(messages.get("gui-backups-create-new-backup"))
            .lore(messages.lines("gui-backups-create-new-backup-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                createBackup(player)
            }
            .build()
        )

        // Storage info
        val totalSize = backups.sumOf { it.sizeBytes }
        setItem(0, 4, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-backups-backup-statistics"))
            .lore(messages.lines(
                if (plugin.configManager.mainConfig.backup.autoBackup) "gui-backups-statistics-auto" else "gui-backups-statistics-manual",
                "count" to backups.size.toString(), "size" to totalSize.toReadableSize()))
            .build()
        )

        // Cleanup button
        setItem(0, 6, GUIItemBuilder()
            .material(Material.LAVA_BUCKET)
            .name(messages.get("gui-backups-cleanup-old-backups"))
            .lore(messages.lines("gui-backups-cleanup-old-backups-lore", "max" to plugin.configManager.mainConfig.backup.maxBackups.toString()))
            .onClick { event ->
                val player = event.whoClicked as Player
                messages.sendRaw(player, "gui-backups-cleanup-automatic")
            }
            .build()
        )
    }

    private fun setupBackupList() {
        val startIndex = currentPage * BACKUPS_PER_PAGE
        val pageBackups = backups.drop(startIndex).take(BACKUPS_PER_PAGE)

        var slot = 10
        for (backup in pageBackups) {
            if (slot >= 44) break
            // Skip border slots
            if (slot % 9 == 0 || slot % 9 == 8) {
                slot++
                continue
            }

            setItem(slot, createBackupItem(backup))
            slot++
        }

        if (backups.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.GRAY_STAINED_GLASS_PANE)
                .name(messages.get("gui-backups-no-backups-found"))
                .lore(messages.lines("gui-backups-no-backups-found-lore"))
                .build()
            )
        }
    }

    private fun createBackupItem(backup: BackupMetadata): GUIItem {
        val material = if (backup.compressed) Material.CHEST_MINECART else Material.CHEST
        val dateStr = DATE_FORMATTER.format(backup.timestamp)

        return GUIItemBuilder()
            .material(material)
            .name(Component.text(backup.name, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false))
            .lore(messages.lines("gui-backups-entry-lore",
                "date" to dateStr, "size" to backup.sizeBytes.toReadableSize(),
                "players" to if (backup.playerCount >= 0) backup.playerCount.toString() else messages.getRaw("gui-backups-unknown"),
                "compressed" to messages.getRaw(if (backup.compressed) "gui-yes" else "gui-no")))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (event.isRightClick) {
                    BackupManagerGUI(plugin, currentPage, null, backup.id).open(player)
                } else {
                    BackupManagerGUI(plugin, currentPage, backup.id, null).open(player)
                }
            }
            .build()
    }

    private fun setupRestoreConfirmation() {
        val backup = backups.find { it.id == confirmingRestore }
        if (backup == null) {
            setupBackupList()
            return
        }

        // Warning message
        setItem(2, 4, GUIItemBuilder()
            .material(Material.NETHER_STAR)
            .name(messages.get("gui-backups-restore-backup"))
            .lore(messages.lines("gui-backups-restore-lore",
                "backup" to backup.name, "date" to DATE_FORMATTER.format(backup.timestamp)))
            .build()
        )

        // Confirm button
        setItem(3, 2, GUIComponents.confirmButton(messages) {
            // Handled in custom onClick
        }.let { item ->
            GUIItem(item.itemStack) { event ->
                val player = event.whoClicked as Player
                confirmingRestore?.let { backupId -> restoreBackup(player, backupId) }
            }
        })

        // Cancel button
        setItem(3, 6, GUIComponents.cancelButton(messages) {
            // Handled in custom onClick
        }.let { item ->
            GUIItem(item.itemStack) { event ->
                val player = event.whoClicked as Player
                BackupManagerGUI(plugin, currentPage).open(player)
            }
        })
    }

    private fun setupDeleteConfirmation() {
        val backup = backups.find { it.id == confirmingDelete }
        if (backup == null) {
            setupBackupList()
            return
        }

        // Warning message
        setItem(2, 4, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-backups-delete-backup"))
            .lore(messages.lines("gui-backups-delete-confirm-lore",
                "backup" to backup.name, "date" to DATE_FORMATTER.format(backup.timestamp)))
            .build()
        )

        // Confirm button
        setItem(3, 2, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-backups-delete"))
            .lore(messages.lines("gui-backups-delete-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                confirmingDelete?.let { backupId -> deleteBackup(player, backupId) }
            }
            .build()
        )

        // Cancel button
        setItem(3, 6, GUIComponents.cancelButton(messages) {
            // Handled below
        }.let { item ->
            GUIItem(item.itemStack) { event ->
                val player = event.whoClicked as Player
                BackupManagerGUI(plugin, currentPage).open(player)
            }
        })
    }

    private fun setupNavigation() {
        // Page info
        setItem(5, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-backups-page-of", "page" to (currentPage + 1).toString(), "pages" to totalPages.toString()))
            .lore(messages.lines("gui-backups-page-of-lore", "count" to backups.size.toString()))
            .build()
        )

        // Previous page
        if (currentPage > 0 && confirmingRestore == null && confirmingDelete == null) {
            setItem(5, 3, GUIComponents.previousPageButton(messages, currentPage + 1) {
                // Handled below
            }.let { item ->
                GUIItem(item.itemStack) { event ->
                    val player = event.whoClicked as Player
                    BackupManagerGUI(plugin, currentPage - 1).open(player)
                }
            })
        }

        // Next page
        if (currentPage < totalPages - 1 && confirmingRestore == null && confirmingDelete == null) {
            setItem(5, 5, GUIComponents.nextPageButton(messages, currentPage + 1) {
                // Handled below
            }.let { item ->
                GUIItem(item.itemStack) { event ->
                    val player = event.whoClicked as Player
                    BackupManagerGUI(plugin, currentPage + 1).open(player)
                }
            })
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton(messages))
    }

    private fun createBackup(player: Player) {
        messages.sendRaw(player, "gui-backups-creating")

        plugin.scope.launch(plugin.dispatcherFor(player)) {
            val backupService = plugin.serviceManager.backupService
            val result = backupService.createBackup()

            result.onSuccess { metadata ->
                messages.sendRaw(player, "gui-backups-created", "backup" to metadata.name)
                BackupManagerGUI(plugin, 0).open(player)
            }

            result.onFailure { error ->
                messages.sendRaw(player, "gui-backups-create-failed", "error" to messages.describe(player, error))
            }
        }
    }

    private fun restoreBackup(player: Player, backupId: String) {
        messages.sendRaw(player, "gui-backups-restoring")

        plugin.scope.launch(plugin.dispatcherFor(player)) {
            val backupService = plugin.serviceManager.backupService
            val result = backupService.restoreBackup(backupId)

            result.onSuccess {
                messages.sendRaw(player, "gui-backups-restored")
                BackupManagerGUI(plugin, currentPage).open(player)
            }

            result.onFailure { error ->
                messages.sendRaw(player, "gui-backups-restore-failed", "error" to messages.describe(player, error))
            }
        }
    }

    private fun deleteBackup(player: Player, backupId: String) {
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            val backupService = plugin.serviceManager.backupService
            val result = backupService.deleteBackup(backupId)

            result.onSuccess {
                messages.sendRaw(player, "gui-backups-deleted")
                BackupManagerGUI(plugin, currentPage).open(player)
            }

            result.onFailure { error ->
                messages.sendRaw(player, "gui-backups-delete-failed", "error" to messages.describe(player, error))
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
