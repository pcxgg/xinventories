package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.internal.service.MessageService
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for viewing audit log entries with filtering and pagination.
 *
 * Features:
 * - Paginated log viewer (newest first)
 * - Show: timestamp, actor, target, action, details
 * - Filter by action type
 * - Filter by player (anvil input)
 * - Filter by date range
 * - Click entry for full details
 * - Export to file button
 */
class AuditLogGUI(
    plugin: PluginContext,
    private val filterAction: AuditAction? = null,
    private val filterPlayer: UUID? = null,
    private val filterPlayerName: String? = null,
    private val filterFrom: Instant? = null,
    private val filterTo: Instant? = null,
    private var currentPage: Int = 0
) : AbstractGUI(
    plugin,
    // Just "Audit Log": a filter's name and a player's name do not fit beside it in a title; the
    // filter buttons show what is filtered.
    plugin.serviceManager.messageService.get("gui-audit-title"),
    54
) {
    companion object {
        private const val ENTRIES_PER_PAGE = 28
    }

    private var entries: List<AuditEntry> = emptyList()
    private var totalPages: Int = 1

    // Read in the background and filled on the viewer's thread, then opened (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) { loadEntries() }

    private suspend fun loadEntries() {
        val auditService = plugin.serviceManager.auditService ?: return

        // The audit database is read with plain JDBC calls: keep them off the server thread.
        entries = offThread {
            when {
                filterAction != null -> auditService.searchByAction(filterAction, filterFrom, filterTo, 500)
                filterPlayer != null -> auditService.getEntriesForPlayer(filterPlayer, 500)
                filterFrom != null && filterTo != null -> auditService.getEntriesInRange(filterFrom, filterTo, 500)
                else -> auditService.getEntriesInRange(
                    Instant.now().minus(7, ChronoUnit.DAYS),
                    Instant.now(),
                    500
                )
            }
        }

        totalPages = maxOf(1, (entries.size + ENTRIES_PER_PAGE - 1) / ENTRIES_PER_PAGE)
        if (currentPage >= totalPages) currentPage = totalPages - 1

        setupItems()
    }

    private fun setupItems() {
        items.clear()

        // Fill border
        fillBorder(GUIComponents.filler())

        // Filter buttons (top row)
        setupFilterButtons()

        // Audit entries (rows 1-4, columns 1-7)
        setupEntryItems()

        // Navigation (bottom row)
        setupNavigation()
    }

    private fun setupFilterButtons() {
        // Action filter dropdown
        setItem(0, 2, GUIItemBuilder()
            .material(Material.HOPPER)
            .name(messages.get("gui-audit-filter-by-action"))
            .lore(messages.lines("gui-audit-filter-by-action-lore", "filter" to (filterAction?.let { Labels.auditAction(messages, it) } ?: messages.getRaw("gui-audit-all"))))
            .onClick { event ->
                val player = event.whoClicked as Player
                val actions = listOf(null) + AuditAction.entries.toList()
                val currentIndex = actions.indexOf(filterAction)
                val nextAction = actions[(currentIndex + 1) % actions.size]
                AuditLogGUI(plugin, nextAction, filterPlayer, filterPlayerName, filterFrom, filterTo, 0).open(player)
            }
            .build()
        )

        // Player filter (anvil input simulation via chat)
        setItem(0, 4, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-audit-filter-by-player"))
            .lore(messages.lines("gui-audit-filter-by-player-lore", "filter" to (filterPlayerName ?: messages.getRaw("gui-audit-all"))))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (event.isShiftClick) {
                    // Clear filter
                    AuditLogGUI(plugin, filterAction, null, null, filterFrom, filterTo, 0).open(player)
                } else {
                    player.closeInventory()
                    messages.sendRaw(player, "gui-audit-enter-player")
                    plugin.guiManager.registerChatInput(player) { input ->
                        if (input.lowercase() == "cancel") {
                            AuditLogGUI(plugin, filterAction, filterPlayer, filterPlayerName, filterFrom, filterTo, currentPage).open(player)
                        } else {
                            val targetPlayer = PlayerLookup.known(input)
                            if (targetPlayer == null) {
                                messages.sendRaw(player, "gui-audit-player-not-found", "player" to input)
                                AuditLogGUI(plugin, filterAction, filterPlayer, filterPlayerName, filterFrom, filterTo, currentPage).open(player)
                            } else {
                                val shownName = PlayerLookup.shownName(targetPlayer, input)
                                AuditLogGUI(plugin, filterAction, targetPlayer.uniqueId, shownName, filterFrom, filterTo, 0).open(player)
                            }
                        }
                    }
                }
            }
            .build()
        )

        // Date range filter
        setItem(0, 6, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-audit-filter-by-date"))
            .lore(getDateFilterDescription())
            .lore(messages.lines("gui-audit-filter-by-date-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                val (from, to) = when {
                    event.isShiftClick -> null to null
                    event.isRightClick -> Instant.now().minus(7, ChronoUnit.DAYS) to Instant.now()
                    else -> Instant.now().minus(24, ChronoUnit.HOURS) to Instant.now()
                }
                AuditLogGUI(plugin, filterAction, filterPlayer, filterPlayerName, from, to, 0).open(player)
            }
            .build()
        )
    }

    private fun getDateFilterDescription(): List<Component> {
        return when {
            filterFrom == null && filterTo == null -> messages.lines("gui-audit-date-all")
            filterFrom != null && filterTo != null -> messages.lines("gui-audit-date-range",
                "from" to dateTime(filterFrom), "to" to dateTime(filterTo))
            else -> messages.lines("gui-audit-date-custom")
        }
    }

    private fun setupEntryItems() {
        val startIndex = currentPage * ENTRIES_PER_PAGE
        val pageEntries = entries.drop(startIndex).take(ENTRIES_PER_PAGE)
        if (pageEntries.isEmpty()) {
            // Nothing to list: say why instead of an empty grid.
            val auditOn = plugin.serviceManager.auditService?.isEnabled == true
            setItem(22, GUIItemBuilder()
                .material(if (auditOn) Material.PAPER else Material.BARRIER)
                .name(messages.get(if (auditOn) "gui-audit-empty" else "gui-audit-off"))
                .lore(messages.lines(if (auditOn) "gui-audit-empty-lore" else "gui-audit-off-lore"))
                .build())
            return
        }

        var slot = 10 // Start at row 1, col 1
        for (entry in pageEntries) {
            // Skip border slots
            if (slot % 9 == 0 || slot % 9 == 8) {
                slot++
            }
            if (slot >= 44) break

            setItem(slot, createEntryItem(entry))
            slot++
        }
    }

    private fun createEntryItem(entry: AuditEntry): GUIItem {
        val material = getActionMaterial(entry.action)
        val color = getActionColor(entry.action)

        return GUIItemBuilder()
            .material(material)
            .name(Component.text(Labels.auditAction(messages, entry.action), color).decoration(TextDecoration.ITALIC, false))
            .lore(Component.text(dateTime(entry.timestamp), NamedTextColor.GRAY))
            .lore(messages.lines("gui-audit-entry-lore",
                "actor" to Labels.auditName(messages, entry.actorName), "target" to Labels.auditName(messages, entry.targetName)))
            .onClick { event ->
                val player = event.whoClicked as Player
                showEntryDetails(player, entry)
            }
            .build()
    }

    private fun getActionMaterial(action: AuditAction): Material {
        return when (action) {
            AuditAction.INVENTORY_SAVE -> Material.CHEST
            AuditAction.INVENTORY_LOAD -> Material.ENDER_CHEST
            AuditAction.INVENTORY_CLEAR -> Material.LAVA_BUCKET
            AuditAction.ITEM_ADD -> Material.EMERALD
            AuditAction.ITEM_REMOVE -> Material.REDSTONE
            AuditAction.ITEM_MODIFY -> Material.ANVIL
            AuditAction.VERSION_RESTORE -> Material.CLOCK
            AuditAction.DEATH_RESTORE -> Material.TOTEM_OF_UNDYING
            AuditAction.TEMPLATE_APPLY -> Material.WRITABLE_BOOK
            AuditAction.BULK_OPERATION, AuditAction.BULK_CLEAR, AuditAction.BULK_EXPORT, AuditAction.BULK_RESET_STATS -> Material.COMMAND_BLOCK
            AuditAction.LOCK_APPLY -> Material.IRON_DOOR
            AuditAction.LOCK_REMOVE -> Material.OAK_DOOR
            AuditAction.ADMIN_EDIT -> Material.GOLDEN_PICKAXE
            AuditAction.ADMIN_VIEW -> Material.ENDER_EYE
            AuditAction.GROUP_CHANGE -> Material.END_PORTAL_FRAME
        }
    }

    private fun getActionColor(action: AuditAction): NamedTextColor {
        return when {
            action.isDestructive -> NamedTextColor.RED
            action.name.startsWith("ADMIN") -> NamedTextColor.GOLD
            action.name.startsWith("LOCK") -> NamedTextColor.YELLOW
            action.name.startsWith("BULK") -> NamedTextColor.LIGHT_PURPLE
            else -> NamedTextColor.GREEN
        }
    }

    private fun showEntryDetails(player: Player, entry: AuditEntry) {
        player.sendMessage(Component.text("═══════════════════════════════════════", NamedTextColor.DARK_PURPLE))
        messages.sendRaw(player, "gui-audit-details-header", "id" to entry.id.toString())
        player.sendMessage(Component.text("═══════════════════════════════════════", NamedTextColor.DARK_PURPLE))
        player.sendMessage(messages.get("gui-audit-details-timestamp", "time" to dateTime(entry.timestamp)))
        player.sendMessage(messages.get("gui-audit-details-action").append(Component.text(Labels.auditAction(messages, entry.action), getActionColor(entry.action))))
        messages.sendRaw(player, "gui-audit-details-actor", "actor" to Labels.auditName(messages, entry.actorName))
        if (entry.actor != null) {
            messages.sendRaw(player, "gui-audit-details-actor-uuid", "uuid" to entry.actor.toString())
        }
        messages.sendRaw(player, "gui-audit-details-target", "target" to Labels.auditName(messages, entry.targetName), "uuid" to entry.target.toString())
        if (entry.group != null) {
            messages.sendRaw(player, "gui-audit-details-group", "group" to entry.group)
        }
        if (entry.details != null) {
            messages.sendRaw(player, "gui-audit-details-details", "details" to entry.details)
        }
        if (entry.serverId != null) {
            messages.sendRaw(player, "gui-audit-details-server", "server" to entry.serverId)
        }
        player.sendMessage(Component.text("═══════════════════════════════════════", NamedTextColor.DARK_PURPLE))
    }

    private fun setupNavigation() {
        // Back button
        // Opened from the statistics dashboard: back goes there.
        setItem(5, 0, GUIItem(GUIComponents.backButton(messages) {}.itemStack) { event ->
            StatisticsDashboardGUI(plugin).open(event.whoClicked as Player)
        })

        // Export button
        setItem(5, 2, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-audit-export-to-file"))
            .lore(messages.lines("gui-audit-export-to-file-lore", "count" to entries.size.toString()))
            .onClick { event ->
                val player = event.whoClicked as Player
                exportToFile(player)
            }
            .build()
        )

        // Page info
        setItem(5, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-audit-page-of", "page" to (currentPage + 1).toString(), "pages" to totalPages.toString()))
            .lore(messages.lines("gui-audit-page-of-lore", "count" to entries.size.toString()))
            .build()
        )

        // Previous page
        if (currentPage > 0) {
            setItem(5, 3, GUIComponents.previousPageButton(messages, currentPage + 1) {
                // Navigate handled in onClick
            }.let { item ->
                GUIItem(item.itemStack) { event ->
                    val player = event.whoClicked as Player
                    AuditLogGUI(plugin, filterAction, filterPlayer, filterPlayerName, filterFrom, filterTo, currentPage - 1).open(player)
                }
            })
        }

        // Next page
        if (currentPage < totalPages - 1) {
            setItem(5, 5, GUIComponents.nextPageButton(messages, currentPage + 1) {
                // Navigate handled in onClick
            }.let { item ->
                GUIItem(item.itemStack) { event ->
                    val player = event.whoClicked as Player
                    AuditLogGUI(plugin, filterAction, filterPlayer, filterPlayerName, filterFrom, filterTo, currentPage + 1).open(player)
                }
            })
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton(messages))
    }

    private fun exportToFile(player: Player) {
        val auditService = plugin.serviceManager.auditService
        if (auditService == null) {
            messages.sendRaw(player, "gui-audit-unavailable")
            return
        }

        plugin.scope.launch(plugin.dispatcherFor(player)) {
            val timestamp = System.currentTimeMillis()
            val exportDir = File(plugin.plugin.dataFolder, "exports")
            exportDir.mkdirs()
            val file = File(exportDir, "audit_export_$timestamp.csv")

            val success = auditService.exportToCsv(entries, file)
            if (success) {
                messages.sendRaw(player, "gui-audit-exported", "count" to entries.size.toString(), "file" to file.name)
            } else {
                messages.sendRaw(player, "gui-audit-export-failed")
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
