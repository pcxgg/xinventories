package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import kotlinx.coroutines.launch
import org.bukkit.Material
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.ImportMapping
import sh.pcx.ashlar.inventories.internal.model.ImportOptions
import sh.pcx.ashlar.inventories.internal.model.ImportPreview
import sh.pcx.ashlar.inventories.internal.model.ImportResult
import sh.pcx.ashlar.inventories.internal.model.ImportGroup
import sh.pcx.ashlar.inventories.internal.model.ImportSource

/**
 * Multi-step import wizard GUI for importing data from other inventory plugins.
 *
 * Steps:
 * 1. Detect installed plugins (PWI, MVI, MyWorlds)
 * 2. Select source plugin
 * 3. Preview data to import (player count, groups)
 * 4. Configure group mapping
 * 5. Progress indicator during import
 * 6. Results summary
 */
class ImportWizardGUI(
    plugin: PluginContext,
    private val step: ImportStep = ImportStep.DETECT_SOURCES,
    private val selectedSourceId: String? = null,
    private val mapping: ImportMapping? = null,
    private val preview: ImportPreview? = null,
    private val result: ImportResult? = null
) : AbstractGUI(
    plugin,
    getStepTitle(step),
    54
) {
    enum class ImportStep {
        DETECT_SOURCES,
        SELECT_SOURCE,
        PREVIEW,
        CONFIGURE_MAPPING,
        IMPORTING,
        RESULTS
    }

    companion object {
        private fun getStepTitle(step: ImportStep): Words {
            val stepNum = step.ordinal + 1
            val title = when (step) {
                ImportStep.DETECT_SOURCES -> Words.of("gui-import-step-detect")
                ImportStep.SELECT_SOURCE -> Words.of("gui-import-step-select")
                ImportStep.PREVIEW -> Words.of("gui-import-step-preview")
                ImportStep.CONFIGURE_MAPPING -> Words.of("gui-import-step-mapping")
                ImportStep.IMPORTING -> Words.of("gui-import-step-importing")
                ImportStep.RESULTS -> Words.of("gui-import-step-results")
            }
            return Words.of("gui-import-title", "step" to stepNum, "steps" to ImportStep.entries.size, "title" to title)
        }
    }

    private var detectedSources: List<ImportSource> = emptyList()

    init {
        setupStep()
    }

    private fun setupStep() {
        when (step) {
            ImportStep.DETECT_SOURCES -> setupDetectSources()
            ImportStep.SELECT_SOURCE -> setupSelectSource()
            ImportStep.PREVIEW -> setupPreview()
            ImportStep.CONFIGURE_MAPPING -> setupConfigureMapping()
            ImportStep.IMPORTING -> setupImporting()
            ImportStep.RESULTS -> setupResults()
        }
    }

    private fun setupDetectSources() {
        items.clear()
        fillBorder(GUIComponents.filler())

        // Header
        setItem(1, 4, GUIItemBuilder()
            .material(Material.SPYGLASS)
            .name(messages.get("gui-import-detecting-import-sources"))
            .lore(messages.lines("gui-import-detecting-import-sources-lore"))
            .build()
        )

        // Detect sources
        val importService = plugin.serviceManager.importService
        detectedSources = importService.detectSources()

        if (detectedSources.isEmpty()) {
            setItem(2, 4, GUIItemBuilder()
                // Not a barrier: that is the close button's icon.
                .material(Material.GRAY_DYE)
                .name(messages.get("gui-import-no-sources-found"))
                .lore(messages.lines("gui-import-no-sources-found-lore"))
                .build()
            )
        } else {
            setItem(2, 4, GUIItemBuilder()
                .material(Material.EMERALD)
                .name(messages.get("gui-import-source-s-found", "count" to detectedSources.size))
                .lore(messages.lines("gui-import-source-s-found-lore"))
                .build()
            )

            // Show detected sources
            var slot = 19
            for (source in detectedSources.take(5)) {
                setItem(slot, GUIItemBuilder()
                    .material(getSourceMaterial(source.id))
                    .name(Words.plain(source.name).or(Shade.YELLOW))
                    .lore(messages.lines(if (source.hasApiAccess) "gui-import-api-available" else "gui-import-file-based"))
                    .build()
                )
                slot++
            }
        }

        // Navigation
        setupStepNavigation(
            canGoBack = false,
            canGoNext = detectedSources.isNotEmpty(),
            onNext = { player ->
                ImportWizardGUI(plugin, ImportStep.SELECT_SOURCE).open(player)
            }
        )
    }

    private fun setupSelectSource() {
        items.clear()
        fillBorder(GUIComponents.filler())

        val importService = plugin.serviceManager.importService
        detectedSources = importService.detectSources()

        // Header
        setItem(0, 4, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-import-select-import-source"))
            .lore(messages.lines("gui-import-select-import-source-lore"))
            .build()
        )

        // Source options
        var slot = 19
        for (source in detectedSources) {
            val isSelected = source.id == selectedSourceId

            setItem(slot, GUIItemBuilder()
                .material(getSourceMaterial(source.id))
                .name(Words.plain(source.name).or(if (isSelected) Shade.GREEN else Shade.YELLOW)
                    )
                .lore(messages.lines("gui-import-source-counts",
                    "players" to source.getPlayers().size, "groups" to source.getGroups().size))
                .lore(messages.lines(if (source.hasApiAccess) "gui-import-using-api" else "gui-import-using-files"))
                .lore(messages.lines(if (isSelected) "gui-import-selected" else "gui-import-click-to-select"))
                .onClick { event ->
                    val player = event.player
                    ImportWizardGUI(plugin, ImportStep.SELECT_SOURCE, source.id).open(player)
                }
                .build()
            )
            slot++
        }

        // Navigation
        setupStepNavigation(
            canGoBack = true,
            canGoNext = selectedSourceId != null,
            onBack = { player ->
                ImportWizardGUI(plugin, ImportStep.DETECT_SOURCES).open(player)
            },
            onNext = { player ->
                loadPreview(player)
            }
        )
    }

    private fun loadPreview(player: Player) {
        val sourceId = selectedSourceId ?: return

        launchFor(player) {
            val importService = plugin.serviceManager.importService
            val previewResult = importService.previewImport(sourceId)

            if (previewResult != null) {
                ImportWizardGUI(plugin, ImportStep.PREVIEW, sourceId, previewResult.mapping, previewResult).open(player)
            } else {
                messages.sendRaw(player, "gui-import-preview-failed")
            }
        }
    }

    private fun setupPreview() {
        items.clear()
        fillBorder(GUIComponents.filler())

        val p = preview ?: return

        // Header
        setItem(0, 4, GUIItemBuilder()
            .material(Material.WRITABLE_BOOK)
            .name(messages.get("gui-import-import-preview"))
            .lore(messages.lines("gui-import-preview-source", "source" to p.source))
            .build()
        )

        // Statistics
        setItem(2, 2, GUIItemBuilder()
            .material(Material.PLAYER_HEAD)
            .name(messages.get("gui-import-players"))
            .lore(messages.lines("gui-import-preview-players", "total" to p.totalPlayers,
                "skip" to p.playersToSkip, "import" to (p.totalPlayers - p.playersToSkip)))
            .build()
        )

        setItem(2, 4, GUIItemBuilder()
            .material(Material.CHEST)
            .name(messages.get("gui-import-groups"))
            .lore(messages.lines("gui-import-preview-groups", "count" to p.groups.size))
            .apply {
                p.groups.take(5).forEach { group ->
                    lore(messages.lines("gui-import-preview-group", "group" to group.name))
                }
            }
            .build()
        )

        setItem(2, 6, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-import-estimated-size"))
            .lore(messages.lines("gui-import-preview-size", "size" to formatBytes(p.estimatedDataSize)))
            .build()
        )

        // Warnings
        if (p.warnings.isNotEmpty()) {
            setItem(3, 4, GUIItemBuilder()
                .material(Material.YELLOW_BANNER)
                .name(messages.get("gui-import-warnings"))
                .apply {
                    p.warnings.take(5).forEach { warning ->
                        lore(messages.lines("gui-import-warning-entry", "warning" to warning))
                    }
                }
                .build()
            )
        }

        // Navigation
        setupStepNavigation(
            canGoBack = true,
            canGoNext = true,
            onBack = { player ->
                ImportWizardGUI(plugin, ImportStep.SELECT_SOURCE, selectedSourceId).open(player)
            },
            onNext = { player ->
                ImportWizardGUI(plugin, ImportStep.CONFIGURE_MAPPING, selectedSourceId, p.mapping, p).open(player)
            }
        )
    }

    private fun setupConfigureMapping() {
        items.clear()
        fillBorder(GUIComponents.filler())

        val p = preview ?: return
        val m = mapping ?: p.mapping

        // Header
        setItem(0, 4, GUIItemBuilder()
            .material(Material.ANVIL)
            .name(messages.get("gui-import-configure-group-mapping"))
            .lore(messages.lines("gui-import-configure-group-mapping-lore"))
            .build()
        )

        // Group mappings
        var slot = 19
        for ((sourceGroup, targetGroup) in m.groupMappings) {
            setItem(slot, GUIItemBuilder()
                .material(Material.MAP)
                .name(messages.get("gui-import-mapping-entry", "source" to sourceGroup, "target" to targetGroup))
                .lore(messages.lines("gui-import-lore-click-to-change"))
                .onClick { event ->
                    val player = event.player
                    ask(player, "import-target", messages.get("gui-import-configure-group-mapping"),
                        Field("group", messages.get("gui-import-enter-target", "group" to sourceGroup), initial = targetGroup)) { answer ->
                        val input = answer?.text("group")?.trim()?.takeIf { it.isNotEmpty() }
                        val newMapping = if (input == null) m else m.copy(groupMappings = m.groupMappings + (sourceGroup to input))
                        ImportWizardGUI(plugin, ImportStep.CONFIGURE_MAPPING, selectedSourceId, newMapping, p).open(player)
                    }
                }
                .build()
            )
            slot++
        }

        // Options
        setItem(4, 2, GUIItemBuilder()
            .material(if (m.options.overwriteExisting) Material.LIME_DYE else Material.GRAY_DYE)
            .name(messages.get(if (m.options.overwriteExisting) "gui-import-overwrite-on" else "gui-import-overwrite-off"))
            .lore(messages.lines(if (m.options.overwriteExisting) "gui-import-overwrite-on-lore" else "gui-import-overwrite-off-lore"))
            .lore(messages.lines("gui-import-lore-click-to-toggle"))
            .onClick { event ->
                val player = event.player
                val newOptions = m.options.copy(overwriteExisting = !m.options.overwriteExisting)
                val newMapping = m.copy(options = newOptions)
                ImportWizardGUI(plugin, ImportStep.CONFIGURE_MAPPING, selectedSourceId, newMapping, p).open(player)
            }
            .build()
        )

        setItem(4, 4, GUIItemBuilder()
            .material(if (m.options.createMissingGroups) Material.LIME_DYE else Material.GRAY_DYE)
            .name(messages.get(if (m.options.createMissingGroups) "gui-import-create-groups-on" else "gui-import-create-groups-off"))
            .lore(messages.lines(if (m.options.createMissingGroups) "gui-import-create-groups-on-lore" else "gui-import-create-groups-off-lore"))
            .lore(messages.lines("gui-import-lore-click-to-toggle-2"))
            .onClick { event ->
                val player = event.player
                val newOptions = m.options.copy(createMissingGroups = !m.options.createMissingGroups)
                val newMapping = m.copy(options = newOptions)
                ImportWizardGUI(plugin, ImportStep.CONFIGURE_MAPPING, selectedSourceId, newMapping, p).open(player)
            }
            .build()
        )

        setItem(4, 6, GUIItemBuilder()
            .material(if (m.options.importBalances) Material.GOLD_INGOT else Material.IRON_INGOT)
            .name(messages.get(if (m.options.importBalances) "gui-import-balances-on" else "gui-import-balances-off"))
            .lore(messages.lines(if (m.options.importBalances) "gui-import-balances-on-lore" else "gui-import-balances-off-lore"))
            .lore(messages.lines("gui-import-lore-click-to-toggle-3"))
            .onClick { event ->
                val player = event.player
                val newOptions = m.options.copy(importBalances = !m.options.importBalances)
                val newMapping = m.copy(options = newOptions)
                ImportWizardGUI(plugin, ImportStep.CONFIGURE_MAPPING, selectedSourceId, newMapping, p).open(player)
            }
            .build()
        )

        // Navigation
        setupStepNavigation(
            canGoBack = true,
            canGoNext = true,
            nextText = messages.get("gui-import-start"),
            nextMaterial = Material.EMERALD_BLOCK,
            onBack = { player ->
                ImportWizardGUI(plugin, ImportStep.PREVIEW, selectedSourceId, m, p).open(player)
            },
            onNext = { player ->
                startImport(player, m)
            }
        )
    }

    private fun startImport(player: Player, importMapping: ImportMapping) {
        ImportWizardGUI(plugin, ImportStep.IMPORTING, selectedSourceId, importMapping, preview).open(player)

        launchFor(player) {
            val importService = plugin.serviceManager.importService
            val sourceId = selectedSourceId ?: return@launchFor

            val importResult = importService.executeImport(sourceId, importMapping)
            ImportWizardGUI(plugin, ImportStep.RESULTS, selectedSourceId, importMapping, preview, importResult).open(player)
        }
    }

    private fun setupImporting() {
        items.clear()
        fillBorder(GUIComponents.filler())

        // Progress indicator
        setItem(2, 4, GUIItemBuilder()
            .material(Material.CLOCK)
            .name(messages.get("gui-import-import-in-progress"))
            .lore(messages.lines("gui-import-import-in-progress-lore"))
            .build()
        )

        // Animated progress (simple version)
        for (i in 0..6) {
            setItem(3, 1 + i, GUIItemBuilder()
                .material(Material.LIME_STAINED_GLASS_PANE)
                .name(Words.none)
                .build()
            )
        }
    }

    private fun setupResults() {
        items.clear()
        fillBorder(GUIComponents.filler())

        val r = result ?: return

        // Result header
        val headerMaterial = if (r.success) Material.EMERALD_BLOCK else Material.REDSTONE_BLOCK
        setItem(1, 4, GUIItemBuilder()
            .material(headerMaterial)
            .name(messages.get(if (r.success) "gui-import-complete" else "gui-import-failed-header"))
            .lore(messages.lines("gui-import-duration", "duration" to r.durationMs))
            .build()
        )

        // Statistics
        setItem(2, 2, GUIItemBuilder()
            .material(Material.EMERALD)
            .name(messages.get("gui-import-imported"))
            .lore(messages.lines("gui-import-result-players", "count" to r.playersImported))
            .build()
        )

        setItem(2, 4, GUIItemBuilder()
            .material(Material.GOLD_INGOT)
            .name(messages.get("gui-import-skipped"))
            .lore(messages.lines("gui-import-result-players", "count" to r.playersSkipped))
            .build()
        )

        setItem(2, 6, GUIItemBuilder()
            .material(Material.REDSTONE)
            .name(messages.get("gui-import-failed"))
            .lore(messages.lines("gui-import-result-players", "count" to r.playersFailed))
            .build()
        )

        // Errors (if any)
        if (r.errors.isNotEmpty()) {
            setItem(3, 4, GUIItemBuilder()
                .material(Material.RED_BANNER)
                .name(messages.get("gui-import-errors"))
                .apply {
                    r.errors.take(5).forEach { error ->
                        lore(messages.lines("gui-import-error-entry", "error" to error.message.take(40)))
                    }
                    if (r.errors.size > 5) {
                        lore(messages.lines("gui-import-errors-more", "count" to (r.errors.size - 5)))
                    }
                }
                .build()
            )
        }

        // Finish button
        setItem(5, 4, GUIItemBuilder()
            .material(Material.BARRIER)
            .name(messages.get("gui-import-close"))
            .lore(messages.lines("gui-import-close-lore"))
            .onClick { event ->
                event.close()
            }
            .build()
        )
    }

    private fun setupStepNavigation(
        canGoBack: Boolean,
        canGoNext: Boolean,
        nextText: Words = messages.get("gui-import-next"),
        nextMaterial: Material = Material.ARROW,
        onBack: ((Player) -> Unit)? = null,
        onNext: ((Player) -> Unit)? = null
    ) {
        // Back button
        if (canGoBack && onBack != null) {
            setItem(5, 2, GUIItemBuilder()
                .material(Material.ARROW)
                .name(messages.get("gui-import-back"))
                .onClick { event ->
                    val player = event.player
                    onBack(player)
                }
                .build()
            )
        }

        // Next button
        if (canGoNext && onNext != null) {
            setItem(5, 6, GUIItemBuilder()
                .material(nextMaterial)
                .name(nextText)
                .onClick { event ->
                    val player = event.player
                    onNext(player)
                }
                .build()
            )
        }

        // Close button
        setItem(5, 8, GUIComponents.closeButton())
    }

    private fun getSourceMaterial(sourceId: String): Material {
        return when {
            sourceId.contains("pwi", ignoreCase = true) -> Material.ENDER_CHEST
            sourceId.contains("mvi", ignoreCase = true) -> Material.CHEST
            sourceId.contains("myworlds", ignoreCase = true) -> Material.GRASS_BLOCK
            sourceId.contains("husksync", ignoreCase = true) -> Material.SHULKER_BOX
            sourceId.contains("mpdb", ignoreCase = true) -> Material.BARREL
            else -> Material.PAPER
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
            else -> "${bytes / (1024 * 1024 * 1024)} GB"
        }
    }
}
