package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.withContext
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.ItemRestrictionEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import sh.pcx.ashlar.inventories.internal.model.ItemPattern
import sh.pcx.ashlar.inventories.internal.model.RestrictionAction
import sh.pcx.ashlar.inventories.internal.model.RestrictionConfig
import sh.pcx.ashlar.inventories.internal.model.RestrictionMode
import sh.pcx.ashlar.inventories.internal.model.RestrictionResult
import sh.pcx.ashlar.inventories.internal.model.RestrictionViolationAction
import sh.pcx.ashlar.inventories.internal.storage.ConfiscationStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Service for managing item restrictions.
 *
 * Handles pattern parsing, item matching, and violation handling.
 */
class RestrictionService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope,
    private val messageService: MessageService
) {
    // Cache parsed patterns for performance
    private val patternCache = ConcurrentHashMap<String, ItemPattern>()

    // Storage for confiscated items
    private lateinit var confiscationStorage: ConfiscationStorage
    private lateinit var vault: ConfiscationVault

    /**
     * Initializes the restriction service.
     */
    suspend fun initialize() {
        confiscationStorage = ConfiscationStorage(plugin)
        confiscationStorage.initialize()
        vault = ConfiscationVault(plugin, confiscationStorage)
        Logging.debug { "RestrictionService initialized" }
    }

    /**
     * Shuts down the restriction service.
     */
    suspend fun shutdown() {
        if (::confiscationStorage.isInitialized) {
            confiscationStorage.shutdown()
        }
    }

    /**
     * Parses a pattern string into an ItemPattern.
     * Results are cached for performance.
     */
    fun parsePattern(pattern: String): ItemPattern {
        return patternCache.computeIfAbsent(pattern) { ItemPattern.parse(it) }
    }

    /**
     * Checks if an item matches any of the given patterns.
     */
    fun matchesAnyPattern(item: ItemStack, patterns: List<String>): String? {
        for (patternStr in patterns) {
            val pattern = parsePattern(patternStr)
            if (pattern.matches(item)) {
                return patternStr
            }
        }
        return null
    }

    /**
     * Checks an item against the restriction config.
     *
     * @return The matching pattern if restricted, null if allowed
     */
    fun checkItem(item: ItemStack, config: RestrictionConfig): String? {
        if (!config.isEnabled()) return null

        return when (config.mode) {
            RestrictionMode.BLACKLIST -> {
                // Item is restricted if it matches any blacklist pattern
                matchesAnyPattern(item, config.blacklist)
            }
            RestrictionMode.WHITELIST -> {
                // Item is restricted if it does NOT match any whitelist pattern
                val matches = matchesAnyPattern(item, config.whitelist)
                if (matches == null) {
                    // Doesn't match whitelist - restricted
                    "WHITELIST:${item.type.name}"
                } else {
                    // Matches whitelist - allowed
                    null
                }
            }
            RestrictionMode.NONE -> null
        }
    }

    /**
     * Checks if an item should be stripped on exit.
     */
    fun shouldStripOnExit(item: ItemStack, config: RestrictionConfig): String? {
        if (config.stripOnExit.isEmpty()) return null
        return matchesAnyPattern(item, config.stripOnExit)
    }

    /**
     * Checks all items in a player's inventory against restrictions.
     *
     * @return Map of slot -> (item, matching pattern)
     */
    fun checkPlayerInventory(
        player: Player,
        config: RestrictionConfig,
        action: RestrictionAction
    ): Map<Int, Pair<ItemStack, String>> {
        val violations = mutableMapOf<Int, Pair<ItemStack, String>>()

        // Check main inventory (slots 0-35)
        for (i in 0..35) {
            val item = player.inventory.getItem(i) ?: continue
            if (item.type.isAir) continue

            val pattern = when (action) {
                RestrictionAction.ENTERING -> checkItem(item, config)
                RestrictionAction.EXITING -> shouldStripOnExit(item, config) ?: checkItem(item, config)
            }

            if (pattern != null) {
                violations[i] = item to pattern
            }
        }

        // Check armor (slots 36-39)
        val armorContents = player.inventory.armorContents
        for ((index, item) in armorContents.withIndex()) {
            if (item == null || item.type.isAir) continue

            val pattern = when (action) {
                RestrictionAction.ENTERING -> checkItem(item, config)
                RestrictionAction.EXITING -> shouldStripOnExit(item, config) ?: checkItem(item, config)
            }

            if (pattern != null) {
                violations[36 + index] = item to pattern
            }
        }

        // Check offhand (slot 40)
        val offhand = player.inventory.itemInOffHand
        if (!offhand.type.isAir) {
            val pattern = when (action) {
                RestrictionAction.ENTERING -> checkItem(offhand, config)
                RestrictionAction.EXITING -> shouldStripOnExit(offhand, config) ?: checkItem(offhand, config)
            }

            if (pattern != null) {
                violations[40] = offhand to pattern
            }
        }

        return violations
    }

    /**
     * Handles restriction violations for a player.
     *
     * @return true if the player is allowed to proceed, false if blocked
     */
    fun handleViolations(
        player: Player,
        group: InventoryGroup,
        config: RestrictionConfig,
        violations: Map<Int, Pair<ItemStack, String>>,
        action: RestrictionAction
    ): Boolean {
        if (violations.isEmpty()) return true

        val results = mutableListOf<Pair<Int, RestrictionResult>>()
        var shouldBlock = false

        for ((slot, violation) in violations) {
            val (item, pattern) = violation

            // Determine initial result based on violation action
            val initialResult = when (config.onViolation) {
                RestrictionViolationAction.REMOVE -> RestrictionResult.REMOVE
                RestrictionViolationAction.PREVENT -> RestrictionResult.PREVENT
                RestrictionViolationAction.DROP -> RestrictionResult.REMOVE
                RestrictionViolationAction.MOVE_TO_VAULT -> RestrictionResult.REMOVE
            }

            // Fire event
            val event = ItemRestrictionEvent(player, group, item, pattern, action, initialResult)
            event.slotIndex = slot
            Bukkit.getPluginManager().callEvent(event)

            if (!event.isCancelled) {
                results.add(slot to event.result)

                if (event.result == RestrictionResult.PREVENT) {
                    shouldBlock = true
                }
            }
        }

        // Into the vault before the slots are cleared; what cannot be stored stays with the player,
        // and they do not enter or leave with it.
        if (!shouldBlock && config.onViolation == RestrictionViolationAction.MOVE_TO_VAULT) {
            val slots = results.filter { it.second == RestrictionResult.REMOVE }.map { it.first }
            shouldBlock = !moveToVault(player, group, slots.associateWith { violations.getValue(it).second })
        }

        // Apply results if not blocking
        if (!shouldBlock && config.onViolation != RestrictionViolationAction.MOVE_TO_VAULT) {
            for ((slot, result) in results) {
                if (result == RestrictionResult.REMOVE) {
                    val item = itemAt(player, slot) ?: continue
                    // REMOVE - just delete the item
                    if (config.onViolation == RestrictionViolationAction.DROP) player.world.dropItemNaturally(player.location, item)
                    clearSlot(player, slot)
                }
            }
        }

        // Notify player
        if (config.notifyPlayer && violations.isNotEmpty()) {
            val itemNames = violations.values.map { it.first.type.name }.distinct().take(3)
            val itemList = if (itemNames.size > 3) {
                itemNames.joinToString(", ") + "..."
            } else {
                itemNames.joinToString(", ")
            }

            if (shouldBlock) {
                messageService.send(player, "restriction-blocked", "items" to itemList)
            } else {
                messageService.send(player, "restriction-removed", "items" to itemList)
            }
        }

        // Notify admins
        if (config.notifyAdmins && violations.isNotEmpty()) {
            val placeholders = arrayOf("player" to player.name, "count" to violations.size.toString(), "group" to group.name)
            if (shouldBlock) {
                messageService.alertAdmins("admin-restriction-blocked", *placeholders)
            } else {
                messageService.alertAdmins("admin-restriction-removed", *placeholders)
            }
        }

        return !shouldBlock
    }

    /** Puts what [player] has in the slots of [patterns] into the vault. False, with nothing taken, when that failed. */
    private fun moveToVault(player: Player, group: InventoryGroup, patterns: Map<Int, String>): Boolean {
        val taken = patterns.filterKeys { itemAt(player, it) != null }
        if (taken.isEmpty()) return true
        val items = try {
            taken.map { (slot, pattern) ->
                ConfiscatedItem.fromItemStack(
                    player.uniqueId, itemAt(player, slot)!!.clone(), "Restricted item: $pattern", group.name, player.world.name
                )
            }
        } catch (e: IllegalStateException) {
            Logging.error("Could not write a restricted item of ${player.name} for the vault; it stays with them", e)
            return false
        }
        return vault.confiscate(player, items) { taken.keys.forEach { clearSlot(player, it) } }
    }

    private fun itemAt(player: Player, slot: Int): ItemStack? = when (slot) {
        in 0..35 -> player.inventory.getItem(slot)
        in 36..39 -> player.inventory.armorContents[slot - 36]
        40 -> player.inventory.itemInOffHand
        else -> null
    }?.takeUnless { it.type.isAir }

    private fun clearSlot(player: Player, slot: Int) = when (slot) {
        in 0..35 -> player.inventory.setItem(slot, null)
        in 36..39 -> player.inventory.setArmorContents(player.inventory.armorContents.also { it[slot - 36] = null })
        else -> player.inventory.setItemInOffHand(null)
    }

    /**
     * Tests if a specific item would be restricted.
     */
    fun testItem(
        item: ItemStack,
        config: RestrictionConfig
    ): Pair<Boolean, String?> {
        val pattern = checkItem(item, config)
        return (pattern != null) to pattern
    }

    /**
     * Gets all patterns for a restriction config.
     */
    fun getAllPatterns(config: RestrictionConfig): List<Pair<String, Boolean>> {
        val result = mutableListOf<Pair<String, Boolean>>()

        when (config.mode) {
            RestrictionMode.BLACKLIST -> {
                config.blacklist.forEach { result.add(it to true) }
            }
            RestrictionMode.WHITELIST -> {
                config.whitelist.forEach { result.add(it to false) }
            }
            RestrictionMode.NONE -> {}
        }

        config.stripOnExit.forEach { result.add("STRIP:$it" to true) }

        return result
    }

    /**
     * Validates a pattern string.
     */
    fun validatePattern(pattern: String): Result<ItemPattern> {
        val parsed = parsePattern(pattern)
        return if (parsed is ItemPattern.Invalid) {
            Result.failure(sh.pcx.ashlar.inventories.internal.util.LocalizedArgumentException(parsed.key, parsed.reason, *parsed.placeholders.toTypedArray()))
        } else {
            Result.success(parsed)
        }
    }

    /**
     * Clears the pattern cache.
     */
    fun clearCache() {
        patternCache.clear()
        Logging.debug { "Pattern cache cleared" }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Confiscation Vault Methods
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Gets all confiscated items for a player.
     */
    suspend fun getConfiscatedItems(playerUuid: UUID, limit: Int = 100): List<ConfiscatedItem> {
        return confiscationStorage.getItemsForPlayer(playerUuid, limit)
    }

    /**
     * Gets a specific confiscated item by ID.
     */
    suspend fun getConfiscatedItem(id: Long): ConfiscatedItem? {
        return confiscationStorage.getItemById(id)
    }

    /** Gives [player] their vault item [id], or all of them when null, as far as they fit; the rest stays. */
    suspend fun claimConfiscated(player: Player, id: Long? = null): ConfiscationVault.Claim = vault.claim(player, id)

    /** Finishes what a crash left half done between [player] and their vault; before the vault is shown or counted. */
    suspend fun settleConfiscations(player: Player) {
        if (::vault.isInitialized) vault.settle(player)
    }

    /**
     * Gets the count of confiscated items for a player.
     */
    suspend fun getConfiscatedItemCount(playerUuid: UUID): Int {
        return confiscationStorage.getCountForPlayer(playerUuid)
    }

    /**
     * Deletes a confiscated item without returning it.
     * For admin use only.
     */
    suspend fun deleteConfiscatedItem(id: Long): Boolean {
        return confiscationStorage.deleteItem(id)
    }

    /**
     * Deletes all confiscated items for a player.
     * For admin use only.
     */
    suspend fun deleteAllConfiscatedItems(playerUuid: UUID): Int {
        return confiscationStorage.deleteAllForPlayer(playerUuid)
    }

    /**
     * Cleans up old confiscated items.
     */
    suspend fun cleanupConfiscations(retentionDays: Int): Int {
        return confiscationStorage.cleanup(retentionDays)
    }
}
