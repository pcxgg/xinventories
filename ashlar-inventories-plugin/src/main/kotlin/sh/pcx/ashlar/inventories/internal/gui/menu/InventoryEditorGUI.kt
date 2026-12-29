package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLoadEvent
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.hideDefaultTooltip
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.*
import sh.pcx.ashlar.inventories.internal.platform.displayName
import sh.pcx.ashlar.inventories.internal.platform.lore
import sh.pcx.ashlar.inventories.internal.platform.sendMessage

/**
 * GUI for editing a player's stored inventory.
 *
 * Slots 0-35 hold the stored main-inventory items themselves, so an admin moves them exactly as
 * in a chest: pick up, place, split, shift-click into their own inventory, drag from their own
 * inventory. Armor and offhand are displayed read-only. Because items really leave the editor when
 * taken out, the editor cannot be closed without persisting: every close saves, and if the target
 * is online in this group the saved inventory is applied to them immediately. That is what keeps
 * "take an item out" from becoming "duplicate an item".
 */
class InventoryEditorGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val groupName: String,
    private val gameMode: GameMode = GameMode.SURVIVAL
) : AbstractGUI(
    plugin,
    plugin.serviceManager.messageService.get("gui-editor-title", "player" to targetName),
    54
) {

    // Stored data the editor was opened with; armor, offhand, ender chest and stats are kept from it.
    private var originalData: PlayerData? = null

    // The stored record exists but could not be read: nothing may be edited or saved over it.
    private var unreadable: LoadResult.Failed? = null

    // Set by the GUI manager once a vanilla click/drag changed an editable slot.
    private var hasUnsavedChanges = false

    // Guards against the close hook and an explicit Save both persisting the same edit.
    private var saving = false

    // Editable slots (main inventory: 0-35)
    private val editableSlots = (0..35).toSet()

    // Read before the menu opens, without blocking the server thread (see openAfterLoading).
    override fun open(player: Player) = openAfterLoading(player) {
        // A staff view of someone's inventory (logged with audit.log-views)
        if (player.uniqueId != targetUUID) plugin.serviceManager.auditService?.logAdminView(player, targetUUID, targetName, groupName)
        loadData()
        setupItems()
    }

    private suspend fun loadData() {
        val result = offThread {
            plugin.serviceManager.storageService.loadPlayerDataResult(targetUUID, groupName, gameMode)
        }
        originalData = result.dataOrNull
        unreadable = result as? LoadResult.Failed
    }

    override fun editableSlots(): Set<Int> = if (originalData != null) editableSlots else emptySet()

    override fun onEditableSlotsChanged(player: Player) {
        hasUnsavedChanges = true
        refreshControls()
    }

    private fun setupItems() {
        val data = originalData

        if (data == null) {
            // No data, or data that cannot be read - show error
            val failed = unreadable
            setItem(22, if (failed != null) {
                GUIItemBuilder()
                    .material(Material.BARRIER)
                    .name(messages.get("gui-editor-unreadable-data"))
                    .lore(messages.lines("gui-editor-unreadable-data-lore"))
                    .build()
            } else {
                GUIItemBuilder()
                    .material(Material.BARRIER)
                    .name(messages.get("gui-editor-no-data"))
                    .lore(messages.lines("gui-editor-no-data-lore"))
                    .build()
            })

            setItem(49, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-editor-back"))
                .lore(messages.lines("gui-editor-back-lore"))
                .onClick { event ->
                    val player = event.whoClicked as Player
                    PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
                }
                .build()
            )
            return
        }

        // Main inventory contents: the real items, no wrapper, empty slots left empty so vanilla
        // can place into them.
        for (i in 0..35) {
            val item = data.mainInventory[i]
            if (item != null && item.type != Material.AIR) {
                setItem(i, GUIItem(item.clone()))
            }
        }

        // Armor slots (display only in this view - slots 36-39)
        val armorSlots = listOf(39, 38, 37, 36) // Helmet, chest, legs, boots
        for ((index, armorSlot) in armorSlots.withIndex()) {
            val item = data.armorInventory[3 - index]
            if (item != null && item.type != Material.AIR) {
                setItem(armorSlot, GUIItem(readOnlyCopy(item)))
            } else {
                val placeholder = when (index) {
                    0 -> createArmorPlaceholder(nameOf("gui-editor-view-only-helmet"), Material.LEATHER_HELMET)
                    1 -> createArmorPlaceholder(nameOf("gui-editor-view-only-chestplate"), Material.LEATHER_CHESTPLATE)
                    2 -> createArmorPlaceholder(nameOf("gui-editor-view-only-leggings"), Material.LEATHER_LEGGINGS)
                    3 -> createArmorPlaceholder(nameOf("gui-editor-view-only-boots"), Material.LEATHER_BOOTS)
                    else -> GUIComponents.filler()
                }
                setItem(armorSlot, placeholder)
            }
        }

        // Offhand (slot 40)
        val offhandItem = data.offhand
        if (offhandItem != null && offhandItem.type != Material.AIR) {
            setItem(40, GUIItem(readOnlyCopy(offhandItem)))
        } else {
            setItem(40, createArmorPlaceholder(nameOf("gui-editor-view-only-offhand"), Material.SHIELD))
        }

        // Control panel (bottom row)
        setupControlPanel()
    }

    private fun setupControlPanel() {
        // Fill bottom row with different color to indicate controls
        for (i in 45..53) {
            setItem(i, GUIComponents.filler())
        }

        val target = Bukkit.getPlayer(targetUUID)
        val targetLive = target != null && isTargetInThisGroup(target)

        // Save button
        setItem(45, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-editor-save-changes"))
            .lore(messages.lines("gui-editor-save-changes-lore"))
            .lore(messages.lines(if (hasUnsavedChanges) "gui-editor-unsaved" else "gui-editor-nothing-to-save"))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (!hasUnsavedChanges) {
                    messages.sendRaw(player, "gui-editor-no-changes-chat")
                } else {
                    saveChanges(player, thenClose = false)
                }
            }
            .build()
        )

        // Back button
        setItem(46, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-editor-back-2"))
            .lore(messages.lines("gui-editor-back-2-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                // Navigating away closes this inventory, and the close hook saves.
                PlayerDetailGUI(plugin, targetUUID, targetName).open(player)
            }
            .build()
        )

        // Clear inventory button
        setItem(47, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-editor-clear-inventory"))
            .lore(messages.lines("gui-editor-clear-inventory-lore"))
            .onClick { event ->
                val player = event.whoClicked as Player
                if (event.click == ClickType.SHIFT_LEFT || event.click == ClickType.SHIFT_RIGHT) {
                    clearEditableSlots()
                    hasUnsavedChanges = true
                    refreshControls()
                    messages.sendRaw(player, "gui-editor-cleared")
                } else {
                    messages.sendRaw(player, "gui-editor-clear-confirm")
                }
            }
            .build()
        )

        // Unsaved changes indicator
        val indicatorMaterial = if (hasUnsavedChanges) Material.YELLOW_WOOL else Material.GREEN_WOOL
        setItem(49, GUIItemBuilder()
            .material(indicatorMaterial)
            .name(messages.get(if (hasUnsavedChanges) "gui-editor-unsaved-changes" else "gui-editor-no-changes"))
            .lore(messages.lines(if (hasUnsavedChanges) "gui-editor-unsaved-changes-lore" else "gui-editor-no-changes-lore"))
            .build()
        )

        // Instructions
        val builder = GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-editor-instructions"))
            .lore(messages.lines("gui-editor-instructions-lore"))
        if (targetLive) {
            builder.lore(messages.lines("gui-editor-instructions-online", "player" to targetName))
        }
        setItem(51, builder.build())

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-editor-close"))
            .lore(messages.lines("gui-editor-close-lore"))
            .onClick { event ->
                (event.whoClicked as Player).closeInventory()
            }
            .build()
        )
    }

    /** Re-renders the control row only; the editable slots are owned by the live inventory. */
    private fun refreshControls() {
        for (slot in 45..53) items.remove(slot)
        setupControlPanel()
        val inv = inventory ?: return
        for (slot in 45..53) {
            inv.setItem(slot, items[slot]?.itemStack)
        }
    }

    private fun readOnlyCopy(item: ItemStack): ItemStack {
        val copy = item.clone()
        val meta = copy.itemMeta ?: return copy
        val lore = meta.lore()?.toMutableList() ?: mutableListOf()
        // A blank line only to set "View only" apart from lore the item has.
        if (lore.isNotEmpty()) lore.add(Component.empty())
        lore += loreOf("gui-editor-view-only")
        meta.lore(lore)
        copy.itemMeta = meta
        return copy
    }

    private fun createArmorPlaceholder(name: Component, material: Material): GUIItem {
        val item = ItemStack(material)
        val meta = item.itemMeta!!.hideDefaultTooltip()
        meta.displayName(name)
        meta.lore(loreOf("gui-editor-armor-not-editable"))
        item.itemMeta = meta
        return GUIItem(item)
    }

    private fun clearEditableSlots() {
        val inv = inventory ?: return
        for (slot in editableSlots) {
            inv.setItem(slot, null)
        }
    }

    /** Main-thread snapshot of what is currently in the editable slots. */
    private fun snapshotEditableSlots(): Map<Int, ItemStack> {
        val inv = inventory ?: return emptyMap()
        val result = mutableMapOf<Int, ItemStack>()
        for (slot in editableSlots) {
            val item = inv.getItem(slot)
            if (item != null && item.type != Material.AIR) {
                result[slot] = item.clone()
            }
        }
        return result
    }

    private fun isTargetInThisGroup(target: Player): Boolean {
        val currentGroup = plugin.serviceManager.inventoryService.getCurrentGroup(target)
            ?: plugin.serviceManager.groupService.getGroupForWorld(target.world).name
        if (!currentGroup.equals(groupName, ignoreCase = true)) return false
        // When gamemodes are not separated the stored gamemode is the default one, so only
        // compare it when the editor was opened for a specific non-default gamemode.
        return !plugin.configManager.mainConfig.features.separateGamemodeInventories || target.gameMode == gameMode
    }

    private fun saveChanges(player: Player, thenClose: Boolean) {
        val original = originalData ?: return
        if (saving) return
        saving = true

        val edited = snapshotEditableSlots()
        hasUnsavedChanges = false

        plugin.scope.launch(plugin.storageDispatcher) {
            try {
                // Build updated player data
                val updatedData = PlayerData(
                    uuid = targetUUID,
                    playerName = targetName,
                    group = groupName,
                    gameMode = gameMode
                )

                edited.forEach { (slot, item) -> updatedData.mainInventory[slot] = item }

                // Copy armor (unchanged)
                original.armorInventory.forEach { (slot, item) ->
                    updatedData.armorInventory[slot] = item.clone()
                }

                // Copy offhand (unchanged)
                updatedData.offhand = original.offhand?.clone()

                // Copy ender chest (unchanged)
                original.enderChest.forEach { (slot, item) ->
                    updatedData.enderChest[slot] = item.clone()
                }

                // Copy other state
                updatedData.health = original.health
                updatedData.maxHealth = original.maxHealth
                updatedData.foodLevel = original.foodLevel
                updatedData.saturation = original.saturation
                updatedData.exhaustion = original.exhaustion
                updatedData.experience = original.experience
                updatedData.level = original.level
                updatedData.totalExperience = original.totalExperience
                updatedData.potionEffects.addAll(original.potionEffects)
                // Everything else the record holds, so an edit of the items does not drop it
                updatedData.isFlying = original.isFlying
                updatedData.allowFlight = original.allowFlight
                updatedData.displayName = original.displayName
                updatedData.fallDistance = original.fallDistance
                updatedData.fireTicks = original.fireTicks
                updatedData.maximumAir = original.maximumAir
                updatedData.remainingAir = original.remainingAir
                updatedData.combined = original.combined
                updatedData.version = original.version
                updatedData.extra.putAll(original.extra)
                updatedData.balances.putAll(original.balances)
                updatedData.statistics = original.statistics
                updatedData.advancements = original.advancements
                updatedData.recipes = original.recipes

                // Save to storage
                plugin.serviceManager.storageService.savePlayerData(updatedData)
                // A staff edit: more items on the player's return is no dupe.
                plugin.serviceManager.antiDupeService.forgetGroupItemCount(targetUUID, groupName)

                // Log to audit
                plugin.serviceManager.auditService?.logAdminEdit(
                    admin = player,
                    targetUuid = targetUUID,
                    targetName = targetName,
                    group = groupName,
                    details = "Edited inventory via GUI"
                )

                // An online target standing in this group would otherwise overwrite the edit with
                // their live inventory on the next save, so apply the edit to them now.
                val target = Bukkit.getPlayer(targetUUID)
                var applied = false
                if (target != null && target.isOnline && withContext(plugin.dispatcherFor(target)) { isTargetInThisGroup(target) }) {
                    val group = plugin.serviceManager.groupService.getGroup(groupName)
                        ?: plugin.serviceManager.groupService.getGroupForWorld(target.world)
                    plugin.serviceManager.inventoryService.loadInventory(
                        target,
                        group.toApiModel(),
                        InventoryLoadEvent.LoadReason.COMMAND
                    )
                    applied = true
                }

                withContext(plugin.dispatcherFor(player)) {
                    originalData = updatedData
                    if (applied) {
                        messages.sendRaw(player, "gui-editor-saved-applied", "player" to targetName)
                    } else {
                        messages.sendRaw(player, "gui-editor-saved")
                    }
                    if (!thenClose) refreshControls()
                }
            } catch (e: Exception) {
                Logging.error("Failed to save inventory changes for $targetName", e)
                withContext(plugin.dispatcherFor(player)) {
                    hasUnsavedChanges = true
                    messages.sendRaw(player, "gui-editor-save-failed", "error" to messages.describe(player, e))
                }
            } finally {
                saving = false
            }
        }
    }

    override fun onClose(event: InventoryCloseEvent) {
        val player = event.player as? Player ?: return
        if (hasUnsavedChanges) {
            saveChanges(player, thenClose = true)
        }
    }

    override fun fillEmptySlots(inventory: Inventory) {
        // Don't fill editable slots - vanilla needs them empty to place into.
        // Only fill non-inventory areas
        val fillerSlots = (41..44).toList()
        val filler = GUIComponents.filler(Material.GRAY_STAINED_GLASS_PANE)

        for (slot in fillerSlots) {
            if (!items.containsKey(slot)) {
                items[slot] = filler
                inventory.setItem(slot, filler.itemStack)
            }
        }
    }
}

/**
 * A simple confirmation dialog GUI.
 */
class ConfirmationGUI(
    plugin: PluginContext,
    title: Component,
    private val line1: Component,
    private val line2: Component,
    private val onConfirm: () -> Unit,
    private val onCancel: () -> Unit
) : AbstractGUI(plugin, title, 27) {

    init {
        setupItems()
    }

    private fun setupItems() {
        // Fill with gray glass
        fillBorder(GUIComponents.filler())

        // Info
        setItem(13, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-confirm-required"))
            .lore(listOf(line1, line2))
            .build()
        )

        // Confirm button
        setItem(11, GUIItemBuilder()
            .material(Material.LIME_WOOL)
            .name(messages.get("gui-confirm"))
            .lore(messages.lines("gui-confirm-click"))
            .onClick { event ->
                event.whoClicked.closeInventory()
                onConfirm()
            }
            .build()
        )

        // Cancel button
        setItem(15, GUIItemBuilder()
            .material(Material.RED_WOOL)
            .name(messages.get("gui-cancel"))
            .lore(messages.lines("gui-cancel-click"))
            .onClick { event ->
                event.whoClicked.closeInventory()
                onCancel()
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
