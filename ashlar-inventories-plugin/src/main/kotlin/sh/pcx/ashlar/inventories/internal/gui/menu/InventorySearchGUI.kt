package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.internal.util.modernMaterials
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.platform.customName
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import java.io.File
import java.util.UUID

/**
 * GUI for searching player inventories.
 *
 * Features:
 * - Search by item type (material selector)
 * - Search by item name (anvil input)
 * - Search by enchantment (enchantment selector)
 * - Search scope: all players, specific group, online only
 * - Results list showing player name, item location, quantity
 * - Click result to view player's inventory
 * - Export results to file option
 * - Pagination for results
 */
class InventorySearchGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    Words.of("gui-search-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Search by material
        setItem(1, 2, GUIItemBuilder()
            .material(Material.DIAMOND)
            .name(messages.get("gui-search-search-by-material"))
            .lore(messages.lines("gui-search-search-by-material-lore"))
            .onClick { event ->
                val player = event.player
                MaterialSelectorGUI(plugin).open(player)
            }
            .build()
        )

        // Search by enchantment
        setItem(1, 4, GUIItemBuilder()
            .material(Material.ENCHANTED_BOOK)
            .name(messages.get("gui-search-search-by-enchantment"))
            .lore(messages.lines("gui-search-search-by-enchantment-lore"))
            .onClick { event ->
                val player = event.player
                EnchantmentSelectorGUI(plugin).open(player)
            }
            .build()
        )

        // Search by name
        setItem(1, 6, GUIItemBuilder()
            .material(Material.NAME_TAG)
            .name(messages.get("gui-search-search-by-name"))
            .lore(messages.lines("gui-search-search-by-name-lore"))
            .onClick { event ->
                val player = event.player
                ask(player, "search-name", messages.get("gui-search-search-by-name"), Field("text", messages.get("gui-search-enter-name"))) { answer ->
                    val text = answer?.text("text")?.trim().orEmpty()
                    if (text.isEmpty()) InventorySearchGUI(plugin).open(player)
                    else SearchScopeSelectGUI(plugin, SearchType.NAME, nameQuery = text).open(player)
                }
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .lore(messages.lines("gui-search-back-lore"))
            .onClick { event ->
                val player = event.player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }
}

/**
 * GUI for selecting a material to search for.
 */
class MaterialSelectorGUI(
    plugin: PluginContext,
    private val page: Int = 0,
    private val category: MaterialCategory = MaterialCategory.ALL
) : AbstractGUI(
    plugin,
    Words.of("gui-search-select-material-title"),
    54
) {

    private val itemsPerPage = 36
    private val materials: List<Material>

    init {
        materials = getMaterialsForCategory(category)
        setupItems()
    }

    private fun getMaterialsForCategory(category: MaterialCategory): List<Material> {
        return when (category) {
            MaterialCategory.ALL -> modernMaterials.filter { !it.isAir && it.isItem }
            MaterialCategory.WEAPONS -> modernMaterials.filter {
                it.name.contains("SWORD") || it.name.contains("BOW") ||
                        it.name.contains("CROSSBOW") || it.name.contains("TRIDENT") ||
                        it.name.contains("AXE")
            }
            MaterialCategory.ARMOR -> modernMaterials.filter {
                it.name.contains("HELMET") || it.name.contains("CHESTPLATE") ||
                        it.name.contains("LEGGINGS") || it.name.contains("BOOTS") ||
                        it.name.contains("SHIELD") || it.name.contains("ELYTRA")
            }
            MaterialCategory.TOOLS -> modernMaterials.filter {
                it.name.contains("PICKAXE") || it.name.contains("SHOVEL") ||
                        it.name.contains("HOE") || it.name.contains("SHEARS") ||
                        it.name.contains("FLINT_AND_STEEL") || it.name.contains("FISHING_ROD")
            }
            MaterialCategory.BLOCKS -> modernMaterials.filter { it.isBlock && it.isItem }
            MaterialCategory.FOOD -> modernMaterials.filter { it.isEdible }
            MaterialCategory.VALUABLE -> listOf(
                Material.DIAMOND, Material.DIAMOND_BLOCK, Material.EMERALD, Material.EMERALD_BLOCK,
                Material.GOLD_INGOT, Material.GOLD_BLOCK, Material.IRON_INGOT, Material.IRON_BLOCK,
                Material.NETHERITE_INGOT, Material.NETHERITE_BLOCK, Material.ANCIENT_DEBRIS,
                Material.NETHER_STAR, Material.BEACON, Material.TOTEM_OF_UNDYING,
                Material.ENCHANTED_GOLDEN_APPLE, Material.ELYTRA, Material.TRIDENT
            ).filter { Material.entries.contains(it) }
        }.sortedBy { it.name }
    }

    private fun setupItems() {
        // Fill bottom two rows with filler
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (materials.isEmpty()) 0 else (materials.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .lore(messages.lines("gui-search-back-to-search-lore"))
            .onClick { event ->
                val player = event.player
                InventorySearchGUI(plugin).open(player)
            }
            .build()
        )

        // Category buttons
        setItem(46, createCategoryButton(MaterialCategory.VALUABLE, Material.DIAMOND, messages.getRaw("gui-search-category-valuable")))
        setItem(47, createCategoryButton(MaterialCategory.WEAPONS, Material.DIAMOND_SWORD, messages.getRaw("gui-search-category-weapons")))

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-previous-page"))
                .onClick { event ->
                    val player = event.player
                    MaterialSelectorGUI(plugin, page - 1, category).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-search-materials-page-lore", "category" to category.name, "count" to materials.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.player
                    MaterialSelectorGUI(plugin, page + 1, category).open(player)
                }
                .build()
            )
        }

        // More category buttons
        setItem(51, createCategoryButton(MaterialCategory.ARMOR, Material.DIAMOND_CHESTPLATE, messages.getRaw("gui-search-category-armor")))
        setItem(52, createCategoryButton(MaterialCategory.TOOLS, Material.DIAMOND_PICKAXE, messages.getRaw("gui-search-category-tools")))

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Populate materials
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, materials.size)

        for (i in startIndex until endIndex) {
            val material = materials[i]
            val slot = i - startIndex

            setItem(slot, GUIItemBuilder()
                .material(material)
                .name(formatMaterialName(material), Shade.WHITE)
                .lore(messages.lines("gui-search-material-click"))
                .onClick { event ->
                    val player = event.player
                    SearchScopeSelectGUI(plugin, SearchType.MATERIAL, material = material).open(player)
                }
                .build()
            )
        }
    }

    private fun createCategoryButton(cat: MaterialCategory, material: Material, name: Words): GUIItem {
        val selected = cat == category
        return GUIItemBuilder()
            .material(material)
            .name(name, if (selected) Shade.GREEN else Shade.GRAY)
            .lore(messages.lines(if (selected) "gui-search-category-selected" else "gui-search-category-click"))
            .onClick { event ->
                val player = event.player
                MaterialSelectorGUI(plugin, 0, cat).open(player)
            }
            .build()
    }

    private fun formatMaterialName(material: Material): String {
        return material.name.lowercase().replace('_', ' ')
            .split(' ')
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }
}

enum class MaterialCategory {
    ALL, WEAPONS, ARMOR, TOOLS, BLOCKS, FOOD, VALUABLE
}

/**
 * GUI for selecting an enchantment to search for.
 */
class EnchantmentSelectorGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-search-select-enchantment-title"),
    54
) {

    private val itemsPerPage = 45
    private val enchantments: List<Enchantment>

    init {
        enchantments = Enchantment.values().toList().sortedBy { it.key.key }
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (enchantments.isEmpty()) 0 else (enchantments.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .lore(messages.lines("gui-search-back-to-search-lore"))
            .onClick { event ->
                val player = event.player
                InventorySearchGUI(plugin).open(player)
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-previous-page"))
                .onClick { event ->
                    val player = event.player
                    EnchantmentSelectorGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-search-enchantments-page-lore", "count" to enchantments.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.player
                    EnchantmentSelectorGUI(plugin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Populate enchantments
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, enchantments.size)

        for (i in startIndex until endIndex) {
            val enchantment = enchantments[i]
            val slot = i - startIndex

            setItem(slot, GUIItemBuilder()
                .material(Material.ENCHANTED_BOOK)
                .name(formatEnchantmentName(enchantment), Shade.LIGHT_PURPLE)
                .lore(messages.lines("gui-search-enchantment-lore", "level" to enchantment.maxLevel))
                .onClick { event ->
                    val player = event.player
                    SearchScopeSelectGUI(plugin, SearchType.ENCHANTMENT, enchantment = enchantment).open(player)
                }
                .build()
            )
        }
    }

    private fun formatEnchantmentName(enchantment: Enchantment): String {
        return enchantment.key.key.replace('_', ' ')
            .split(' ')
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }
}

enum class SearchType {
    MATERIAL, ENCHANTMENT, NAME
}

/**
 * GUI for selecting search scope.
 */
class SearchScopeSelectGUI(
    plugin: PluginContext,
    private val searchType: SearchType,
    private val material: Material? = null,
    private val enchantment: Enchantment? = null,
    private val nameQuery: String? = null
) : AbstractGUI(
    plugin,
    Words.of("gui-search-select-scope-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Search info
        val searchDesc = when (searchType) {
            SearchType.MATERIAL -> messages.lines("gui-search-describe-material", "material" to material?.name?.lowercase()?.replace('_', ' '))
            SearchType.ENCHANTMENT -> messages.lines("gui-search-describe-enchantment", "enchantment" to enchantment?.key?.key?.replace('_', ' '))
            SearchType.NAME -> messages.lines("gui-search-describe-name", "text" to nameQuery)
        }

        setItem(0, 4, GUIItemBuilder()
            .material(Material.COMPASS)
            .name(messages.get("gui-search-search"))
            .lore(searchDesc)
            .build()
        )

        // All players
        setItem(1, 2, GUIItemBuilder()
            .material(Material.ENDER_CHEST)
            .name(messages.get("gui-search-all-players"))
            .lore(messages.lines("gui-search-all-players-lore"))
            .onClick { event ->
                val player = event.player
                executeSearch(player, SearchScope.ALL)
            }
            .build()
        )

        // Online only
        setItem(1, 4, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-search-online-players-only"))
            .lore(messages.lines("gui-search-online-players-only-lore"))
            .onClick { event ->
                val player = event.player
                executeSearch(player, SearchScope.ONLINE)
            }
            .build()
        )

        // Specific group
        setItem(1, 6, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-search-specific-group"))
            .lore(messages.lines("gui-search-specific-group-lore"))
            .onClick { event ->
                val player = event.player
                SearchGroupSelectGUI(plugin, searchType, material, enchantment, nameQuery).open(player)
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .onClick { event ->
                val player = event.player
                when (searchType) {
                    SearchType.MATERIAL -> MaterialSelectorGUI(plugin).open(player)
                    SearchType.ENCHANTMENT -> EnchantmentSelectorGUI(plugin).open(player)
                    SearchType.NAME -> InventorySearchGUI(plugin).open(player)
                }
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun executeSearch(player: Player, scope: SearchScope) {
        messages.sendRaw(player, "gui-search-searching")
        player.closeInventory()

        // Reads every matching player's data: suspend on storage instead of blocking the server.
        launchFor(player) {
            val results = performSearch(scope, null)
            if (!player.isOnline) return@launchFor

            if (results.isEmpty()) {
                messages.sendRaw(player, "gui-search-no-results")
                return@launchFor
            }

            SearchResultsGUI(plugin, results, searchType, material, enchantment, nameQuery).open(player)
        }
    }

    private suspend fun performSearch(scope: SearchScope, groupName: String?): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val storageService = plugin.serviceManager.storageService

        val uuidsToSearch: List<UUID> = when (scope) {
            SearchScope.ALL -> storageService.getAllPlayerUUIDs().toList()
            SearchScope.ONLINE -> Bukkit.getOnlinePlayers().map { it.uniqueId }
            SearchScope.GROUP -> {
                if (groupName == null) return emptyList()
                storageService.getAllPlayerUUIDs().filter { uuid ->
                    groupName in storageService.getPlayerGroups(uuid)
                }.toList()
            }
        }

        for (uuid in uuidsToSearch) {
            val playerName = Bukkit.getOfflinePlayer(uuid).name ?: continue
            val allData = storageService.loadAllPlayerData(uuid)

            for ((key, data) in allData) {
                // Search main inventory
                for ((slot, item) in data.mainInventory) {
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.get("gui-search-location-inventory", "slot" to (slot + 1)),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search armor
                for ((slot, item) in data.armorInventory) {
                    if (matchesSearch(item)) {
                        val armorName = when (slot) {
                            0 -> messages.getRaw("gui-search-location-boots")
                            1 -> messages.getRaw("gui-search-location-leggings")
                            2 -> messages.getRaw("gui-search-location-chestplate")
                            3 -> messages.getRaw("gui-search-location-helmet")
                            else -> messages.getRaw("gui-search-location-armor")
                        }
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = armorName,
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search offhand
                data.offhand?.let { item ->
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.getRaw("gui-search-location-offhand"),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search ender chest
                for ((slot, item) in data.enderChest) {
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.get("gui-search-location-ender-chest", "slot" to (slot + 1)),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }
            }
        }

        return results
    }

    private fun matchesSearch(item: ItemStack): Boolean {
        return when (searchType) {
            SearchType.MATERIAL -> item.type == material
            SearchType.ENCHANTMENT -> {
                val meta = item.itemMeta
                meta?.hasEnchant(enchantment!!) == true ||
                        (meta is org.bukkit.inventory.meta.EnchantmentStorageMeta &&
                                meta.hasStoredEnchant(enchantment!!))
            }
            SearchType.NAME -> {
                item.customName()?.contains(nameQuery!!, ignoreCase = true) == true
            }
        }
    }
}

enum class SearchScope {
    ALL, ONLINE, GROUP
}

data class SearchResult(
    val playerUuid: UUID,
    val playerName: String,
    val group: String,
    val location: Words,
    val item: ItemStack,
    val quantity: Int
)

/**
 * GUI for selecting a group to search in.
 */
class SearchGroupSelectGUI(
    plugin: PluginContext,
    private val searchType: SearchType,
    private val material: Material?,
    private val enchantment: Enchantment?,
    private val nameQuery: String?,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-search-select-group-title"),
    54
) {

    private val itemsPerPage = 45
    private val groups = plugin.serviceManager.groupService.getAllGroups()
        .sortedBy { it.name.lowercase() }

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (groups.isEmpty()) 0 else (groups.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .onClick { event ->
                val player = event.player
                SearchScopeSelectGUI(plugin, searchType, material, enchantment, nameQuery).open(player)
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-previous-page"))
                .onClick { event ->
                    val player = event.player
                    SearchGroupSelectGUI(plugin, searchType, material, enchantment, nameQuery, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-search-groups-page-lore", "count" to groups.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.player
                    SearchGroupSelectGUI(plugin, searchType, material, enchantment, nameQuery, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Populate groups
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, groups.size)

        for (i in startIndex until endIndex) {
            val group = groups[i]
            val slot = i - startIndex

            setItem(slot, GUIItemBuilder()
                .material(if (group.isDefault) Material.ENDER_CHEST else Material.CHEST)
                .name(group.name, if (group.isDefault) Shade.LIGHT_PURPLE else Shade.AQUA)
                .lore(messages.lines("gui-search-group-click"))
                .onClick { event ->
                    val player = event.player
                    executeGroupSearch(player, group.name)
                }
                .build()
            )
        }
    }

    private fun executeGroupSearch(player: Player, groupName: String) {
        messages.sendRaw(player, "gui-search-searching-group", "group" to groupName)
        player.closeInventory()

        // Reads every matching player's data: suspend on storage instead of blocking the server.
        launchFor(player) {
            val results = performSearch(groupName)
            if (!player.isOnline) return@launchFor

            if (results.isEmpty()) {
                messages.sendRaw(player, "gui-search-no-results")
                return@launchFor
            }

            SearchResultsGUI(plugin, results, searchType, material, enchantment, nameQuery).open(player)
        }
    }

    private suspend fun performSearch(groupName: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        val storageService = plugin.serviceManager.storageService

        val uuidsToSearch = storageService.getAllPlayerUUIDs().filter { uuid ->
            groupName in storageService.getPlayerGroups(uuid)
        }.toList()

        for (uuid in uuidsToSearch) {
            val playerName = Bukkit.getOfflinePlayer(uuid).name ?: continue
            val allData = storageService.loadAllPlayerData(uuid)

            for ((key, data) in allData) {
                if (data.group != groupName) continue

                // Search main inventory
                for ((slot, item) in data.mainInventory) {
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.get("gui-search-location-inventory", "slot" to (slot + 1)),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search armor
                for ((slot, item) in data.armorInventory) {
                    if (matchesSearch(item)) {
                        val armorName = when (slot) {
                            0 -> messages.getRaw("gui-search-location-boots")
                            1 -> messages.getRaw("gui-search-location-leggings")
                            2 -> messages.getRaw("gui-search-location-chestplate")
                            3 -> messages.getRaw("gui-search-location-helmet")
                            else -> messages.getRaw("gui-search-location-armor")
                        }
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = armorName,
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search offhand
                data.offhand?.let { item ->
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.getRaw("gui-search-location-offhand"),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }

                // Search ender chest
                for ((slot, item) in data.enderChest) {
                    if (matchesSearch(item)) {
                        results.add(SearchResult(
                            playerUuid = uuid,
                            playerName = playerName,
                            group = data.group,
                            location = messages.get("gui-search-location-ender-chest", "slot" to (slot + 1)),
                            item = item.clone(),
                            quantity = item.amount
                        ))
                    }
                }
            }
        }

        return results
    }

    private fun matchesSearch(item: ItemStack): Boolean {
        return when (searchType) {
            SearchType.MATERIAL -> item.type == material
            SearchType.ENCHANTMENT -> {
                val meta = item.itemMeta
                meta?.hasEnchant(enchantment!!) == true ||
                        (meta is org.bukkit.inventory.meta.EnchantmentStorageMeta &&
                                meta.hasStoredEnchant(enchantment!!))
            }
            SearchType.NAME -> {
                item.customName()?.contains(nameQuery!!, ignoreCase = true) == true
            }
        }
    }
}

/**
 * GUI for displaying search results.
 */
class SearchResultsGUI(
    plugin: PluginContext,
    private val results: List<SearchResult>,
    private val searchType: SearchType,
    private val material: Material?,
    private val enchantment: Enchantment?,
    private val nameQuery: String?,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-search-results-title", "count" to results.size),
    54
) {

    private val itemsPerPage = 45

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (results.isEmpty()) 0 else (results.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .lore(messages.lines("gui-search-back-to-results-lore"))
            .onClick { event ->
                val player = event.player
                InventorySearchGUI(plugin).open(player)
            }
            .build()
        )

        // Export results button
        setItem(46, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-search-export-results"))
            .lore(messages.lines("gui-search-export-results-lore"))
            .onClick { event ->
                val player = event.player
                exportResults(player)
            }
            .build()
        )

        // Total count
        val totalQuantity = results.sumOf { it.quantity }
        setItem(47, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-statistics"))
            .lore(messages.lines("gui-search-statistics-lore", "count" to results.size, "items" to totalQuantity, "players" to (results.map { it.playerUuid }.distinct().size)))
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-previous-page"))
                .onClick { event ->
                    val player = event.player
                    SearchResultsGUI(plugin, results, searchType, material, enchantment, nameQuery, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-search-results-page-lore", "count" to results.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.player
                    SearchResultsGUI(plugin, results, searchType, material, enchantment, nameQuery, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Populate results
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, results.size)

        for (i in startIndex until endIndex) {
            val result = results[i]
            val slot = i - startIndex

            setItem(slot, createResultItem(result))
        }
    }

    private fun createResultItem(result: SearchResult): GUIItem {
        return GUIItem(result.item, messages.lines("gui-search-result-lore", "player" to result.playerName, "group" to result.group,
            "location" to result.location, "quantity" to result.quantity)) { event ->
            val player = event.player
            InventoryViewGUI(plugin, result.playerUuid, result.playerName, result.group).open(player)
        }
    }

    private fun exportResults(player: Player) {
        val exportFile = File(plugin.plugin.dataFolder, "exports/search-${System.currentTimeMillis()}.csv")
        exportFile.parentFile?.mkdirs()

        val csv = StringBuilder()
        csv.appendLine("Player,UUID,Group,Location,Item,Quantity")

        for (result in results) {
            csv.appendLine("${result.playerName},${result.playerUuid},${result.group},${messages.plain(result.location)},${result.item.type.name},${result.quantity}")
        }

        exportFile.writeText(csv.toString())
        messages.sendRaw(player, "gui-search-exported", "file" to exportFile.name)
    }
}
