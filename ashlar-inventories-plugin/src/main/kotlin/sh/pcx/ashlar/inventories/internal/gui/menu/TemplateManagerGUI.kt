package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.hideDefaultTooltip
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.InventoryTemplate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for managing inventory templates.
 *
 * Features:
 * - List all templates with icons
 * - Create new template from current inventory
 * - Edit template contents (opens editor)
 * - Apply template to player (with player selector)
 * - Delete templates (with confirmation)
 * - Show template metadata (created date, items count)
 * - Pagination
 */
class TemplateManagerGUI(
    plugin: PluginContext,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-title"),
    54
) {

    private val itemsPerPage = 36
    private val templates: List<InventoryTemplate>

    init {
        templates = plugin.serviceManager.templateService.getAllTemplates()
            .sortedBy { it.name.lowercase() }
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom two rows with filler
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (templates.isEmpty()) 0 else (templates.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                MainMenuGUI(plugin).open(player)
            }
            .build()
        )

        // Create template button
        setItem(46, GUIItemBuilder()
            .material(Material.EMERALD)
            .name(messages.get("gui-templates-create-template"))
            .lore(messages.lines("gui-templates-create-template-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                CreateTemplateGUI(plugin).open(player)
            }
            .build()
        )

        // Refresh button
        setItem(47, GUIItemBuilder()
            .material(Material.SUNFLOWER)
            .name(messages.get("gui-templates-refresh"))
            .lore(messages.lines("gui-templates-refresh-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    offThread { plugin.serviceManager.templateService.reload() }
                    TemplateManagerGUI(plugin, page).open(player)
                }
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-previous-page"))
                .lore(messages.lines("gui-templates-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    TemplateManagerGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-templates-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-templates-page-lore", "count" to templates.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-next-page"))
                .lore(messages.lines("gui-templates-previous-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    TemplateManagerGUI(plugin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate templates
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, templates.size)

        for (i in startIndex until endIndex) {
            val template = templates[i]
            val slot = i - startIndex

            setItem(slot, createTemplateItem(template))
        }
    }

    private fun createTemplateItem(template: InventoryTemplate): GUIItem {
        val itemCount = template.inventory.mainInventory.size +
                template.inventory.armorInventory.size +
                (if (template.inventory.offhand != null) 1 else 0)

        val createdBy = template.createdBy?.let {
            Bukkit.getOfflinePlayer(it).name ?: messages.getRaw("gui-templates-unknown")
        } ?: messages.getRaw("gui-templates-system")

        val createdDate = dateTime(template.createdAt)

        return GUIItemBuilder()
            .material(Material.CHEST)
            .name(template.getEffectiveDisplayName(), NamedTextColor.GOLD)
            .apply {
                // The ID (what commands take) only when the shown name is not already it.
                val head = mutableListOf<Component>()
                if (template.getEffectiveDisplayName() != template.name) {
                    head += messages.lines("gui-templates-entry-id", "template" to template.name)
                }
                template.description?.let { head += Component.text(it) }
                lore(head)
                // A blank line between that and the details, none under the name alone.
                if (head.isNotEmpty()) lore(Component.empty())
            }
            .lore(messages.lines("gui-templates-entry-lore", "items" to itemCount.toString(), "date" to createdDate, "by" to createdBy))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (event.isRightClick) {
                    TemplateActionsGUI(plugin, template).open(player)
                } else {
                    TemplateEditorGUI(plugin, template).open(player)
                }
            }
            .build()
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
 * GUI for creating a new template from the player's current inventory.
 */
class CreateTemplateGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-create-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Info
        setItem(1, 4, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-templates-create-new-template"))
            .lore(messages.lines("gui-templates-create-new-template-lore"))
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-to-manager-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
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
 * GUI for template quick actions (apply, delete, etc.).
 */
class TemplateActionsGUI(
    plugin: PluginContext,
    private val template: InventoryTemplate
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-template-title", "template" to template.name),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Template info
        setItem(1, 1, GUIItemBuilder()
            .material(Material.CHEST)
            .name(template.getEffectiveDisplayName(), NamedTextColor.GOLD)
            .apply {
                template.description?.let { lore(it) }
            }
            .build()
        )

        // Apply to player button
        setItem(1, 3, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-templates-apply-to-player"))
            .lore(messages.lines("gui-templates-apply-to-player-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplatePlayerSelectorGUI(plugin, template).open(player)
            }
            .build()
        )

        // Edit template button
        setItem(1, 5, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-templates-edit-template"))
            .lore(messages.lines("gui-templates-edit-template-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateEditorGUI(plugin, template).open(player)
            }
            .build()
        )

        // Delete template button
        setItem(1, 7, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-templates-delete-template"))
            .lore(messages.lines("gui-templates-delete-template-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateDeleteConfirmGUI(plugin, template).open(player)
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-to-manager-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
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
 * GUI for selecting a player to apply a template to.
 */
class TemplatePlayerSelectorGUI(
    plugin: PluginContext,
    private val template: InventoryTemplate,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-select-player-title", "template" to template.name),
    54
) {

    private val itemsPerPage = 45
    private val players = Bukkit.getOnlinePlayers().sortedBy { it.name }

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom row with filler
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (players.isEmpty()) 0 else (players.size - 1) / itemsPerPage

        // Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-to-actions-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateActionsGUI(plugin, template).open(player)
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-previous-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    TemplatePlayerSelectorGUI(plugin, template, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-templates-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-templates-players-page-lore", "count" to players.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-next-page"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    TemplatePlayerSelectorGUI(plugin, template, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Populate players
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, players.size)

        for (i in startIndex until endIndex) {
            val targetPlayer = players[i]
            val slot = i - startIndex

            setItem(slot, createPlayerItem(targetPlayer))
        }
    }

    private fun createPlayerItem(targetPlayer: Player): GUIItem {
        val item = ItemStack(Material.PLAYER_HEAD)
        val meta = item.itemMeta as org.bukkit.inventory.meta.SkullMeta
        meta.hideDefaultTooltip()
        meta.owningPlayer = targetPlayer

        meta.displayName(
            Component.text(targetPlayer.name)
                .color(NamedTextColor.GREEN)
                .decoration(TextDecoration.ITALIC, false)
        )

        meta.lore(loreOf("gui-templates-click-to-apply"))

        item.itemMeta = meta

        return GUIItem(item) { event ->
            val player = event.whoClicked as Player
            TemplateApplyConfirmGUI(plugin, template, targetPlayer).open(player)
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
 * GUI for confirming template application to a player.
 */
class TemplateApplyConfirmGUI(
    plugin: PluginContext,
    private val template: InventoryTemplate,
    private val targetPlayer: Player
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-confirm-apply-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler())

        // Warning info
        setItem(1, 4, GUIItemBuilder()
            .material(Material.NETHER_STAR)
            .name(messages.get("gui-templates-apply-template"))
            .lore(messages.lines("gui-templates-apply-template-lore", "template" to template.name.toString(), "player" to targetPlayer.name.toString()))
            .build()
        )

        // Confirm button
        setItem(1, 2, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-templates-confirm"))
            .lore(messages.lines("gui-templates-confirm-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                player.closeInventory()

                // The target's group is read, and the template applied, on the target's thread.
                plugin.scope.launch(plugin.dispatcherFor(targetPlayer)) {
                    if (!targetPlayer.isOnline) return@launch
                    val group = plugin.serviceManager.groupService.getGroupForPlayer(targetPlayer)
                    plugin.serviceManager.templateService.applyTemplate(
                        targetPlayer,
                        template,
                        group.toApiModel(),
                        sh.pcx.ashlar.inventories.internal.model.TemplateApplyTrigger.MANUAL,
                        true,
                        by = player
                    )
                    withContext(plugin.dispatcherFor(player)) {
                        messages.sendRaw(player, "gui-templates-applied", "template" to template.name, "player" to targetPlayer.name)
                    }
                }
            }
            .build()
        )

        // Cancel button
        setItem(1, 6, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-templates-cancel"))
            .lore(messages.lines("gui-templates-cancel-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplatePlayerSelectorGUI(plugin, template).open(player)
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
 * GUI for confirming template deletion.
 */
class TemplateDeleteConfirmGUI(
    plugin: PluginContext,
    private val template: InventoryTemplate
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-delete-title"),
    27
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        fillBorder(GUIComponents.filler(Material.RED_STAINED_GLASS_PANE))

        // Warning info
        setItem(1, 4, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-templates-delete-confirm"))
            .lore(messages.lines("gui-templates-delete-confirm-lore", "template" to template.name.toString()))
            .build()
        )

        // Confirm button
        setItem(1, 2, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-templates-confirm-delete"))
            .lore(messages.lines("gui-templates-confirm-delete-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player

                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    offThread { plugin.serviceManager.templateService.deleteTemplate(template.name) }
                    messages.sendRaw(player, "gui-templates-deleted", "template" to template.name)
                    TemplateManagerGUI(plugin).open(player)
                }
            }
            .build()
        )

        // Cancel button
        setItem(1, 6, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-templates-cancel"))
            .lore(messages.lines("gui-templates-cancel-delete-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateActionsGUI(plugin, template).open(player)
            }
            .build()
        )
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler(Material.RED_STAINED_GLASS_PANE)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}

/**
 * GUI for viewing/editing template contents.
 */
class TemplateEditorGUI(
    plugin: PluginContext,
    private val template: InventoryTemplate
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-templates-template-title", "template" to template.name),
    54
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        // Display template inventory contents (read-only view)
        val data = template.inventory

        // Main inventory (slots 0-35)
        for (i in 0..35) {
            val item = data.mainInventory[i] ?: ItemStack(Material.AIR)
            if (item.type != Material.AIR) {
                setItem(i, GUIItem(item.clone()))
            }
        }

        // Armor slots (slots 36-39)
        val armorSlots = listOf(39, 38, 37, 36)
        for ((index, armorSlot) in armorSlots.withIndex()) {
            val item = data.armorInventory[3 - index] ?: ItemStack(Material.AIR)
            if (item.type != Material.AIR) {
                setItem(armorSlot, GUIItem(item.clone()))
            } else {
                val placeholder = createArmorPlaceholder(index)
                setItem(armorSlot, placeholder)
            }
        }

        // Offhand (slot 40)
        val offhandItem = data.offhand ?: ItemStack(Material.AIR)
        if (offhandItem.type != Material.AIR) {
            setItem(40, GUIItem(offhandItem.clone()))
        } else {
            setItem(40, createArmorPlaceholder(4))
        }

        // Info panel (bottom row)
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Stats info
        setItem(45, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-templates-experience"))
            .lore(messages.lines("gui-templates-experience-lore", "level" to data.level.toString(), "progress" to String.format("%.1f", data.experience * 100)))
            .build()
        )

        setItem(46, GUIItemBuilder()
            .material(Material.GOLDEN_APPLE)
            .name(messages.get("gui-templates-health-food"))
            .lore(messages.lines("gui-templates-health-food-lore", "health" to String.format("%.1f", data.health), "food" to data.foodLevel.toString(), "saturation" to String.format("%.1f", data.saturation)))
            .build()
        )

        // Effects info
        setItem(47, GUIItemBuilder()
            .material(Material.POTION)
            .name(messages.get("gui-templates-potion-effects"))
            .apply {
                if (data.potionEffects.isEmpty()) {
                    lore(messages.lines("gui-templates-no-effects"))
                } else {
                    data.potionEffects.take(5).forEach { effect ->
                        lore(messages.lines("gui-templates-effect", "level" to (effect.amplifier + 1).toString())
                            .map { Labels.withName(it, "{effect}", Labels.effectName(effect.type)) })
                    }
                    if (data.potionEffects.size > 5) {
                        lore(messages.lines("gui-templates-more", "count" to (data.potionEffects.size - 5).toString()))
                    }
                }
            }
            .build()
        )

        // Back button
        setItem(49, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-to-manager-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )
    }

    private fun createArmorPlaceholder(index: Int): GUIItem {
        val (name, material) = when (index) {
            0 -> nameOf("gui-empty-helmet") to Material.LEATHER_HELMET
            1 -> nameOf("gui-empty-chestplate") to Material.LEATHER_CHESTPLATE
            2 -> nameOf("gui-empty-leggings") to Material.LEATHER_LEGGINGS
            3 -> nameOf("gui-empty-boots") to Material.LEATHER_BOOTS
            4 -> nameOf("gui-empty-offhand") to Material.SHIELD
            else -> nameOf("gui-empty-unknown") to Material.BARRIER
        }

        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(name)
        item.itemMeta = meta
        return GUIItem(item)
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
        for (i in 0 until size) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }
}
