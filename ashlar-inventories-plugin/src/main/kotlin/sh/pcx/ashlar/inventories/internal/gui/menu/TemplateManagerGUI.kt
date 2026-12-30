package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.InventoryTemplate
import sh.pcx.ashlar.inventories.internal.model.TemplateApplyTrigger
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    Words.of("gui-templates-title"),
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
                val player = event.player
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
                val player = event.player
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
                val player = event.player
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
                .lore(messages.lines("gui-templates-previous-page-lore", "page" to page))
                .onClick { event ->
                    val player = event.player
                    TemplateManagerGUI(plugin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-templates-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-templates-page-lore", "count" to templates.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-next-page"))
                .lore(messages.lines("gui-templates-previous-page-lore", "page" to (page + 2)))
                .onClick { event ->
                    val player = event.player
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
                event.close()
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
            Bukkit.getOfflinePlayer(it).name?.let(Words::plain) ?: messages.getRaw("gui-templates-unknown")
        } ?: messages.getRaw("gui-templates-system")

        val createdDate = dateTime(template.createdAt)

        return GUIItemBuilder()
            .material(Material.CHEST)
            .name(template.getEffectiveDisplayName(), Shade.GOLD)
            .apply {
                // The ID (what commands take) only when the shown name is not already it.
                val head = mutableListOf<Words>()
                if (template.getEffectiveDisplayName() != template.name) {
                    head += messages.lines("gui-templates-entry-id", "template" to template.name)
                }
                template.description?.let { head += Words.plain(it) }
                lore(*head.toTypedArray())
                // A blank line between that and the details, none under the name alone.
                if (head.isNotEmpty()) lore(Words.none)
            }
            .lore(messages.lines("gui-templates-entry-lore", "items" to itemCount, "date" to createdDate, "by" to createdBy))
            .onClick { event ->
                val player = event.player
                if (event.isRightClick) {
                    TemplateActionsGUI(plugin, template).open(player)
                } else {
                    TemplateEditorGUI(plugin, template).open(player)
                }
            }
            .build()
    }
}

/**
 * GUI for creating a new template from the player's current inventory.
 */
class CreateTemplateGUI(
    plugin: PluginContext
) : AbstractGUI(
    plugin,
    Words.of("gui-templates-create-title"),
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
                val player = event.player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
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
    Words.of("gui-templates-template-title", "template" to template.name),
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
            .name(template.getEffectiveDisplayName(), Shade.GOLD)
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
                val player = event.player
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
                val player = event.player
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
                val player = event.player
                confirmDelete(player)
            }
            .build()
        )

        // Back button
        setItem(2, 0, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-templates-back"))
            .lore(messages.lines("gui-templates-back-to-manager-lore"))
            .onClick { event ->
                val player = event.player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(2, 8, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun confirmDelete(player: Player) = confirm(
        player, "template-delete", messages.get("gui-templates-delete-title"),
        messages.lines("gui-templates-delete-confirm-lore", "template" to template.name), messages.get("gui-templates-confirm-delete"),
        no = { TemplateActionsGUI(plugin, template).open(player) }
    ) {
        launchFor(player) {
            offThread { plugin.serviceManager.templateService.deleteTemplate(template.name) }
            messages.sendRaw(player, "gui-templates-deleted", "template" to template.name)
            TemplateManagerGUI(plugin).open(player)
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
    Words.of("gui-templates-select-player-title", "template" to template.name),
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
                val player = event.player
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
                    val player = event.player
                    TemplatePlayerSelectorGUI(plugin, template, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-templates-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-templates-players-page-lore", "count" to players.size))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-templates-next-page"))
                .onClick { event ->
                    val player = event.player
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
                event.close()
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
        return GUIItemBuilder()
            .head(targetPlayer.uniqueId)
            .name(targetPlayer.name, Shade.GREEN)
            .lore(messages.lines("gui-templates-click-to-apply"))
            .build().onClick { event ->
            val player = event.player
            confirmApply(player, targetPlayer)
        }
    }

    private fun confirmApply(player: Player, target: Player) = confirm(
        player, "template-apply", messages.get("gui-templates-confirm-apply-title"),
        messages.lines("gui-templates-apply-template-lore", "template" to template.name, "player" to target.name),
        no = { TemplatePlayerSelectorGUI(plugin, template, page).open(player) }
    ) {
        // The target's group is read, and the template applied, on the target's thread.
        plugin.scope.launch(plugin.dispatcherFor(target)) {
            if (!target.isOnline) return@launch
            val group = plugin.serviceManager.groupService.getGroupForPlayer(target)
            plugin.serviceManager.templateService.applyTemplate(
                target, template, group.toApiModel(), TemplateApplyTrigger.MANUAL, true, by = player
            )
            withContext(plugin.dispatcherFor(player)) {
                messages.sendRaw(player, "gui-templates-applied", "template" to template.name, "player" to target.name)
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
    Words.of("gui-templates-template-title", "template" to template.name),
    54
) {

    init {
        setupItems()
    }

    private fun setupItems() {
        // Display template inventory contents (read-only view)
        val data = template.inventory

        setStoredItems(data)

        // Info panel (bottom row)
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        // Stats info
        setItem(45, GUIItemBuilder()
            .material(Material.EXPERIENCE_BOTTLE)
            .name(messages.get("gui-templates-experience"))
            .lore(messages.lines("gui-templates-experience-lore", "level" to data.level, "progress" to String.format("%.1f", data.experience * 100)))
            .build()
        )

        setItem(46, GUIItemBuilder()
            .material(Material.GOLDEN_APPLE)
            .name(messages.get("gui-templates-health-food"))
            .lore(messages.lines("gui-templates-health-food-lore", "health" to String.format("%.1f", data.health), "food" to data.foodLevel, "saturation" to String.format("%.1f", data.saturation)))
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
                        lore(messages.lines("gui-templates-effect", "level" to (effect.amplifier + 1), "effect" to Words.effect(effect.type)))
                    }
                    if (data.potionEffects.size > 5) {
                        lore(messages.lines("gui-templates-more", "count" to (data.potionEffects.size - 5)))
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
                val player = event.player
                TemplateManagerGUI(plugin).open(player)
            }
            .build()
        )

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-templates-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    override val emptySlots: Material? = Material.LIGHT_GRAY_STAINED_GLASS_PANE
}
