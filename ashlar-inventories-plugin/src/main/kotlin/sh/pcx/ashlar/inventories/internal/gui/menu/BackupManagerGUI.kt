package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import kotlinx.coroutines.launch
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.BackupMetadata
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.util.toReadableSize
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    private var currentPage: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-backups-title"),
    54
) {
    companion object {
        private const val BACKUPS_PER_PAGE = 21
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
        setupBackupList()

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
                val player = event.player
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
                "count" to backups.size, "size" to totalSize.toReadableSize()))
            .build()
        )

        // Cleanup button
        setItem(0, 6, GUIItemBuilder()
            .material(Material.LAVA_BUCKET)
            .name(messages.get("gui-backups-cleanup-old-backups"))
            .lore(messages.lines("gui-backups-cleanup-old-backups-lore", "max" to plugin.configManager.mainConfig.backup.maxBackups))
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
        val dateStr = dateTime(backup.timestamp)

        return GUIItemBuilder()
            .material(material)
            .name(Words.plain(backup.name).or(Shade.YELLOW))
            // A backup from before 1.3.1 does not say how many players it holds: no line for it.
            .lore(messages.lines(if (backup.playerCount >= 0) "gui-backups-entry-lore" else "gui-backups-entry-lore-no-count",
                "date" to dateStr, "size" to backup.sizeBytes.toReadableSize(),
                "players" to backup.playerCount,
                "compressed" to messages.getRaw(if (backup.compressed) "gui-yes" else "gui-no")))
            .onClick { event ->
                val player = event.player
                if (event.isRightClick) {
                    askDelete(player, backup)
                } else {
                    askRestore(player, backup)
                }
            }
            .build()
    }

    private fun askRestore(player: Player, backup: BackupMetadata) = confirm(
        player, "backup-restore", messages.get("gui-backups-restore-backup"),
        messages.lines("gui-backups-restore-lore", "backup" to backup.name, "date" to dateTime(backup.timestamp)),
        no = { BackupManagerGUI(plugin, currentPage).open(player) }
    ) { restoreBackup(player, backup.id) }

    private fun askDelete(player: Player, backup: BackupMetadata) = confirm(
        player, "backup-delete", messages.get("gui-backups-delete-backup"),
        messages.lines("gui-backups-delete-confirm-lore", "backup" to backup.name, "date" to dateTime(backup.timestamp)),
        messages.get("gui-backups-delete"), no = { BackupManagerGUI(plugin, currentPage).open(player) }
    ) { deleteBackup(player, backup.id) }

    private fun setupNavigation() {
        // Page info
        setItem(5, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-backups-page-of", "page" to (currentPage + 1), "pages" to totalPages))
            .lore(messages.lines("gui-backups-page-of-lore", "count" to backups.size))
            .build()
        )

        // Previous page
        if (currentPage > 0) {
            setItem(5, 3, GUIComponents.previousPageButton(currentPage + 1) { event ->
                    val player = event.player
                    BackupManagerGUI(plugin, currentPage - 1).open(player)
                })
        }

        // Next page
        if (currentPage < totalPages - 1) {
            setItem(5, 5, GUIComponents.nextPageButton(currentPage + 1) { event ->
                    val player = event.player
                    BackupManagerGUI(plugin, currentPage + 1).open(player)
                })
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton())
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
            val result = backupService.restore(backupId)

            result.onSuccess { report ->
                messages.sendRaw(player, "gui-backups-restored")
                if (report.skipped.isNotEmpty()) {
                    messages.sendRaw(player, "backup-restore-skipped", "count" to report.skipped.size.toString())
                }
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
}
