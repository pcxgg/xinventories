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
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

/**
 * Economy overview GUI showing per-group balance totals and leaderboards.
 *
 * Features:
 * - Per-group balance totals
 * - Top balances per group (leaderboard)
 * - Total economy value
 * - Click group to see player balances
 * - Economy health metrics
 */
class EconomyOverviewGUI(
    plugin: PluginContext,
    private val selectedGroup: String? = null,
    private var currentPage: Int = 0
) : AbstractGUI(
    plugin,
    if (selectedGroup != null) Words.of("gui-economy-title-group", "group" to selectedGroup)
    else Words.of("gui-economy-title"),
    54
) {
    companion object {
        private const val PLAYERS_PER_PAGE = 21
        private val CURRENCY_FORMAT = NumberFormat.getCurrencyInstance(Locale.US)
    }

    private var groupTotals: Map<String, Double> = emptyMap()
    private var topPlayers: List<Pair<String, Double>> = emptyList()
    private var totalEconomyValue: Double = 0.0
    private var totalPages: Int = 1

    // Read in the background and filled on the viewer's thread, then opened (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) { loadEconomyData() }

    private suspend fun loadEconomyData() {
        val economyService = plugin.serviceManager.economyService
        val storageService = plugin.serviceManager.storageService
        val groupService = plugin.serviceManager.groupService

        if (!economyService.isEnabled() || !economyService.isSeparateByGroup()) {
            setupDisabledView()
            return
        }

        // Calculate group totals
        val groups = groupService.getAllGroups()
        val playerUUIDs = storageService.getAllPlayerUUIDs()
        val totals = mutableMapOf<String, Double>()
        val playerBalances = mutableMapOf<UUID, MutableMap<String, Double>>()

        // Load all balances (a storage read per player) off the server thread
        offThread {
            for (uuid in playerUUIDs) {
                val balances = economyService.getAllBalancesAsync(uuid)
                playerBalances[uuid] = balances.toMutableMap()

                balances.forEach { (group, balance) ->
                    totals[group] = (totals[group] ?: 0.0) + balance
                }
            }
        }

        groupTotals = totals
        totalEconomyValue = totals.values.sum()

        // If a group is selected, load top players for that group
        if (selectedGroup != null) {
            topPlayers = offThread {
                playerBalances.mapNotNull { (uuid, balances) ->
                    val balance = balances[selectedGroup] ?: return@mapNotNull null
                    if (balance <= 0.0) return@mapNotNull null
                    val player = plugin.plugin.server.getOfflinePlayer(uuid)
                    val name = player.name ?: uuid.toString().take(8)
                    name to balance
                }.sortedByDescending { it.second }
            }

            totalPages = maxOf(1, (topPlayers.size + PLAYERS_PER_PAGE - 1) / PLAYERS_PER_PAGE)
            if (currentPage >= totalPages) currentPage = totalPages - 1
        }

        setupItems()
    }

    private fun setupDisabledView() {
        items.clear()
        fillBorder(GUIComponents.filler())

        setItem(2, 4, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-economy-economy-disabled"))
            .lore(messages.lines("gui-economy-economy-disabled-lore"))
            .build()
        )

        setItem(4, 4, GUIComponents.closeButton())
    }

    private fun setupItems() {
        items.clear()
        fillBorder(GUIComponents.filler())

        if (selectedGroup == null) {
            setupOverview()
        } else {
            setupGroupDetail()
        }

        setupNavigation()
    }

    private fun setupOverview() {
        // Total economy value
        setItem(0, 4, GUIItemBuilder()
            .material(Material.GOLD_BLOCK)
            .name(messages.get("gui-economy-total-economy-value"))
            .lore(Words.plain(formatCurrency(totalEconomyValue)).or(Shade.YELLOW))
            .lore(messages.lines("gui-economy-group-count", "count" to groupTotals.size))
            .build()
        )

        // Group totals
        var slot = 10
        val groups = groupTotals.entries.sortedByDescending { it.value }

        for ((group, total) in groups) {
            if (slot >= 44) break
            // Skip border slots
            if (slot % 9 == 0 || slot % 9 == 8) {
                slot++
                continue
            }

            val healthColor = getEconomyHealthColor(total)
            val material = getGroupMaterial(group)

            setItem(slot, GUIItemBuilder()
                .material(material)
                .name(Words.plain(group).or(Shade.AQUA))
                .lore(messages.get("gui-economy-total") + Words.plain(formatCurrency(total)).or(healthColor))
                .lore(messages.lines("gui-economy-click-leaderboard"))
                .onClick { event ->
                    val player = event.player
                    EconomyOverviewGUI(plugin, group, 0).open(player)
                }
                .build()
            )
            slot++
        }

        // Economy health indicator
        val wealthDistribution = calculateWealthDistribution()
        val healthColor = when {
            wealthDistribution < 0.3 -> Shade.GREEN
            wealthDistribution < 0.6 -> Shade.YELLOW
            else -> Shade.RED
        }
        val healthText = when {
            wealthDistribution < 0.3 -> messages.get("gui-economy-health-balanced")
            wealthDistribution < 0.6 -> messages.get("gui-economy-health-moderate")
            else -> messages.get("gui-economy-health-high")
        }

        setItem(4, 4, GUIItemBuilder()
            .material(Material.HEART_OF_THE_SEA)
            .name(messages.get("gui-economy-economy-health"))
            .lore(healthText.or(healthColor))
            .lore(messages.lines("gui-economy-gini", "gini" to String.format("%.2f", wealthDistribution)))
            .build()
        )
    }

    private fun setupGroupDetail() {
        // Group header
        val groupTotal = groupTotals[selectedGroup] ?: 0.0

        setItem(0, 4, GUIItemBuilder()
            .material(Material.GOLD_INGOT)
            .name(Words.plain(selectedGroup!!).or(Shade.GOLD))
            .lore(messages.get("gui-economy-total") + Words.plain(formatCurrency(groupTotal)).or(Shade.YELLOW))
            .lore(messages.lines("gui-economy-player-count", "count" to topPlayers.size))
            .build()
        )

        // Leaderboard
        val startIndex = currentPage * PLAYERS_PER_PAGE
        val pageEntries = topPlayers.drop(startIndex).take(PLAYERS_PER_PAGE)

        var slot = 10
        var rank = startIndex + 1
        for ((name, balance) in pageEntries) {
            if (slot >= 44) break
            // Skip border slots
            if (slot % 9 == 0 || slot % 9 == 8) {
                slot++
                continue
            }

            val rankColor = when (rank) {
                1 -> Shade.GOLD
                2 -> Shade.GRAY
                3 -> Shade.GOLD
                else -> Shade.WHITE
            }
            val rankMaterial = when (rank) {
                1 -> Material.GOLD_NUGGET
                2 -> Material.IRON_NUGGET
                3 -> Material.COPPER_INGOT
                else -> Material.PAPER
            }

            setItem(slot, GUIItemBuilder()
                .material(rankMaterial)
                .name(messages.get("gui-economy-rank", "rank" to rank, "player" to name).or(rankColor))
                .lore(Words.plain(formatCurrency(balance)).or(Shade.GREEN))
                .build()
            )
            slot++
            rank++
        }
    }

    private fun setupNavigation() {
        // Back button
        if (selectedGroup != null) {
            setItem(5, 0, GUIComponents.backButton { event ->
                    val player = event.player
                    EconomyOverviewGUI(plugin, null, 0).open(player)
                })
        }

        // Refresh
        setItem(5, 1, GUIItemBuilder()
            .material(Material.SUNFLOWER)
            .name(messages.get("gui-economy-refresh"))
            .lore(messages.lines("gui-economy-refresh-lore"))
            .onClick { event ->
                val player = event.player
                EconomyOverviewGUI(plugin, selectedGroup, currentPage).open(player)
            }
            .build()
        )

        if (selectedGroup != null) {
            // Page info
            setItem(5, 4, GUIItemBuilder()
                .material(Material.BOOK)
                .name(messages.get("gui-economy-page-of", "page" to (currentPage + 1), "pages" to totalPages))
                .lore(messages.lines("gui-economy-page-of-lore", "count" to topPlayers.size))
                .build()
            )

            // Previous page
            if (currentPage > 0) {
                setItem(5, 3, GUIComponents.previousPageButton(currentPage + 1) { event ->
                        val player = event.player
                        EconomyOverviewGUI(plugin, selectedGroup, currentPage - 1).open(player)
                    })
            }

            // Next page
            if (currentPage < totalPages - 1) {
                setItem(5, 5, GUIComponents.nextPageButton(currentPage + 1) { event ->
                        val player = event.player
                        EconomyOverviewGUI(plugin, selectedGroup, currentPage + 1).open(player)
                    })
            }
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton())
    }

    private fun formatCurrency(amount: Double): String {
        return CURRENCY_FORMAT.format(amount)
    }

    private fun getEconomyHealthColor(total: Double): Shade {
        return when {
            total < 1000 -> Shade.WHITE
            total < 100000 -> Shade.GREEN
            total < 1000000 -> Shade.YELLOW
            else -> Shade.GOLD
        }
    }

    private fun getGroupMaterial(group: String): Material {
        // Try to match group name to a thematic material
        return when {
            group.contains("survival", ignoreCase = true) -> Material.GRASS_BLOCK
            group.contains("creative", ignoreCase = true) -> Material.COMMAND_BLOCK
            group.contains("skyblock", ignoreCase = true) -> Material.SAND
            group.contains("prison", ignoreCase = true) -> Material.IRON_BARS
            group.contains("minigame", ignoreCase = true) -> Material.FIREWORK_ROCKET
            else -> Material.CHEST
        }
    }

    private fun calculateWealthDistribution(): Double {
        // Simple Gini coefficient calculation
        if (topPlayers.isEmpty()) return 0.0

        val balances = topPlayers.map { it.second }.sorted()
        val n = balances.size
        val mean = balances.average()

        if (mean == 0.0) return 0.0

        var sumDifferences = 0.0
        for (i in balances.indices) {
            for (j in balances.indices) {
                sumDifferences += kotlin.math.abs(balances[i] - balances[j])
            }
        }

        return sumDifferences / (2 * n * n * mean)
    }
}
