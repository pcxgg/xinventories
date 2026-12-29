package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.util.modernMaterials
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.Group
import java.io.File
import java.util.UUID
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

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
    plugin.serviceManager.messageService.get("gui-search-title"),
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
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
                EnchantmentSelectorGUI(plugin).open(player)
            }
            .build()
        )

        // Search by name
        setItem(1, 6, GUIItemBuilder()
            .material(Material.NAME_TAG)
            .name(messages.get("gui-search-search-by-name"))
            .lore(messages.lines("gui-search-search-by-name-lore"))
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .lore(messages.lines("gui-search-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-search-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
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
 * GUI for selecting a material to search for.
 */
class MaterialSelectorGUI(
    plugin: PluginContext,
    private val page: Int = 0,
    private val category: MaterialCategory = MaterialCategory.ALL
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-search-select-material-title"),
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
                val player = event.whoClicked as Player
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
                    val player = event.whoClicked as Player
                    MaterialSelectorGUI(plugin, page - 1, category).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-search-materials-page-lore", "category" to category.name.toString(), "count" to materials.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
                .name(formatMaterialName(material), NamedTextColor.WHITE)
                .lore(messages.lines("gui-search-material-click"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    SearchScopeSelectGUI(plugin, SearchType.MATERIAL, material = material).open(player)
                }
                .build()
            )
        }
    }

    private fun createCategoryButton(cat: MaterialCategory, material: Material, name: String): GUIItem {
        val selected = cat == category
        return GUIItemBuilder()
            .material(material)
            .name(name, if (selected) NamedTextColor.GREEN else NamedTextColor.GRAY)
            .lore(messages.lines(if (selected) "gui-search-category-selected" else "gui-search-category-click"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MaterialSelectorGUI(plugin, 0, cat).open(player)
            }
            .build()
    }

    private fun formatMaterialName(material: Material): String {
        return material.name.lowercase().replace('_', ' ')
            .split(' ')
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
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
    plugin.serviceManager.messageService.get("gui-search-select-enchantment-title"),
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
                val player = event.whoClicked as Player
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
                    val player = event.whoClicked as Player
                    EnchantmentSelectorGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-search-enchantments-page-lore", "count" to enchantments.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
                .name(formatEnchantmentName(enchantment), NamedTextColor.LIGHT_PURPLE)
                .lore(messages.lines("gui-search-enchantment-lore", "level" to enchantment.maxLevel.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
    plugin.serviceManager.messageService.get("gui-search-select-scope-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Search info
        val searchDesc = when (searchType) {
            SearchType.MATERIAL -> messages.lines("gui-search-describe-material", "material" to material?.name?.lowercase()?.replace('_', ' ').toString())
            SearchType.ENCHANTMENT -> messages.lines("gui-search-describe-enchantment", "enchantment" to enchantment?.key?.key?.replace('_', ' ').toString())
            SearchType.NAME -> messages.lines("gui-search-describe-name", "text" to nameQuery.toString())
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
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
                SearchGroupSelectGUI(plugin, searchType, material, enchantment, nameQuery).open(player)
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-search-back"))
            .onClick { event ->
                val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
                            location = messages.getRaw("gui-search-location-inventory").replace("{slot}", (slot + 1).toString()),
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
                            location = messages.getRaw("gui-search-location-ender-chest").replace("{slot}", (slot + 1).toString()),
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
                val meta = item.itemMeta
                meta?.displayName()?.toString()?.contains(nameQuery!!, ignoreCase = true) == true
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

enum class SearchScope {
    ALL, ONLINE, GROUP
}

data class SearchResult(
    val playerUuid: UUID,
    val playerName: String,
    val group: String,
    val location: String,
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
    plugin.serviceManager.messageService.get("gui-search-select-group-title"),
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
                val player = event.whoClicked as Player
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
                    val player = event.whoClicked as Player
                    SearchGroupSelectGUI(plugin, searchType, material, enchantment, nameQuery, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-search-groups-page-lore", "count" to groups.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
                .name(group.name, if (group.isDefault) NamedTextColor.LIGHT_PURPLE else NamedTextColor.AQUA)
                .lore(messages.lines("gui-search-group-click"))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
                            location = messages.getRaw("gui-search-location-inventory").replace("{slot}", (slot + 1).toString()),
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
                            location = messages.getRaw("gui-search-location-ender-chest").replace("{slot}", (slot + 1).toString()),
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
                val meta = item.itemMeta
                meta?.displayName()?.toString()?.contains(nameQuery!!, ignoreCase = true) == true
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
    plugin.serviceManager.messageService.get("gui-search-results-title", "count" to results.size.toString()),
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
                val player = event.whoClicked as Player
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
                val player = event.whoClicked as Player
                exportResults(player)
            }
            .build()
        )

        // Total count
        val totalQuantity = results.sumOf { it.quantity }
        setItem(47, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-statistics"))
            .lore(messages.lines("gui-search-statistics-lore", "count" to results.size.toString(), "items" to totalQuantity.toString(), "players" to (results.map { it.playerUuid }.distinct().size).toString()))
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    SearchResultsGUI(plugin, results, searchType, material, enchantment, nameQuery, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-search-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-search-results-page-lore", "count" to results.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-search-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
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
                event.whoClicked.closeInventory()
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
        val item = result.item.clone()
        val meta = item.itemMeta

        val lore = meta?.lore()?.toMutableList() ?: mutableListOf()
        // A blank line only to set the result apart from lore the item has.
        if (lore.isNotEmpty()) lore.add(Component.empty())
        lore += loreOf("gui-search-result-lore", "player" to result.playerName, "group" to result.group,
            "location" to result.location, "quantity" to result.quantity.toString())

        meta?.lore(lore)
        item.itemMeta = meta

        return GUIItem(item) { event ->
            val player = event.whoClicked as Player
            InventoryViewGUI(plugin, result.playerUuid, result.playerName, result.group).open(player)
        }
    }

    private fun exportResults(player: Player) {
        val exportFile = File(plugin.plugin.dataFolder, "exports/search-${System.currentTimeMillis()}.csv")
        exportFile.parentFile?.mkdirs()

        val csv = StringBuilder()
        csv.appendLine("Player,UUID,Group,Location,Item,Quantity")

        for (result in results) {
            csv.appendLine("${result.playerName},${result.playerUuid},${result.group},${result.location},${result.item.type.name},${result.quantity}")
        }

        exportFile.writeText(csv.toString())
        messages.sendRaw(player, "gui-search-exported", "file" to exportFile.name)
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
