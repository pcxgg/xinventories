package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for viewing and claiming confiscated items from the player vault.
 * Items end up here when they violate restrictions with MOVE_TO_VAULT action.
 */
class ConfiscationVaultGUI(
    plugin: PluginContext,
    private val targetUuid: UUID,
    private val targetName: String,
    private val isAdmin: Boolean = false,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    if (isAdmin) plugin.serviceManager.messageService.get("gui-vault-title-admin", "player" to targetName)
    else plugin.serviceManager.messageService.get("gui-vault-title"),
    54
) {

    private val itemsPerPage = 36
    private var confiscatedItems: List<ConfiscatedItem> = emptyList()

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        confiscatedItems = offThread {
            plugin.serviceManager.restrictionService.getConfiscatedItems(targetUuid)
        }
        setupItems()
    }

    private fun setupItems() {
        // Fill bottom two rows with filler
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (confiscatedItems.isEmpty()) 0 else (confiscatedItems.size - 1) / itemsPerPage

        // No back button: the vault opens from a command, there is nothing to go back to (Close is
        // on the right).

        // Claim all button
        if (confiscatedItems.isNotEmpty()) {
            setItem(46, GUIItemBuilder()
                .material(Material.HOPPER)
                .name(messages.get("gui-vault-claim-all-items"))
                .lore(messages.lines("gui-vault-claim-all-items-lore", "count" to confiscatedItems.size.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    if (!isAdmin && player.uniqueId != targetUuid) {
                        messages.sendRaw(player, "gui-vault-own-only")
                        return@onClick
                    }
                    val targetPlayer = if (isAdmin) plugin.plugin.server.getPlayer(targetUuid) else player
                    if (targetPlayer == null) {
                        messages.sendRaw(player, "gui-vault-target-offline")
                        return@onClick
                    }

                    plugin.scope.launch(plugin.dispatcherFor(player)) {
                        val claimed = offThread { plugin.serviceManager.restrictionService.claimAllConfiscatedItems(targetPlayer) }
                        withContext(plugin.dispatcherFor(player)) {
                            messages.sendRaw(player, "gui-vault-claimed-all", "count" to claimed.toString())
                            ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, 0).open(player)
                        }
                    }
                }
                .build()
            )
        }

        // Info
        setItem(47, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-vault-confiscated-items"))
            .lore(messages.lines("gui-vault-confiscated-items-lore"))
            .apply {
                if (isAdmin) {
                    lore(messages.lines("gui-vault-right-click-delete"))
                }
            }
            .build()
        )

        // Previous page button
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-vault-previous-page"))
                .lore(messages.lines("gui-vault-previous-page-lore", "page" to page.toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-vault-page", "page" to (page + 1).toString(), "pages" to (maxPage + 1).toString()))
            .lore(messages.lines("gui-vault-page-lore", "count" to confiscatedItems.size.toString()))
            .build()
        )

        // Next page button
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-vault-next-page"))
                .lore(messages.lines("gui-vault-next-page-lore", "page" to (page + 2).toString()))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-vault-close"))
            .onClick { event ->
                event.whoClicked.closeInventory()
            }
            .build()
        )

        // Nothing confiscated: say so instead of showing an empty grid.
        if (confiscatedItems.isEmpty()) {
            setItem(13, GUIItemBuilder()
                .material(Material.PAPER)
                .name(messages.get("gui-vault-empty"))
                .lore(messages.lines(if (isAdmin) "gui-vault-empty-admin-lore" else "gui-vault-empty-lore"))
                .build()
            )
        }

        // Populate confiscated items
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, confiscatedItems.size)

        for (i in startIndex until endIndex) {
            val confiscatedItem = confiscatedItems[i]
            val slot = i - startIndex
            setItem(slot, createConfiscatedItemDisplay(confiscatedItem))
        }
    }

    private fun createConfiscatedItemDisplay(confiscatedItem: ConfiscatedItem): GUIItem {
        // Try to create a display item from the stored data
        val displayItem = confiscatedItem.toItemStack()?.clone() ?: ItemStack(Material.BARRIER)

        val meta = displayItem.itemMeta!!
        val existingLore = meta.lore() ?: mutableListOf()
        val newLore = mutableListOf<Component>()

        // Add separator if there's existing lore
        if (existingLore.isNotEmpty()) {
            newLore.addAll(existingLore)
            newLore.add(Component.empty())
        }

        // Add confiscation info
        newLore += loreOf("gui-vault-item-info", "reason" to reasonText(confiscatedItem.reason), "group" to confiscatedItem.groupName)
        confiscatedItem.worldName?.let {
            newLore += loreOf("gui-vault-item-world", "world" to it)
        }
        newLore += loreOf("gui-vault-item-date", "date" to dateTime(confiscatedItem.confiscatedAt))
        if (isAdmin) {
            newLore += loreOf("gui-vault-item-delete")
        }

        meta.lore(newLore)
        displayItem.itemMeta = meta

        return GUIItem(displayItem) { event ->
            val player = event.whoClicked as Player

            if (event.isRightClick && isAdmin) {
                // Delete the item
                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    offThread { plugin.serviceManager.restrictionService.deleteConfiscatedItem(confiscatedItem.id) }
                    messages.sendRaw(player, "gui-vault-deleted")
                    ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, page).open(player)
                }
            } else {
                // Claim the item
                if (!isAdmin && player.uniqueId != targetUuid) {
                    messages.sendRaw(player, "gui-vault-own-only")
                    return@GUIItem
                }

                val targetPlayer = if (isAdmin) plugin.plugin.server.getPlayer(targetUuid) else player
                if (targetPlayer == null) {
                    messages.sendRaw(player, "gui-vault-target-offline")
                    return@GUIItem
                }

                plugin.scope.launch(plugin.dispatcherFor(player)) {
                    val claimed = offThread { plugin.serviceManager.restrictionService.claimConfiscatedItem(targetPlayer, confiscatedItem.id) }
                    withContext(plugin.dispatcherFor(player)) {
                        if (claimed != null) {
                            messages.sendRaw(player, "gui-vault-claimed", "item" to claimed.itemType, "amount" to claimed.amount.toString())
                        } else {
                            messages.sendRaw(player, "gui-vault-claim-failed")
                        }
                        ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, page).open(player)
                    }
                }
            }
        }
    }

    /**
     * The reason a confiscation was stored with, in the configured language: an item taken for a
     * restriction ("Restricted item: <pattern>", how the record is stored) by its message.
     */
    private fun reasonText(reason: String?): String {
        val pattern = reason?.removePrefix(RESTRICTED_REASON)?.takeIf { it != reason }
            ?: return reason ?: messages.getRaw("error-unknown")
        // The item shows its own name: an exact material pattern ("ENDER_PEARL") says nothing more,
        // and a material's code name is not for players. A wildcard or enchantment pattern is shown.
        val exact = Material.matchMaterial(pattern)?.name == pattern
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
            .serialize(if (exact) messages.get("gui-vault-reason-restricted-item") else messages.get("gui-vault-reason-restricted", "pattern" to pattern))
    }

    override fun fillEmptySlots(inventory: Inventory) {
        val filler = GUIComponents.filler(Material.LIGHT_GRAY_STAINED_GLASS_PANE)
        for (i in 0 until 36) {
            if (!items.containsKey(i)) {
                items[i] = filler
                inventory.setItem(i, filler.itemStack)
            }
        }
    }

    private companion object {
        /** How [sh.pcx.ashlar.inventories.internal.service.RestrictionService] stores a restriction's reason. */
        const val RESTRICTED_REASON = "Restricted item: "
    }
}
