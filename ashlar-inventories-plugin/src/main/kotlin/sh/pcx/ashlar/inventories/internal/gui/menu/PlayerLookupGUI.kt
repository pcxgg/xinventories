package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * GUI for searching and looking up players.
 * Provides search functionality, recent players, and online players sections.
 */
class PlayerLookupGUI(
    plugin: PluginContext,
    private val searchQuery: String = "",
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-lookup-title"),
    54
) {

    companion object {
        // Track recent players viewed by each admin (last 10)
        private val recentPlayers = ConcurrentHashMap<UUID, MutableList<PlayerEntry>>()
        private const val MAX_RECENT_PLAYERS = 10

        /**
         * Records a player as recently viewed.
         */
        fun recordRecentPlayer(adminUuid: UUID, playerUuid: UUID, playerName: String) {
            val list = recentPlayers.getOrPut(adminUuid) { mutableListOf() }
            // Remove if already exists (to move to front)
            list.removeIf { it.uuid == playerUuid }
            // Add to front
            list.add(0, PlayerEntry(playerUuid, playerName, Bukkit.getPlayer(playerUuid) != null))
            // Trim to max size
            while (list.size > MAX_RECENT_PLAYERS) {
                list.removeAt(list.lastIndex)
            }
        }

        /**
         * Gets recent players for an admin.
         */
        fun getRecentPlayers(adminUuid: UUID): List<PlayerEntry> {
            return recentPlayers[adminUuid]?.toList() ?: emptyList()
        }
    }

    private val itemsPerPage = 21 // 3 rows x 7 columns for search results
    private var searchResults: List<PlayerEntry> = emptyList()

    // The admin whose recently viewed players are shown (setupForAdmin), shown again after a search.
    private var recentFor: UUID? = null

    init {
        // A search reads storage: its results are filled in open, before the menu opens.
        if (searchQuery.isEmpty()) setupItems()
    }

    override fun open(player: Player) {
        if (searchQuery.isEmpty()) return super.open(player)
        openAfterLoading(player) {
            searchResults = offThread { searchPlayers(searchQuery) }
            setupItems()
            recentFor?.let { setupForAdmin(it) }
        }
    }

    private suspend fun searchPlayers(query: String): List<PlayerEntry> {
        val lowerQuery = query.lowercase()
        val results = mutableListOf<PlayerEntry>()

        // Search online players
        for (player in Bukkit.getOnlinePlayers()) {
            if (player.name.lowercase().startsWith(lowerQuery)) {
                results.add(PlayerEntry(player.uniqueId, player.name, true))
            }
        }

        // Search offline players with stored data
        val storedUUIDs = plugin.serviceManager.storageService.getAllPlayerUUIDs()

        for (uuid in storedUUIDs) {
            // Skip if already added (online)
            if (results.any { it.uuid == uuid }) continue

            val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
            val name = offlinePlayer.name ?: continue

            if (name.lowercase().startsWith(lowerQuery)) {
                results.add(PlayerEntry(uuid, name, false))
            }
        }

        return results.sortedWith(compareByDescending<PlayerEntry> { it.online }.thenBy { it.name })
    }

    private fun setupItems() {
        // Fill border
        fillBorder(GUIComponents.filler())

        // Search button (asks for a name)
        setItem(4, GUIItemBuilder()
            .material(Material.NAME_TAG)
            .name(messages.get("gui-lookup-search-players"))
            .lore(if (searchQuery.isEmpty()) messages.lines("gui-lookup-click-to-search") else messages.lines("gui-lookup-current-search", "query" to searchQuery))
            .lore(messages.lines("gui-lookup-search-players-lore"))
            .onClick { event ->
                val player = event.player
                search(player)
            }
            .build()
        )

        // Clear search button (if searching)
        if (searchQuery.isNotEmpty()) {
            setItem(5, GUIItemBuilder()
                .material(Material.BARRIER)
                .name(messages.get("gui-lookup-clear-search"))
                .lore(messages.lines("gui-lookup-clear-search-lore"))
                .onClick { event ->
                    val player = event.player
                    PlayerLookupGUI(plugin, "", 0).open(player)
                }
                .build()
            )
        }

        // Populate content based on state
        if (searchQuery.isEmpty()) {
            setupRecentAndOnlinePlayers()
        } else {
            setupSearchResults()
        }

        // Navigation row
        setupNavigationRow()
    }

    private fun setupRecentAndOnlinePlayers() {
        // Get the admin viewing this GUI
        // Note: We'll use the first online player or stored recent list
        // In practice, the admin UUID is passed when opened

        // Left side: Recent Players (slots 10-12, 19-21, 28-30)
        setItem(1, 1, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-lookup-recent-players"))
            .lore(messages.lines("gui-lookup-recent-players-lore"))
            .build()
        )

        // Right side: Online Players (slots 14-16, 23-25, 32-34)
        setItem(1, 7, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-lookup-online-players"))
            .lore(messages.lines("gui-lookup-online-players-lore"))
            .build()
        )

        // Note: Recent players will be populated when we know the admin UUID
        // For now, show a placeholder

        // Online players section
        val onlinePlayers = Bukkit.getOnlinePlayers()
            .sortedBy { it.name }
            .take(9)

        val onlineSlots = listOf(14, 15, 16, 23, 24, 25, 32, 33, 34)
        for ((index, player) in onlinePlayers.withIndex()) {
            if (index >= onlineSlots.size) break
            setItem(onlineSlots[index], createPlayerItem(
                PlayerEntry(player.uniqueId, player.name, true)
            ))
        }
    }

    /**
     * Sets up the GUI with recent players for a specific admin.
     */
    fun setupForAdmin(adminUuid: UUID) {
        recentFor = adminUuid
        val recent = getRecentPlayers(adminUuid).take(9)
        val recentSlots = listOf(10, 11, 12, 19, 20, 21, 28, 29, 30)

        for ((index, entry) in recent.withIndex()) {
            if (index >= recentSlots.size) break
            // Update online status
            val isOnline = Bukkit.getPlayer(entry.uuid) != null
            val updatedEntry = entry.copy(online = isOnline)
            setItem(recentSlots[index], createPlayerItem(updatedEntry))
        }
    }

    private fun setupSearchResults() {
        // Search results header
        setItem(1, 4, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-lookup-search-results"))
            .lore(messages.lines("gui-lookup-search-results-lore", "count" to searchResults.size, "query" to searchQuery))
            .build()
        )

        // Calculate pagination
        val maxPage = if (searchResults.isEmpty()) 0 else (searchResults.size - 1) / itemsPerPage
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, searchResults.size)

        // Display results in a 3x7 grid (rows 2-4, columns 1-7)
        val resultSlots = mutableListOf<Int>()
        for (row in 2..4) {
            for (col in 1..7) {
                resultSlots.add(row * 9 + col)
            }
        }

        for (i in startIndex until endIndex) {
            val slotIndex = i - startIndex
            if (slotIndex >= resultSlots.size) break

            setItem(resultSlots[slotIndex], createPlayerItem(searchResults[i]))
        }

        // Page navigation
        if (page > 0) {
            setItem(48, GUIComponents.previousPageButton(page + 1) {
                // Note: This lambda won't work directly - need to handle in click
            })
            items[48] = GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-lookup-previous-page"))
                .lore(messages.lines("gui-lookup-previous-page-lore", "page" to page))
                .onClick { event ->
                    val player = event.player
                    PlayerLookupGUI(plugin, searchQuery, page - 1).open(player)
                }
                .build()
        }

        if (page < maxPage) {
            items[50] = GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-lookup-next-page"))
                .lore(messages.lines("gui-lookup-next-page-lore", "page" to (page + 2)))
                .onClick { event ->
                    val player = event.player
                    PlayerLookupGUI(plugin, searchQuery, page + 1).open(player)
                }
                .build()
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-lookup-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-lookup-page-lore", "count" to searchResults.size))
            .build()
        )
    }

    private fun setupNavigationRow() {
        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-lookup-back"))
            .lore(messages.lines("gui-lookup-back-lore"))
            .onClick { event ->
                val player = event.player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Player list button
        setItem(46, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-lookup-browse-all-players"))
            .lore(messages.lines("gui-lookup-browse-all-players-lore"))
            .onClick { event ->
                val player = event.player
                PlayerListGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-lookup-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun createPlayerItem(entry: PlayerEntry): GUIItem {
        return GUIItemBuilder()
            .head(entry.uuid)
            .name(entry.name, if (entry.online) Shade.GREEN else Shade.GRAY)
            .lore(messages.lines(if (entry.online) "gui-lookup-entry-online" else "gui-lookup-entry-offline"))
            .build().onClick { event ->
            val player = event.player
            // Record this as a recently viewed player
            recordRecentPlayer(player.uniqueId, entry.uuid, entry.name)
            // Open player detail GUI
            PlayerDetailGUI(plugin, entry.uuid, entry.name).open(player)
        }
    }

    private fun search(player: Player) = ask(
        player, "lookup", messages.get("gui-lookup-search-players"), Field("name", messages.get("gui-lookup-enter-name"), 16, searchQuery)
    ) { answer ->
        PlayerLookupGUI(plugin, answer?.text("name")?.trim() ?: searchQuery).also { it.setupForAdmin(player.uniqueId) }.open(player)
    }

    /**
     * Represents a player entry for display.
     */
    data class PlayerEntry(
        val uuid: UUID,
        val name: String,
        val online: Boolean
    )
}
