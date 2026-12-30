package sh.pcx.ashlar.inventories.internal.gui.menu

import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService

/**
 * Everything a player can do with their own inventories (`/ashinv mine`): only what is switched on
 * and what they may do. Each button runs the command that does it, so both always do the same.
 */
class MineGUI(plugin: PluginContext, player: Player) : AbstractGUI(plugin, Words.of("gui-mine-title"), 54) {

    init {
        fillBorder(GUIComponents.filler())
        val groups = plugin.serviceManager.groupService
        val current = plugin.serviceManager.inventoryService.getCurrentGroup(player)
        val self = plugin.configManager.mainConfig.selfService

        setItem(4, GUIItemBuilder().head(player.uniqueId)
            .name(player.name, Shade.GOLD)
            .lore(messages.lines("gui-mine-current", "group" to (current?.let(Words::plain) ?: messages.get("error-unknown"))))
            .build())

        // Not in creative: they could copy what they see (the command refuses it too).
        if (self.viewEnabled && player.gameMode != GameMode.CREATIVE) {
            otherGroups(plugin, player).take(VIEWS.size).forEachIndexed { i, group ->
                setItem(VIEWS[i], GUIItemBuilder(Material.CHEST)
                    .name(group, Shade.AQUA)
                    .lore(messages.lines("gui-mine-view-lore"))
                    .onClick { run(it.player, "mine view $group") }
                    .build())
            }
        }

        val actions = listOfNotNull(
            Action(Material.TOTEM_OF_UNDYING, messages.get("gui-mine-death"), messages.lines("gui-mine-death-lore"), "mine death", messages.lines("gui-mine-death-confirm"))
                .takeIf { self.deathRestoreEnabled && player.hasPermission(DeathRestoreService.PERMISSION) },
            Action(Material.ENDER_PEARL, messages.get("gui-mine-return"), messages.lines("gui-mine-return-lore"), "return")
                .takeIf { player.hasPermission("ashlar.inventories.command.return") },
            Action(Material.CRAFTING_TABLE, messages.get("gui-mine-reset"), messages.lines("gui-mine-reset-lore"), "reset", messages.lines("gui-mine-reset-confirm")).takeIf {
                player.hasPermission("ashlar.inventories.reset") &&
                    current?.let(groups::getGroup)?.templateSettings?.let { it.enabled && it.allowReset } == true
            },
            Action(Material.GOLD_INGOT, messages.get("gui-mine-balance"), messages.lines("gui-mine-balance-lore"), "balance").takeIf {
                player.hasPermission("ashlar.inventories.command.balance") && plugin.serviceManager.economyService.isEnabled()
            },
            Action(Material.HOPPER, messages.get("gui-mine-vault"), messages.lines("gui-mine-vault-lore"), "vault").takeIf { player.hasPermission("ashlar.inventories.command.vault") }
        )
        actions.forEachIndexed { i, action ->
            setItem(ACTIONS + i, GUIItemBuilder(action.icon)
                .name(action.name)
                .lore(action.lore)
                .onClick { if (action.warning != null) confirmed(it.player, action, action.warning) else run(it.player, action.command) }
                .build())
        }
        setItem(49, GUIComponents.closeButton())
    }

    /** [warning]: what is asked before [command] runs, when it cannot be taken back. */
    private class Action(val icon: Material, val name: Words, val lore: Words, val command: String, val warning: Words? = null)

    private fun confirmed(player: Player, action: Action, warning: Words) = confirm(
        player, "mine-${action.command.replace(' ', '-')}", action.name, warning,
        no = { MineGUI(plugin, player).open(player) }
    ) { player.performCommand("ashinv ${action.command}") }

    private fun run(player: Player, command: String) {
        plugin.guiManager.close(player)
        player.performCommand("ashinv $command")
    }

    companion object {
        /** Three rows inside the border. */
        private val VIEWS = (1..3).flatMap { row -> (1..7).map { row * 9 + it } }
        private const val ACTIONS = 38

        /** The groups [player] is not in. */
        fun otherGroups(plugin: PluginContext, player: Player): List<String> {
            val current = plugin.serviceManager.inventoryService.getCurrentGroup(player)
            return plugin.serviceManager.groupService.getAllGroups().map { it.name }.filter { it != current }.sorted()
        }
    }
}
