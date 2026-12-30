package sh.pcx.ashlar.inventories.internal.gui.menu

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.reportClaim
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import java.util.UUID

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
    if (isAdmin) Words.of("gui-vault-title-admin", "player" to targetName) else Words.of("gui-vault-title"),
    54
) {

    override val emptySlots = Material.LIGHT_GRAY_STAINED_GLASS_PANE

    private val itemsPerPage = 36
    private var confiscatedItems: List<ConfiscatedItem> = emptyList()

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        // What a killed server left half done is finished first: the menu shows only what is really there.
        plugin.plugin.server.getPlayer(targetUuid)?.let { plugin.serviceManager.restrictionService.settleConfiscations(it) }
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
                .onClick { claim(it.player, null) }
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
                    val player = event.player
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
                    val player = event.player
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
                event.close()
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

        var notes = messages.lines("gui-vault-item-info", "reason" to reasonText(confiscatedItem.reason), "group" to confiscatedItem.groupName)
        confiscatedItem.worldName?.let { notes = notes.below(messages.lines("gui-vault-item-world", "world" to it)) }
        notes = notes.below(messages.lines("gui-vault-item-date", "date" to dateTime(confiscatedItem.confiscatedAt)))
        if (isAdmin) notes = notes.below(messages.lines("gui-vault-item-delete"))

        return GUIItem(displayItem, notes) { event ->
            if (event.isRightClick && isAdmin) delete(event.player, confiscatedItem) else claim(event.player, confiscatedItem.id)
        }
    }

    private fun delete(player: Player, item: ConfiscatedItem) = launchFor(player) {
        offThread { plugin.serviceManager.restrictionService.deleteConfiscatedItem(item.id) }
        messages.sendRaw(player, "gui-vault-deleted")
        ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, page).open(player)
    }

    /** Claims item [id], or everything when null, for the vault's owner. */
    private fun claim(player: Player, id: Long?) {
        if (!isAdmin && player.uniqueId != targetUuid) {
            messages.sendRaw(player, "gui-vault-own-only")
            return
        }
        val owner = if (isAdmin) plugin.plugin.server.getPlayer(targetUuid) else player
        if (owner == null) {
            messages.sendRaw(player, "gui-vault-target-offline")
            return
        }
        launchFor(player) {
            val claim = plugin.serviceManager.restrictionService.claimConfiscated(owner, id)
            reportClaim(plugin.serviceManager.messageService, player, owner, claim)
            ConfiscationVaultGUI(plugin, targetUuid, targetName, isAdmin, if (id == null) 0 else page).open(player)
        }
    }

    /**
     * The reason a confiscation was stored with, in the configured language: an item taken for a
     * restriction ("Restricted item: <pattern>", how the record is stored) by its message.
     */
    private fun reasonText(reason: String?): Words {
        val pattern = reason?.removePrefix(RESTRICTED_REASON)?.takeIf { it != reason }
            ?: return reason?.let(Words::plain) ?: messages.get("error-unknown")
        // The item shows its own name: an exact material pattern ("ENDER_PEARL") says nothing more,
        // and a material's code name is not for players. A wildcard or enchantment pattern is shown.
        val exact = Material.matchMaterial(pattern)?.name == pattern
        return if (exact) messages.get("gui-vault-reason-restricted-item") else messages.get("gui-vault-reason-restricted", "pattern" to pattern)
    }

    private companion object {
        /** How [sh.pcx.ashlar.inventories.internal.service.RestrictionService] stores a restriction's reason. */
        const val RESTRICTED_REASON = "Restricted item: "
    }
}
