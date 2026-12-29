package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * Main admin menu for Ashlar Inventories.
 */
class MainMenuGUI(plugin: PluginContext) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-main-title"),
    54
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill border
        fillBorder(GUIComponents.filler())

        // === Row 1: Core Management ===

        // Groups button
        setItem(1, 1, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-main-manage-groups"))
            .lore(messages.lines("gui-main-manage-groups-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupListGUI(plugin).open(player)
            }
            .build()
        )

        // Worlds button
        setItem(1, 3, GUIItemBuilder()
            .material(Material.GRASS_BLOCK)
            .name(messages.get("gui-main-manage-worlds"))
            .lore(messages.lines("gui-main-manage-worlds-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                WorldManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Players button
        setItem(1, 5, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-main-player-management"))
            .lore(messages.lines("gui-main-player-management-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                PlayerListGUI(plugin).open(player)
            }
            .build()
        )

        // Storage info button
        setItem(1, 7, GUIItemBuilder()
            .material(Material.ENDER_CHEST)
            .name(messages.get("gui-main-storage-info"))
            .lore(messages.lines("gui-main-storage-info-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                showStorageInfo(player)
            }
            .build()
        )

        // === Row 2: Administration Tools ===

        // Template Manager
        setItem(2, 1, GUIItemBuilder()
            .material(Material.BOOKSHELF)
            .name(messages.get("gui-main-template-manager"))
            .lore(messages.lines("gui-main-template-manager-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Group Browser
        setItem(2, 3, GUIItemBuilder()
            .material(Material.COMPASS)
            .name(messages.get("gui-main-group-browser"))
            .lore(messages.lines("gui-main-group-browser-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                GroupBrowserGUI(plugin).open(player)
            }
            .build()
        )

        // Bulk Operations
        setItem(2, 5, GUIItemBuilder()
            .material(Material.COMMAND_BLOCK)
            .name(messages.get("gui-main-bulk-operations"))
            .lore(messages.lines("gui-main-bulk-operations-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                BulkOperationsGUI(plugin).open(player)
            }
            .build()
        )

        // Inventory Search
        setItem(2, 7, GUIItemBuilder()
            .material(Material.SPYGLASS)
            .name(messages.get("gui-main-inventory-search"))
            .lore(messages.lines("gui-main-inventory-search-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                InventorySearchGUI(plugin).open(player)
            }
            .build()
        )

        // === Row 3: Monitoring, data and configuration tools ===

        setItem(3, 1, toolButton(Material.IRON_BARS, messages.get("gui-main-lock-manager"),
            messages.lines("gui-main-lock-manager-lore"), "ashlar.inventories.command.lock") { LockManagerGUI(plugin) })

        setItem(3, 2, toolButton(Material.GOLD_INGOT, messages.get("gui-main-economy-overview"),
            messages.lines("gui-main-economy-overview-lore"), "ashlar.inventories.command.balance.set") { EconomyOverviewGUI(plugin) })

        setItem(3, 3, toolButton(Material.CLOCK, messages.get("gui-main-statistics"),
            messages.lines("gui-main-statistics-lore"), "ashlar.inventories.admin.stats") { StatisticsDashboardGUI(plugin) })

        setItem(3, 4, toolButton(Material.CHEST_MINECART, messages.get("gui-main-backups"),
            messages.lines("gui-main-backups-lore"), "ashlar.inventories.command.backup") { BackupManagerGUI(plugin) })

        setItem(3, 5, toolButton(Material.HOPPER, messages.get("gui-main-import"),
            messages.lines("gui-main-import-lore"), "ashlar.inventories.command.import") { ImportWizardGUI(plugin) })

        setItem(3, 6, toolButton(Material.DROPPER, messages.get("gui-main-export"),
            messages.lines("gui-main-export-lore"), "ashlar.inventories.admin.export") { ExportToolGUI(plugin) })

        setItem(3, 7, toolButton(Material.TRIPWIRE_HOOK, messages.get("gui-main-shared-slots"),
            messages.lines("gui-main-shared-slots-lore"), "ashlar.inventories.admin") { SharedSlotsEditorGUI(plugin) })

        // === Row 4: Info section ===

        // Info item
        setItem(4, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-main-xinventories"))
            .lore(messages.lines("gui-main-xinventories-lore"))
            .build()
        )

        // Close button
        setItem(5, 4, GUIComponents.closeButton(messages))
    }

    /** A button that opens the menu [open] builds for a viewer with [permission]. */
    private fun toolButton(
        material: Material,
        name: Component,
        description: List<Component>,
        permission: String,
        open: () -> AbstractGUI
    ): GUIItem {
        return GUIItemBuilder().material(material).name(name)
            .lore(description)
            .lore(messages.lines("gui-main-tool-click"))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (player.hasPermission(permission)) {
                    open().open(player)
                } else {
                    messages.sendRaw(player, "gui-main-no-permission", "menu" to PlainTextComponentSerializer.plainText().serialize(name))
                }
            }
            .build()
    }

    private fun showStorageInfo(player: Player) {
        val storageService = plugin.serviceManager.storageService
        val config = plugin.configManager.mainConfig
        val cacheStats = storageService.getCacheStats()

        messages.sendRaw(player, "gui-main-storage-info-chat",
            "type" to config.storage.type.toString(),
            "size" to cacheStats.size.toString(), "max" to cacheStats.maxSize.toString(),
            "rate" to String.format("%.1f", cacheStats.hitRate * 100))
    }

    override fun fillEmptySlots(inventory: Inventory) {
        // Fill any remaining empty slots both visually AND in the items map
        val filler = GUIComponents.filler()
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
