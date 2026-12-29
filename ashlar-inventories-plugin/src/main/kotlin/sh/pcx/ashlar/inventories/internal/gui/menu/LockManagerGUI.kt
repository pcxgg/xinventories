package sh.pcx.ashlar.inventories.internal.gui.menu

import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.internal.gui.Shade
import sh.pcx.mortar.menus.SlotClick
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Labels
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryUnlockEvent
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.Field
import sh.pcx.ashlar.inventories.internal.gui.GUIComponents
import sh.pcx.ashlar.inventories.internal.gui.GUIItem
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.model.InventoryLock
import sh.pcx.ashlar.inventories.internal.model.LockScope
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * GUI for managing inventory locks.
 *
 * Features:
 * - List all active inventory locks
 * - Show lock details (player, reason, duration remaining, locked by)
 * - Unlock player button
 * - Create new lock (player selector + reason input + duration)
 * - Filter by: all, expiring soon, permanent
 * - Pagination
 * - Bulk unlock option
 */
class LockManagerGUI(
    plugin: PluginContext,
    private var filterMode: FilterMode = FilterMode.ALL
) : AbstractGUI(
    plugin,
    Words.of("gui-locks-title"),
    54
) {
    enum class FilterMode {
        ALL,
        EXPIRING_SOON,  // Expiring within 1 hour
        PERMANENT
    }

    // Current page for lock list
    private var currentPage: Int = 0

    // Number of locks we can display per page (slots 10-16, 19-25, 28-34 = 21 slots)
    private val locksPerPage: Int = 21

    // Slots for displaying locks
    private val lockSlots: List<Int> = listOf(
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34
    )

    // Date formatter for display

    init {
        setupItems()
    }

    private fun setupItems() {
        items.clear()

        // Fill border
        fillBorder(GUIComponents.filler())

        // === Row 0: Controls ===

        // Filter buttons
        setItem(1, createFilterButton(FilterMode.ALL, Material.BOOK, messages.getRaw("gui-locks-filter-all")))
        setItem(2, createFilterButton(FilterMode.EXPIRING_SOON, Material.CLOCK, messages.getRaw("gui-locks-filter-expiring")))
        setItem(3, createFilterButton(FilterMode.PERMANENT, Material.BEDROCK, messages.getRaw("gui-locks-filter-permanent")))

        // Create new lock button
        setItem(5, GUIItemBuilder()
            .material(Material.ANVIL)
            .name(messages.get("gui-locks-create-new-lock"))
            .lore(messages.lines("gui-locks-create-new-lock-lore"))
            .onClick { event ->
                val player = event.player
                startCreateLock(player)
            }
            .build()
        )

        // Bulk unlock button
        setItem(7, GUIItemBuilder()
            .material(Material.TNT)
            .name(messages.get("gui-locks-bulk-unlock"))
            .lore(messages.lines("gui-locks-bulk-unlock-lore"))
            .onClick { event ->
                if (event.click == SlotClick.SHIFT_LEFT || event.click == SlotClick.SHIFT_RIGHT) {
                    val player = event.player
                    bulkUnlock(player)
                    messages.sendRaw(player, "gui-locks-all-removed")
                    setupItems()
                    redraw()
                }
            }
            .build()
        )

        // Refresh button
        setItem(8, GUIItemBuilder()
            .material(Material.SUNFLOWER)
            .name(messages.get("gui-locks-refresh"))
            .lore(messages.lines("gui-locks-refresh-lore"))
            .onClick { event ->
                setupItems()
                redraw()
            }
            .build()
        )

        // === Lock list ===
        setupLockList()

        // === Row 5: Navigation ===

        // Previous page
        if (currentPage > 0) {
            setItem(45, GUIComponents.previousPageButton(currentPage + 1) {
                currentPage--
                setupItems()
                redraw()
            })
        } else {
            setItem(45, GUIComponents.filler())
        }

        // Info display
        val locks = getFilteredLocks()
        setItem(49, GUIItemBuilder()
            .material(Material.PAPER)
            .name(messages.get("gui-locks-lock-statistics"))
            .lore(messages.lines("gui-locks-lock-statistics-lore", "total" to plugin.serviceManager.lockingService.getLockedPlayers().size, "count" to locks.size, "filter" to filterName(filterMode), "page" to (currentPage + 1)))
            .build()
        )

        // Next page
        val totalPages = (locks.size + locksPerPage - 1) / locksPerPage
        if (currentPage < totalPages - 1) {
            setItem(53, GUIComponents.nextPageButton(currentPage + 1) {
                currentPage++
                setupItems()
                redraw()
            })
        } else {
            setItem(53, GUIComponents.filler())
        }

        // Close button
        setItem(52, GUIComponents.closeButton())
    }

    private fun createFilterButton(mode: FilterMode, material: Material, name: Words): GUIItem {
        val isActive = filterMode == mode
        return GUIItemBuilder()
            .material(if (isActive) Material.LIME_DYE else material)
            .name(name, if (isActive) Shade.GREEN else Shade.WHITE)
            .lore(messages.lines(if (isActive) "gui-locks-filter-selected" else "gui-locks-filter-click"))
            .onClick { event ->
                filterMode = mode
                currentPage = 0
                setupItems()
                redraw()
            }
            .build()
    }

    private fun filterName(mode: FilterMode): Words = when (mode) {
        FilterMode.ALL -> messages.getRaw("gui-locks-filter-all")
        FilterMode.EXPIRING_SOON -> messages.getRaw("gui-locks-filter-expiring")
        FilterMode.PERMANENT -> messages.getRaw("gui-locks-filter-permanent")
    }

    private fun getFilteredLocks(): List<InventoryLock> {
        val allLocks = plugin.serviceManager.lockingService.getLockedPlayers()
        val oneHourFromNow = Instant.now().plus(Duration.ofHours(1))

        return when (filterMode) {
            FilterMode.ALL -> allLocks
            FilterMode.EXPIRING_SOON -> allLocks.filter { lock ->
                lock.expiresAt != null && lock.expiresAt.isBefore(oneHourFromNow)
            }
            FilterMode.PERMANENT -> allLocks.filter { lock ->
                lock.expiresAt == null
            }
        }.sortedBy { it.lockedAt }
    }

    private fun setupLockList() {
        val locks = getFilteredLocks()

        // Calculate pagination
        val startIndex = currentPage * locksPerPage
        val endIndex = minOf(startIndex + locksPerPage, locks.size)
        val locksToShow = if (startIndex < locks.size) {
            locks.subList(startIndex, endIndex)
        } else {
            emptyList()
        }

        // Display locks
        locksToShow.forEachIndexed { index, lock ->
            if (index < lockSlots.size) {
                val slot = lockSlots[index]
                setItem(slot, createLockItem(lock))
            }
        }

        // Nothing to list: one item that says so, in the middle, instead of a grid of empty panes.
        if (locksToShow.isEmpty()) {
            setItem(22, GUIItemBuilder()
                .material(Material.PAPER)
                .name(messages.get("gui-locks-no-lock"))
                .lore(messages.lines(if (filterMode == FilterMode.ALL) "gui-locks-no-lock-lore" else "gui-locks-no-lock-filter-lore"))
                .build()
            )
        }
    }

    private fun createLockItem(lock: InventoryLock): GUIItem {
        val playerName = Bukkit.getOfflinePlayer(lock.playerUuid).name ?: lock.playerUuid.toString()
        val lockedByName = lock.lockedBy?.let { Bukkit.getOfflinePlayer(it).name } ?: messages.getRaw("gui-locks-system")

        val material = when {
            lock.expiresAt == null -> Material.BEDROCK  // Permanent
            lock.expiresAt.isBefore(Instant.now().plus(Duration.ofMinutes(30))) -> Material.ORANGE_WOOL  // Expiring very soon
            lock.expiresAt.isBefore(Instant.now().plus(Duration.ofHours(1))) -> Material.YELLOW_WOOL  // Expiring soon
            else -> Material.RED_WOOL  // Not expiring soon
        }

        val color = when {
            lock.expiresAt == null -> Shade.DARK_PURPLE
            lock.expiresAt.isBefore(Instant.now().plus(Duration.ofMinutes(30))) -> Shade.GOLD
            else -> Shade.RED
        }

        val builder = GUIItemBuilder()
            .material(material)
            .name(playerName, color)
            .lore(messages.lines("gui-locks-lore-locked-by-locked", "by" to lockedByName, "time" to dateTime(lock.lockedAt)))

        if (lock.expiresAt != null) {
            builder.lore(messages.lines("gui-locks-expires", "time" to lock.getRemainingTimeString()))
        } else {
            builder.lore(messages.lines("gui-locks-permanent"))
        }

        if (lock.reason != null) {
            builder.lore(messages.lines("gui-locks-reason", "reason" to lock.reason))
        }

        builder.lore(messages.lines("gui-locks-scope", "scope" to Labels.lockScope(messages, lock.scope)))
        if (lock.scope == LockScope.GROUP && lock.lockedGroup != null) {
            builder.lore(messages.lines("gui-locks-group", "group" to lock.lockedGroup))
        }
        if (lock.scope == LockScope.SLOTS && lock.lockedSlots != null) {
            builder.lore(messages.lines("gui-locks-slots", "slots" to lock.lockedSlots.joinToString(", ")))
        }

        builder.lore(messages.lines("gui-locks-actions"))

        return builder
            .onClick { event ->
                val player = event.player
                when (event.click) {
                    SlotClick.RIGHT, SlotClick.SHIFT_RIGHT -> {
                        // View player inventory
                        val targetName = Bukkit.getOfflinePlayer(lock.playerUuid).name ?: lock.playerUuid.toString()
                        PlayerDetailGUI(plugin, lock.playerUuid, targetName).open(player)
                    }
                    else -> {
                        // Unlock the player
                        val success = plugin.serviceManager.lockingService.unlockInventory(
                            lock.playerUuid,
                            InventoryUnlockEvent.UnlockReason.MANUAL,
                            by = player
                        )
                        if (success) {
                            messages.sendRaw(player, "gui-locks-unlocked", "player" to playerName)
                        } else {
                            messages.sendRaw(player, "gui-locks-unlock-failed", "player" to playerName)
                        }
                        setupItems()
                        redraw()
                    }
                }
            }
            .build()
    }

    private fun startCreateLock(player: Player) = ask(
        player, "lock", messages.get("gui-locks-create-new-lock"),
        Field("player", messages.get("gui-locks-enter-player"), 16),
        Field("duration", messages.get("gui-locks-enter-duration"), 16, "permanent"),
        Field("reason", messages.get("gui-locks-enter-reason"), 128, required = false)
    ) { answer ->
        val name = answer?.text("player")?.trim()
        // Online or known to the server: this cannot wait for a storage lookup
        val target = name?.let(PlayerLookup::known)
        val written = answer?.text("duration")?.trim().orEmpty()
        val permanent = written.equals("permanent", ignoreCase = true)
        val duration = if (permanent) null else InventoryLock.parseDuration(written)
        when {
            name == null -> LockManagerGUI(plugin, filterMode).open(player)
            target == null -> {
                messages.sendRaw(player, "gui-locks-player-not-found", "player" to name)
                LockManagerGUI(plugin, filterMode).open(player)
            }
            duration == null && !permanent -> {
                messages.sendRaw(player, "gui-locks-invalid-duration")
                LockManagerGUI(plugin, filterMode).open(player)
            }
            else -> launchFor(player) {
                // The lock event fires on the target's thread; this comes back to the admin's after.
                val lock = plugin.serviceManager.lockingService.lockInventoryAsync(
                    playerUuid = target.uniqueId,
                    lockedBy = player.uniqueId,
                    duration = duration,
                    reason = answer.text("reason").trim().ifEmpty { null },
                    scope = LockScope.ALL
                )
                if (lock != null) {
                    messages.sendRaw(player, "gui-locks-locked", "player" to PlayerLookup.shownName(target, name))
                } else {
                    messages.sendRaw(player, "gui-locks-lock-failed")
                }
                LockManagerGUI(plugin, filterMode).open(player)
            }
        }
    }

    private fun bulkUnlock(by: Player) {
        val locks = plugin.serviceManager.lockingService.getLockedPlayers()
        var count = 0

        for (lock in locks) {
            if (plugin.serviceManager.lockingService.unlockInventory(
                lock.playerUuid,
                InventoryUnlockEvent.UnlockReason.MANUAL,
                by = by
            )) {
                count++
            }
        }

        Logging.info("Bulk unlocked $count players")
    }
}
