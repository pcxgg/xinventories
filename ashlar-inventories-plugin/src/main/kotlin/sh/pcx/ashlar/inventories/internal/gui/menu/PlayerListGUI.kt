package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import java.util.*

/**
 * GUI for listing players with stored inventory data.
 */
class PlayerListGUI(
    plugin: PluginContext,
    private val page: Int = 0,
    private val showOnlineOnly: Boolean = true
) : AbstractGUI(
    plugin,
    Words.of(if (showOnlineOnly) "gui-players-title-online" else "gui-players-title-all"),
    54
) {

    private val itemsPerPage = 45
    private var players: List<PlayerEntry> = emptyList()

    override fun open(player: Player) = openAfterLoading(player) {
        players = loadPlayers()
        setupItems()
    }

    private suspend fun loadPlayers(): List<PlayerEntry> {
        return if (showOnlineOnly) {
            Bukkit.getOnlinePlayers()
                .sortedBy { it.name }
                .map { PlayerEntry(it.uniqueId, it.name, true) }
        } else {
            // Load all players from storage
            val onlinePlayers = Bukkit.getOnlinePlayers().map { it.uniqueId }.toSet()
            val allUUIDs = plugin.serviceManager.storageService.getAllPlayerUUIDs()

            allUUIDs.mapNotNull { uuid ->
                val online = uuid in onlinePlayers
                val name = Bukkit.getOfflinePlayer(uuid).name ?: return@mapNotNull null
                PlayerEntry(uuid, name, online)
            }.sortedWith(compareByDescending<PlayerEntry> { it.online }.thenBy { it.name })
        }
    }

    private fun setupItems() {
        // Fill bottom row
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (players.isEmpty()) 0 else (players.size - 1) / itemsPerPage

        // Back button - set explicitly with slot number
        val backButton = GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-players-back"))
            .lore(messages.lines("gui-players-back-lore"))
            .onClick { event ->
                val player = event.player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        items[45] = backButton // Ensure back button is in the items map

        // Toggle online/all
        setItem(46, GUIItemBuilder()
            .material(if (showOnlineOnly) Material.LIME_DYE else Material.GRAY_DYE)
            .name(messages.get(if (showOnlineOnly) "gui-players-showing-online" else "gui-players-showing-all"))
            .lore(messages.lines("gui-players-lore-click-to-toggle"))
            .onClick { event ->
                val player = event.player
                PlayerListGUI(plugin, 0, !showOnlineOnly).open(player)
            }
            .build()
        )

        // Previous page
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-players-previous-page"))
                .lore(messages.lines("gui-players-previous-page-lore", "page" to page))
                .onClick { event ->
                    val player = event.player
                    PlayerListGUI(plugin, page - 1, showOnlineOnly).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-players-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-players-page-lore", "count" to players.size))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-players-next-page"))
                .lore(messages.lines("gui-players-next-page-lore", "page" to (page + 2)))
                .onClick { event ->
                    val player = event.player
                    PlayerListGUI(plugin, page + 1, showOnlineOnly).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-players-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Populate players
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, players.size)

        for (i in startIndex until endIndex) {
            val playerEntry = players[i]
            val slot = i - startIndex

            setItem(slot, createPlayerItem(playerEntry))
        }
    }

    private fun createPlayerItem(entry: PlayerEntry): GUIItem {
        return GUIItemBuilder()
            .head(entry.uuid)
            .name(entry.name, if (entry.online) Shade.GREEN else Shade.GRAY)
            .lore(messages.lines(if (entry.online) "gui-players-entry-online" else "gui-players-entry-offline"))
            .build().onClick { event ->
            val player = event.player
            PlayerDetailGUI(plugin, entry.uuid, entry.name).open(player)
        }
    }

    private data class PlayerEntry(
        val uuid: UUID,
        val name: String,
        val online: Boolean
    )
}
