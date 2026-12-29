package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import kotlinx.coroutines.launch
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import java.util.UUID

/**
 * Export tool GUI for exporting player inventory data.
 *
 * Features:
 * - Select export scope (single player, group, all)
 * - Select players/groups via GUI
 * - Choose export format (JSON)
 * - Configure options (include versions, include deaths)
 * - Export button
 * - Show export file location when done
 */
class ExportToolGUI(
    plugin: PluginContext,
    private val scope: ExportScope = ExportScope.SELECT,
    private val selectedPlayer: UUID? = null,
    private val selectedPlayerName: String? = null,
    private val selectedGroup: String? = null,
    private val includeVersions: Boolean = false,
    private val includeDeaths: Boolean = false,
    private val currentPage: Int = 0
) : AbstractGUI(
    plugin,
    getTitle(scope, selectedPlayerName, selectedGroup),
    54
) {
    enum class ExportScope {
        SELECT,
        SINGLE_PLAYER,
        GROUP,
        ALL
    }

    companion object {
        private const val ITEMS_PER_PAGE = 21

        private fun getTitle(scope: ExportScope, playerName: String?, groupName: String?): Words {
            return when (scope) {
                ExportScope.SELECT -> Words.of("gui-export-title")
                ExportScope.SINGLE_PLAYER -> Words.of("gui-export-title-target",
                    "target" to (playerName?.let(Words::plain) ?: Words.of("gui-export-select-player")))
                ExportScope.GROUP -> Words.of("gui-export-title-target",
                    "target" to (groupName?.let(Words::plain) ?: Words.of("gui-export-select-group")))
                ExportScope.ALL -> Words.of("gui-export-title-all")
            }
        }
    }

    private var players: List<Pair<UUID, String>> = emptyList()
    private var groups: List<Group> = emptyList()
    private var totalPages: Int = 1

    // Read in the background and filled on the viewer's thread, then opened (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) { loadData() }

    private suspend fun loadData() {
        when (scope) {
            ExportScope.SINGLE_PLAYER -> {
                val storageService = plugin.serviceManager.storageService
                val allUUIDs = storageService.getAllPlayerUUIDs()
                // Offline player lookups for every stored player: off the server thread.
                players = offThread {
                    allUUIDs.map { uuid ->
                        val player = plugin.plugin.server.getOfflinePlayer(uuid)
                        uuid to (player.name ?: uuid.toString().take(8))
                    }.sortedBy { it.second }
                }
                totalPages = maxOf(1, (players.size + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE)
            }
            ExportScope.GROUP -> {
                groups = plugin.serviceManager.groupService.getAllGroups()
                totalPages = maxOf(1, (groups.size + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE)
            }
            else -> {}
        }

        setupItems()
    }

    private fun setupItems() {
        items.clear()
        fillBorder(GUIComponents.filler())

        when (scope) {
            ExportScope.SELECT -> setupScopeSelection()
            ExportScope.SINGLE_PLAYER -> setupPlayerSelection()
            ExportScope.GROUP -> setupGroupSelection()
            ExportScope.ALL -> setupAllExport()
        }
    }

    private fun setupScopeSelection() {
        // Header
        setItem(1, 4, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-export-select-export-scope"))
            .lore(messages.lines("gui-export-select-export-scope-lore"))
            .build()
        )

        // Single player option
        setItem(2, 2, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-export-single-player"))
            .lore(messages.lines("gui-export-single-player-lore"))
            .onClick { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.SINGLE_PLAYER).open(player)
            }
            .build()
        )

        // Group option
        setItem(2, 4, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-export-entire-group"))
            .lore(messages.lines("gui-export-entire-group-lore"))
            .onClick { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.GROUP).open(player)
            }
            .build()
        )

        // All data option
        setItem(2, 6, GUIItemBuilder()
            .material(Material.ENDER_CHEST)
            .name(messages.get("gui-export-all-data"))
            .lore(messages.lines("gui-export-all-data-lore"))
            .onClick { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.ALL).open(player)
            }
            .build()
        )

        // Close button
        setItem(5, 4, GUIComponents.closeButton())
    }

    private fun setupPlayerSelection() {
        // Back button
        setItem(0, 0, GUIComponents.backButton { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.SELECT).open(player)
            })

        if (selectedPlayer == null) {
            // Player list
            val startIndex = currentPage * ITEMS_PER_PAGE
            val pageItems = players.drop(startIndex).take(ITEMS_PER_PAGE)

            var slot = 10
            for ((uuid, name) in pageItems) {
                if (slot >= 44) break
                if (slot % 9 == 0 || slot % 9 == 8) {
                    slot++
                    continue
                }

                setItem(slot, GUIItemBuilder()
                    .material(Material.PLAYER_HEAD)
                    .name(Words.plain(name).or(Shade.YELLOW))
                    .lore(Words.plain(uuid.toString().take(16) + "...").or(Shade.DARK_GRAY))
                    .lore(messages.lines("gui-export-click-to-select"))
                    .onClick { event ->
                        val player = event.player
                        ExportToolGUI(plugin, ExportScope.SINGLE_PLAYER, uuid, name).open(player)
                    }
                    .build()
                )
                slot++
            }

            // Pagination
            setupPagination()
        } else {
            // Export configuration
            setupExportConfig()
        }
    }

    private fun setupGroupSelection() {
        // Back button
        setItem(0, 0, GUIComponents.backButton { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.SELECT).open(player)
            })

        if (selectedGroup == null) {
            // Group list
            var slot = 10
            for (group in groups) {
                if (slot >= 44) break
                if (slot % 9 == 0 || slot % 9 == 8) {
                    slot++
                    continue
                }

                setItem(slot, GUIItemBuilder()
                    .material(Material.CHEST)
                    .name(Words.plain(group.name).or(Shade.AQUA))
                    .lore(messages.lines("gui-export-group-worlds", "count" to group.worlds.size))
                    .lore(messages.lines("gui-export-click-to-select"))
                    .onClick { event ->
                        val player = event.player
                        ExportToolGUI(plugin, ExportScope.GROUP, selectedGroup = group.name).open(player)
                    }
                    .build()
                )
                slot++
            }
        } else {
            // Export configuration
            setupExportConfig()
        }
    }

    private fun setupAllExport() {
        // Back button
        setItem(0, 0, GUIComponents.backButton { event ->
                val player = event.player
                ExportToolGUI(plugin, ExportScope.SELECT).open(player)
            })

        // Export configuration
        setupExportConfig()
    }

    private fun setupExportConfig() {
        // Header with selection info
        val headerText = when (scope) {
            ExportScope.SINGLE_PLAYER -> messages.get("gui-export-header-player", "player" to selectedPlayerName)
            ExportScope.GROUP -> messages.get("gui-export-header-group", "group" to selectedGroup)
            ExportScope.ALL -> messages.get("gui-export-header-all")
            else -> messages.get("gui-export-header")
        }

        setItem(1, 4, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(headerText)
            .lore(messages.lines("gui-export-configure-hint"))
            .build()
        )

        // Format (always JSON for now)
        setItem(2, 2, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-export-format-json"))
            .lore(messages.lines("gui-export-format-json-lore"))
            .build()
        )

        // Include versions toggle
        setItem(2, 4, GUIItemBuilder()
            .material(if (includeVersions) Material.LIME_DYE else Material.GRAY_DYE)
            .name(messages.get(if (includeVersions) "gui-export-versions-on" else "gui-export-versions-off"))
            .lore(messages.lines(if (includeVersions) "gui-export-versions-on-lore" else "gui-export-versions-off-lore"))
            .lore(messages.lines("gui-export-click-to-toggle"))
            .onClick { event ->
                val player = event.player
                ExportToolGUI(plugin, scope, selectedPlayer, selectedPlayerName, selectedGroup, !includeVersions, includeDeaths, currentPage).open(player)
            }
            .build()
        )

        // Include deaths toggle
        setItem(2, 6, GUIItemBuilder()
            .material(if (includeDeaths) Material.LIME_DYE else Material.GRAY_DYE)
            .name(messages.get(if (includeDeaths) "gui-export-deaths-on" else "gui-export-deaths-off"))
            .lore(messages.lines(if (includeDeaths) "gui-export-deaths-on-lore" else "gui-export-deaths-off-lore"))
            .lore(messages.lines("gui-export-click-to-toggle"))
            .onClick { event ->
                val player = event.player
                ExportToolGUI(plugin, scope, selectedPlayer, selectedPlayerName, selectedGroup, includeVersions, !includeDeaths, currentPage).open(player)
            }
            .build()
        )

        // Export button
        setItem(4, 4, GUIItemBuilder()
            .material(Material.EMERALD_BLOCK)
            .name(messages.get("gui-export-export-now"))
            .lore(messages.lines("gui-export-export-now-lore"))
            .onClick { event ->
                val player = event.player
                executeExport(player)
            }
            .build()
        )

        // Close button
        setItem(5, 8, GUIComponents.closeButton())
    }

    private fun setupPagination() {
        // Page info
        setItem(5, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-export-page-of", "page" to (currentPage + 1), "pages" to totalPages))
            .build()
        )

        // Previous page
        if (currentPage > 0) {
            setItem(5, 3, GUIComponents.previousPageButton(currentPage + 1) { event ->
                    val player = event.player
                    ExportToolGUI(plugin, scope, selectedPlayer, selectedPlayerName, selectedGroup, includeVersions, includeDeaths, currentPage - 1).open(player)
                })
        }

        // Next page
        if (currentPage < totalPages - 1) {
            setItem(5, 5, GUIComponents.nextPageButton(currentPage + 1) { event ->
                    val player = event.player
                    ExportToolGUI(plugin, scope, selectedPlayer, selectedPlayerName, selectedGroup, includeVersions, includeDeaths, currentPage + 1).open(player)
                })
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton())
    }

    private fun executeExport(player: Player) {
        messages.sendRaw(player, "gui-export-starting")

        plugin.scope.launch(plugin.dispatcherFor(player)) {
            val exportService = plugin.serviceManager.exportService

            val result = when (scope) {
                ExportScope.SINGLE_PLAYER -> {
                    if (selectedPlayer == null || selectedGroup == null) {
                        // Need to get all groups for this player
                        val groupService = plugin.serviceManager.groupService
                        val groups = groupService.getAllGroups()
                        var lastResult = exportService.exportPlayer(selectedPlayer!!, groups.first().name, recipient = player)

                        for (group in groups.drop(1)) {
                            lastResult = exportService.exportPlayer(selectedPlayer, group.name, recipient = player)
                        }
                        lastResult
                    } else {
                        exportService.exportPlayer(selectedPlayer, selectedGroup, recipient = player)
                    }
                }
                ExportScope.GROUP -> {
                    if (selectedGroup != null) {
                        exportService.exportGroup(selectedGroup, recipient = player)
                    } else {
                        sh.pcx.ashlar.inventories.internal.service.ExportResult(
                            success = false,
                            filePath = null,
                            playerCount = 0,
                            message = messages.text(player, "gui-export-no-group")
                        )
                    }
                }
                ExportScope.ALL -> {
                    // Export all groups
                    val groupService = plugin.serviceManager.groupService
                    val groups = groupService.getAllGroups()
                    var totalPlayers = 0
                    var lastPath: String? = null

                    for (group in groups) {
                        val groupResult = exportService.exportGroup(group.name, recipient = player)
                        if (groupResult.success) {
                            totalPlayers += groupResult.playerCount
                            lastPath = groupResult.filePath
                        }
                    }

                    sh.pcx.ashlar.inventories.internal.service.ExportResult(
                        success = true,
                        filePath = exportService.getExportDirectory().absolutePath,
                        playerCount = totalPlayers,
                        message = ""
                    )
                }
                else -> sh.pcx.ashlar.inventories.internal.service.ExportResult(
                    success = false,
                    filePath = null,
                    playerCount = 0,
                    message = messages.text(player, "gui-export-invalid-scope")
                )
            }

            if (result.success) {
                messages.sendRaw(player, "gui-export-complete",
                    "file" to (result.filePath ?: messages.getRaw("gui-export-unknown")), "players" to result.playerCount)
            } else {
                messages.sendRaw(player, "gui-export-failed", "error" to result.message)
            }
        }
    }
}
