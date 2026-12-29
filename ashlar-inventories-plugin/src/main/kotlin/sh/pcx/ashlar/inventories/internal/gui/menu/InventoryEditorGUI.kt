package sh.pcx.ashlar.inventories.internal.gui.menu

import kotlinx.coroutines.withTimeoutOrNull
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.EditorTarget
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.gui.MenuPart
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID

/** Opens the editor of a player's inventory in a group (see [sh.pcx.ashlar.inventories.internal.gui.EditorSession]). */
class InventoryEditorGUI(
    plugin: PluginContext,
    private val targetUUID: UUID,
    private val targetName: String,
    private val groupName: String,
    private val gameMode: GameMode = GameMode.SURVIVAL
) : MenuPart(plugin) {

    fun open(player: Player) = launchFor(player) {
        // Their editor before this one is saved first.
        plugin.guiManager.editors.of(player)?.let { before ->
            player.closeInventory()
            withTimeoutOrNull(SETTLE_MS) { before.done.await() }
        }
        // A staff view of someone's inventory (logged with audit.log-views)
        if (player.uniqueId != targetUUID) plugin.serviceManager.auditService?.logAdminView(player, targetUUID, targetName, groupName)
        val target = EditorTarget(plugin, targetUUID, targetName, groupName, gameMode)
        val result = try {
            target.read()
        } catch (e: IllegalStateException) {
            Logging.error("Failed to read $targetName's '$groupName' inventory for the editor", e)
            LoadResult.Failed(e)
        }
        if (!player.isOnline) return@launchFor
        when {
            result == null -> messages.sendRaw(player, "gui-editor-not-now", "player" to targetName)
            target.live && player.uniqueId == targetUUID -> messages.sendRaw(player, "gui-editor-own")
            result is LoadResult.Failed -> Notice(messages.get("gui-editor-unreadable-data"), messages.lines("gui-editor-unreadable-data-lore")).open(player)
            else -> {
                val data = result.dataOrNull ?: return@launchFor Notice(messages.get("gui-editor-no-data"), messages.lines("gui-editor-no-data-lore")).open(player)
                if (!plugin.guiManager.editors.open(player, target, data)) messages.sendRaw(player, "gui-editor-busy", "player" to targetName)
            }
        }
    }

    /** Why there is nothing to edit. */
    private inner class Notice(what: Words, why: Words) :
        AbstractGUI(this@InventoryEditorGUI.plugin, Words.of("gui-editor-title", "player" to targetName), 54) {
        override val emptySlots: Material? = null

        init {
            setItem(22, GUIItemBuilder(Material.BARRIER).name(what).lore(why).build())
            setItem(49, GUIItemBuilder(Material.ARROW)
                .name(messages.get("gui-editor-back"))
                .lore(messages.lines("gui-editor-back-lore"))
                .onClick { PlayerDetailGUI(plugin, targetUUID, targetName).open(it.player) }
                .build())
        }
    }

    private companion object {
        const val SETTLE_MS = 10_000L
    }
}
