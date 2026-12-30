package sh.pcx.ashlar.inventories.internal.model

import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryContents
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import sh.pcx.ashlar.inventories.internal.compat.AttributeCompat
import sh.pcx.ashlar.inventories.internal.serializer.AdvancementSerializer
import sh.pcx.ashlar.inventories.internal.serializer.RecipeSerializer
import sh.pcx.ashlar.inventories.internal.serializer.StatisticsSerializer
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import java.time.Instant
import java.util.UUID

/**
 * Internal mutable player data representation.
 * Used for storage and manipulation before converting to immutable snapshots.
 */
class PlayerData(
    val uuid: UUID,
    var playerName: String,
    var group: String,
    var gameMode: GameMode
) {
    // Inventory contents
    val mainInventory: MutableMap<Int, ItemStack> = mutableMapOf()
    val armorInventory: MutableMap<Int, ItemStack> = mutableMapOf()
    var offhand: ItemStack? = null
    val enderChest: MutableMap<Int, ItemStack> = mutableMapOf()

    // Player state
    var health: Double = 20.0
    var maxHealth: Double = 20.0
    var foodLevel: Int = 20
    var saturation: Float = 5.0f
    var exhaustion: Float = 0.0f
    var experience: Float = 0.0f
    var level: Int = 0
    var totalExperience: Int = 0
    val potionEffects: MutableList<PotionEffect> = mutableListOf()

    // PWI-style player state
    var isFlying: Boolean = false
    var allowFlight: Boolean = false
    var displayName: String? = null
    var fallDistance: Float = 0.0f
    var fireTicks: Int = 0
    var maximumAir: Int = 300
    var remainingAir: Int = 300

    /**
     * True when this entry occupies the group's single combined slot, i.e. the group does not keep
     * one inventory per gamemode. [gameMode] then only records the gamemode the player was in when
     * the data was captured; it is not part of the storage key. Set by StorageService on every save
     * and by the storage backends on load.
     */
    var combined: Boolean = false

    /** The gamemode component of this entry's storage and cache key; null is the combined slot. */
    val storageGameMode: GameMode?
        get() = if (combined) null else gameMode

    /**
     * Number of items that were stored for this entry but could not be read back when it was
     * loaded (unknown material, broken meta). Not persisted. Non-zero means saving this object
     * would drop those items from storage for good, so the storage layer keeps a copy of the raw
     * record first (see AbstractStorage.loadPlayerDataResult).
     */
    var unreadableItems: Int = 0

    // Metadata
    var timestamp: Instant = Instant.now()
    var dirty: Boolean = false

    /**
     * Record layout this entry was read with (PlayerDataSerializer.RECORD_FORMAT_VERSION when it
     * was created here; 1 for records written before 1.3.0). Saving always writes the current one.
     */
    var formatVersion: Int = PlayerDataSerializer.RECORD_FORMAT_VERSION

    /**
     * Item format of the stored record this entry was read from; null for an entry that has not
     * been stored. Saving writes the configured format (ItemCodec.writeFormat), whatever this is.
     */
    var storedItemFormat: ItemFormat? = null

    /**
     * Further state kept per group and gamemode, by key, stored with the record without a schema
     * change: values are strings, numbers, booleans, lists and maps of those (YAML types). Keys
     * this version does not know are kept as they are and written back.
     */
    val extra: MutableMap<String, Any> = linkedMapOf()

    // Version tracking for cross-server sync conflict detection
    // Increment on each save for conflict resolution
    var version: Long = 0

    /**
     * The version of the save the items in this record come from. The same as [version] but for a
     * record whose last save changed something else only (a balance): that one names the save its
     * items are from in [extra]. A server running 1.3 writes the note back as it found it, so it
     * counts only for the version it was written with.
     */
    val itemsVersion: Long
        get() {
            val note = extra[ITEMS_NOTE] as? Map<*, *> ?: return version
            val record = (note["record"] as? Number)?.toLong()
            return if (record == version) (note["items"] as? Number)?.toLong() ?: version else version
        }

    /**
     * Set before a save that leaves the items as they were read: the save then keeps saying how old
     * they are. Taken by the save that stamps the record (StorageService).
     */
    var keepsItemsOf: Long? = null

    // Per-group economy balances
    // Map of group name to balance - used when separateEconomy is enabled per group
    val balances: MutableMap<String, Double> = mutableMapOf()

    // Per-group player statistics (opt-in)
    // Stored as a map of statistic keys to values
    var statistics: PlayerStatistics? = null

    // Per-group player advancements (opt-in)
    // Stored as a set of completed advancement keys
    var advancements: PlayerAdvancements? = null

    // Per-group discovered recipes (opt-in)
    // Stored as a set of recipe keys
    var recipes: Set<String>? = null

    /** A copy that can be changed without changing this one, which the cache may hold. */
    fun copy(): PlayerData = PlayerData(uuid, playerName, group, gameMode).also { to ->
        mainInventory.forEach { (slot, item) -> to.mainInventory[slot] = item.clone() }
        armorInventory.forEach { (slot, item) -> to.armorInventory[slot] = item.clone() }
        to.offhand = offhand?.clone()
        enderChest.forEach { (slot, item) -> to.enderChest[slot] = item.clone() }
        to.health = health
        to.maxHealth = maxHealth
        to.foodLevel = foodLevel
        to.saturation = saturation
        to.exhaustion = exhaustion
        to.experience = experience
        to.level = level
        to.totalExperience = totalExperience
        to.potionEffects.addAll(potionEffects)
        to.isFlying = isFlying
        to.allowFlight = allowFlight
        to.displayName = displayName
        to.fallDistance = fallDistance
        to.fireTicks = fireTicks
        to.maximumAir = maximumAir
        to.remainingAir = remainingAir
        to.combined = combined
        to.unreadableItems = unreadableItems
        to.timestamp = timestamp
        to.dirty = dirty
        to.formatVersion = formatVersion
        to.storedItemFormat = storedItemFormat
        to.extra.putAll(extra)
        to.version = version
        to.keepsItemsOf = keepsItemsOf
        to.balances.putAll(balances)
        to.statistics = statistics
        to.advancements = advancements
        to.recipes = recipes
    }

    /** Total number of items (stack amounts) in the main, armor and offhand slots. */
    fun itemCount(): Int =
        mainInventory.values.sumOf { it.amount } + armorInventory.values.sumOf { it.amount } + (offhand?.amount ?: 0)

    /**
     * Clears all inventory contents.
     */
    fun clearInventory() {
        mainInventory.clear()
        armorInventory.clear()
        offhand = null
        enderChest.clear()
        dirty = true
    }

    /**
     * Clears all potion effects.
     */
    fun clearEffects() {
        potionEffects.clear()
        dirty = true
    }

    /**
     * Resets player state to defaults.
     */
    fun resetState() {
        health = 20.0
        maxHealth = 20.0
        foodLevel = 20
        saturation = 5.0f
        exhaustion = 0.0f
        experience = 0.0f
        level = 0
        totalExperience = 0
        potionEffects.clear()
        statistics = null
        advancements = null
        recipes = null
        isFlying = false
        allowFlight = false
        displayName = null
        fallDistance = 0.0f
        fireTicks = 0
        maximumAir = 300
        remainingAir = 300
        dirty = true
    }

    /**
     * Loads data from a player's current state.
     */
    @Suppress("UnstableApiUsage")
    fun loadFromPlayer(player: Player) {
        playerName = player.name
        gameMode = player.gameMode

        // Main inventory
        mainInventory.clear()
        for (i in 0..35) {
            player.inventory.getItem(i)?.let { item ->
                if (!item.type.isAir) {
                    mainInventory[i] = item.clone()
                }
            }
        }

        // Armor
        armorInventory.clear()
        player.inventory.armorContents.forEachIndexed { index, item ->
            item?.let {
                if (!it.type.isAir) {
                    armorInventory[index] = it.clone()
                }
            }
        }

        // Offhand
        offhand = player.inventory.itemInOffHand.let {
            if (it.type.isAir) null else it.clone()
        }

        // Ender chest
        enderChest.clear()
        for (i in 0 until player.enderChest.size) {
            player.enderChest.getItem(i)?.let { item ->
                if (!item.type.isAir) {
                    enderChest[i] = item.clone()
                }
            }
        }

        // State
        health = player.health
        // The base value: modifiers (armor, effects, other plugins) are reapplied by their sources,
        // and restoring a modified value as the base would add them again on every switch.
        maxHealth = AttributeCompat.getMaxHealth(player)?.baseValue ?: 20.0
        foodLevel = player.foodLevel
        saturation = player.saturation
        exhaustion = player.exhaustion
        experience = player.exp
        level = player.level
        totalExperience = player.totalExperience

        // Effects
        potionEffects.clear()
        potionEffects.addAll(player.activePotionEffects)

        // PWI-style player state
        isFlying = player.isFlying
        allowFlight = player.allowFlight
        displayName = player.displayName
        fallDistance = player.fallDistance
        fireTicks = player.fireTicks
        maximumAir = player.maximumAir
        remainingAir = player.remainingAir

        // Note: Statistics, advancements, and recipes are loaded separately
        // via loadFromPlayerExtended() when their respective settings are enabled.
        // This is to avoid performance impact when these features are disabled.

        timestamp = Instant.now()
        dirty = false
    }

    /**
     * Loads extended player data (statistics, advancements, recipes) based on settings.
     * This is separate from loadFromPlayer() for performance reasons.
     */
    fun loadFromPlayerExtended(player: Player, settings: sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings) {
        if (settings.saveStatistics) {
            statistics = StatisticsSerializer.collectFromPlayer(player)
        }

        if (settings.saveAdvancements) {
            advancements = AdvancementSerializer.collectFromPlayer(player)
        }

        if (settings.saveRecipes) {
            recipes = RecipeSerializer.collectFromPlayer(player)
        }

        ExtraPlayerState.capture(player, settings, extra)
    }

    /**
     * Applies this data to a player.
     */
    @Suppress("UnstableApiUsage")
    fun applyToPlayer(player: Player, settings: sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings) {
        // Apply inventory only if save-inventory is enabled
        if (settings.saveInventory) {
            // Clear current inventory
            player.inventory.clear()

            // Apply main inventory
            mainInventory.forEach { (slot, item) ->
                player.inventory.setItem(slot, item.clone())
            }

            // Apply armor
            val armorContents = arrayOfNulls<ItemStack>(4)
            armorInventory.forEach { (slot, item) ->
                armorContents[slot] = item.clone()
            }
            player.inventory.setArmorContents(armorContents)

            // Apply offhand
            player.inventory.setItemInOffHand(offhand?.clone())
        }

        // Apply ender chest if enabled
        if (settings.saveEnderChest) {
            player.enderChest.clear()
            enderChest.forEach { (slot, item) ->
                player.enderChest.setItem(slot, item.clone())
            }
        }

        // Attributes before health: health is clamped to the restored maximum
        ExtraPlayerState.applyAttributes(player, settings, extra)

        // Apply state based on settings
        if (settings.saveHealth) {
            val maxHealthAttr = AttributeCompat.getMaxHealth(player)
            if (maxHealthAttr != null) {
                maxHealthAttr.baseValue = maxHealth
            }
            val most = AttributeCompat.getMaxHealth(player)?.value ?: 20.0
            // Saved at the moment of a death (its record, or a quit from the death screen): set to 0, a
            // living player would die again and drop what they were just given.
            player.health = if (health <= 0 && !player.isDead) most else health.coerceIn(0.0, most)
        }

        if (settings.saveHunger) {
            player.foodLevel = foodLevel
        }

        if (settings.saveSaturation) {
            player.saturation = saturation
        }

        if (settings.saveExhaustion) {
            player.exhaustion = exhaustion
        }

        if (settings.saveExperience) {
            player.exp = experience
            player.level = level
            player.totalExperience = totalExperience
        }

        if (settings.savePotionEffects) {
            // Clear existing effects
            player.activePotionEffects.forEach { effect ->
                player.removePotionEffect(effect.type)
            }
            // Apply saved effects
            potionEffects.forEach { effect ->
                player.addPotionEffect(effect)
            }
        }

        if (settings.saveGameMode) {
            player.gameMode = gameMode
        }

        // Apply statistics if enabled and saved
        if (settings.saveStatistics && statistics != null) {
            StatisticsSerializer.applyToPlayer(player, statistics!!)
        }

        // Apply advancements if enabled and saved
        if (settings.saveAdvancements && advancements != null) {
            AdvancementSerializer.applyToPlayer(player, advancements!!)
        }

        // Apply recipes if enabled and saved
        if (settings.saveRecipes && recipes != null) {
            RecipeSerializer.applyToPlayer(player, recipes!!)
        }

        // Apply PWI-style player state
        if (settings.saveAllowFlight) {
            player.allowFlight = allowFlight
        }

        if (settings.saveFlying) {
            // Only set flying if player is allowed to fly
            if (player.allowFlight || settings.saveAllowFlight && allowFlight) {
                player.isFlying = isFlying
            }
        }

        if (settings.saveDisplayName && displayName != null) {
            player.setDisplayName(displayName)
        }

        if (settings.saveFallDistance) {
            player.fallDistance = fallDistance
        }

        if (settings.saveFireTicks) {
            player.fireTicks = fireTicks
        }

        if (settings.saveMaximumAir) {
            player.maximumAir = maximumAir
        }

        if (settings.saveRemainingAir) {
            player.remainingAir = remainingAir.coerceAtMost(player.maximumAir)
        }

        ExtraPlayerState.apply(player, settings, extra)
    }

    /**
     * Converts to an immutable snapshot.
     */
    fun toSnapshot(): PlayerInventorySnapshot = PlayerInventorySnapshot(
        uuid = uuid,
        playerName = playerName,
        group = group,
        gameMode = gameMode,
        contents = InventoryContents(
            main = mainInventory.mapValues { it.value.clone() },
            armor = armorInventory.mapValues { it.value.clone() },
            offhand = offhand?.clone(),
            enderChest = enderChest.mapValues { it.value.clone() }
        ),
        health = health,
        maxHealth = maxHealth,
        foodLevel = foodLevel,
        saturation = saturation,
        exhaustion = exhaustion,
        experience = experience,
        level = level,
        totalExperience = totalExperience,
        potionEffects = potionEffects.toList(),
        timestamp = timestamp
    )

    /**
     * Loads data from a snapshot.
     */
    fun loadFromSnapshot(snapshot: PlayerInventorySnapshot) {
        playerName = snapshot.playerName
        group = snapshot.group
        gameMode = snapshot.gameMode

        mainInventory.clear()
        snapshot.contents.main.forEach { (slot, item) ->
            mainInventory[slot] = item.clone()
        }

        armorInventory.clear()
        snapshot.contents.armor.forEach { (slot, item) ->
            armorInventory[slot] = item.clone()
        }

        offhand = snapshot.contents.offhand?.clone()

        enderChest.clear()
        snapshot.contents.enderChest.forEach { (slot, item) ->
            enderChest[slot] = item.clone()
        }

        health = snapshot.health
        maxHealth = snapshot.maxHealth
        foodLevel = snapshot.foodLevel
        saturation = snapshot.saturation
        exhaustion = snapshot.exhaustion
        experience = snapshot.experience
        level = snapshot.level
        totalExperience = snapshot.totalExperience

        potionEffects.clear()
        potionEffects.addAll(snapshot.potionEffects)

        timestamp = snapshot.timestamp
        dirty = false
    }

    companion object {
        /** The key in [extra] behind [itemsVersion]. */
        const val ITEMS_NOTE = "items-of"

        /**
         * Creates PlayerData from a player's current state.
         */
        fun fromPlayer(player: Player, group: String): PlayerData {
            return PlayerData(
                uuid = player.uniqueId,
                playerName = player.name,
                group = group,
                gameMode = player.gameMode
            ).also { it.loadFromPlayer(player) }
        }

        /**
         * Creates PlayerData from a snapshot.
         */
        fun fromSnapshot(snapshot: PlayerInventorySnapshot): PlayerData {
            return PlayerData(
                uuid = snapshot.uuid,
                playerName = snapshot.playerName,
                group = snapshot.group,
                gameMode = snapshot.gameMode
            ).also { it.loadFromSnapshot(snapshot) }
        }

        /**
         * Creates empty PlayerData.
         */
        fun empty(uuid: UUID, playerName: String, group: String, gameMode: GameMode): PlayerData {
            return PlayerData(uuid, playerName, group, gameMode)
        }
    }
}
