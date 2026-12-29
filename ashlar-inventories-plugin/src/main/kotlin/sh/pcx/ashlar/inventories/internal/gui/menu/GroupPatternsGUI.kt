package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * GUI for managing patterns in a group.
 */
class GroupPatternsGUI(
    plugin: PluginContext,
    private val groupName: String,
    private val page: Int = 0
) : AbstractGUI(
    plugin,
    Words.of("gui-patterns-title", "group" to groupName),
    54
) {

    private val itemsPerPage = 36
    private val patterns: List<String>

    init {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName)
        patterns = group?.patternStrings ?: emptyList()
        setupItems()
    }

    private fun setupItems() {
        val groupService = plugin.serviceManager.groupService

        // Fill bottom two rows for navigation
        for (i in 36..53) {
            setItem(i, GUIComponents.filler())
        }

        val maxPage = if (patterns.isEmpty()) 0 else (patterns.size - 1) / itemsPerPage

        // Populate patterns
        val startIndex = page * itemsPerPage
        val endIndex = minOf(startIndex + itemsPerPage, patterns.size)

        for (i in startIndex until endIndex) {
            val pattern = patterns[i]
            val slot = i - startIndex
            setItem(slot, createPatternItem(pattern))
        }

        // Add pattern info/button
        setItem(38, GUIItemBuilder()
            .material(Material.EMERALD)
            .name(messages.get("gui-patterns-add-pattern"))
            .lore(messages.lines("gui-patterns-add-pattern-lore", "group" to groupName))
            .onClick { event ->
                val player = event.player
                ask(player, "pattern", messages.get("gui-patterns-add-pattern"), Field("pattern", messages.get("gui-patterns-enter-pattern"), 256)) { answer ->
                    val pattern = answer?.text("pattern")?.trim().orEmpty()
                    if (pattern.isNotEmpty()) {
                        val added = plugin.serviceManager.groupService.addPattern(groupName, pattern)
                        if (added.isSuccess) messages.sendRaw(player, "gui-patterns-added", "pattern" to pattern)
                        else messages.sendRaw(player, "gui-patterns-add-failed", "error" to messages.describe(player, added.exceptionOrNull()))
                    }
                    GroupPatternsGUI(plugin, groupName, page).open(player)
                }
            }
            .build()
        )

        // Info
        setItem(40, GUIItemBuilder()
            .material(Material.BOOK)
            .name(messages.get("gui-patterns-pattern-info"))
            .lore(messages.lines("gui-patterns-pattern-info-lore"))
            .build()
        )

        // Test pattern button
        setItem(42, GUIItemBuilder()
            .material(Material.SPYGLASS)
            .name(messages.get("gui-patterns-test-patterns"))
            .lore(messages.lines("gui-patterns-test-patterns-lore"))
            .onClick { event ->
                val player = event.player
                showPatternMatches(player)
            }
            .build()
        )

        // Navigation - Back button
        setItem(45, GUIItemBuilder()
            .material(Material.ARROW)
            .name(messages.get("gui-patterns-back"))
            .lore(messages.lines("gui-patterns-back-lore"))
            .onClick { event ->
                val player = event.player
                GroupEditorGUI(plugin, groupName).open(player)
            }
            .build()
        )

        // Previous page
        if (page > 0) {
            setItem(48, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-patterns-previous-page"))
                .onClick { event ->
                    val player = event.player
                    GroupPatternsGUI(plugin, groupName, page - 1).open(player)
                }
                .build()
            )
        }

        // Page indicator
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-patterns-page", "page" to (page + 1), "pages" to (maxPage + 1)))
            .lore(messages.lines("gui-patterns-page-lore", "count" to patterns.size))
            .build()
        )

        // Next page
        if (page < maxPage) {
            setItem(50, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-patterns-next-page"))
                .onClick { event ->
                    val player = event.player
                    GroupPatternsGUI(plugin, groupName, page + 1).open(player)
                }
                .build()
            )
        }

        // Close button
        setItem(53, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-patterns-close"))
            .onClick { event ->
                event.close()
            }
            .build()
        )

        // Show message if no patterns
        if (patterns.isEmpty()) {
            setItem(13, GUIItemBuilder()
                .material(Material.STRUCTURE_VOID)
                .name(messages.get("gui-patterns-no-patterns"))
                .lore(messages.lines("gui-patterns-no-patterns-lore", "group" to groupName))
                .build()
            )
        }
    }

    private fun createPatternItem(pattern: String): GUIItem {
        // Count how many loaded worlds match this pattern
        val matchingWorlds = Bukkit.getWorlds().filter { world ->
            try {
                Regex(pattern).matches(world.name)
            } catch (e: Exception) {
                false
            }
        }

        return GUIItemBuilder()
            .material(Material.PAPER)
            .name(pattern, Shade.AQUA)
            .lore(messages.lines("gui-patterns-lore-matching-worlds", "count" to matchingWorlds.size))
            .apply {
                if (matchingWorlds.isNotEmpty()) {
                    matchingWorlds.take(5).forEach { lore(messages.lines("gui-browser-world-entry", "world" to it.name)) }
                    if (matchingWorlds.size > 5) {
                        lore(messages.lines("gui-browser-worlds-more", "count" to (matchingWorlds.size - 5)))
                    }
                }
            }
            .lore(messages.lines("gui-patterns-lore-click-to-remove"))
            .onClick { event ->
                val player = event.player
                val groupService = plugin.serviceManager.groupService
                val result = groupService.removePattern(groupName, pattern)

                if (result.isSuccess) {
                    messages.sendRaw(player, "gui-patterns-removed", "pattern" to pattern, "group" to groupName)
                } else {
                    messages.sendRaw(player, "gui-patterns-remove-failed", "error" to messages.describe(player, result.exceptionOrNull()))
                }

                // Refresh
                GroupPatternsGUI(plugin, groupName, page).open(player)
            }
            .build()
    }

    private fun showPatternMatches(player: Player) {
        val groupService = plugin.serviceManager.groupService
        val group = groupService.getGroup(groupName) ?: return

        messages.sendRaw(player, "gui-patterns-matches-header", "group" to groupName)

        if (group.patterns.isEmpty()) {
            messages.sendRaw(player, "gui-patterns-none-defined")
            return
        }

        Bukkit.getWorlds().forEach { world ->
            if (group.matchesPattern(world.name)) {
                messages.sendRaw(player, "gui-patterns-match", "world" to world.name)
            }
        }
    }
}
