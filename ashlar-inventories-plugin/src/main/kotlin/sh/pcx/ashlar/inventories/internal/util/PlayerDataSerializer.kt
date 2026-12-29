package sh.pcx.ashlar.inventories.internal.util

import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryContents
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import sh.pcx.ashlar.inventories.internal.model.PlayerAdvancements
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.PlayerStatistics
import sh.pcx.ashlar.inventories.internal.serializer.AdvancementSerializer
import sh.pcx.ashlar.inventories.internal.serializer.RecipeSerializer
import sh.pcx.ashlar.inventories.internal.serializer.StatisticsSerializer
import org.bukkit.GameMode
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import java.time.Instant
import java.util.UUID

/**
 * Serializes and deserializes complete PlayerData for storage.
 */
object PlayerDataSerializer {

    /**
     * Serializes PlayerData to a YAML configuration section, its items in [itemFormat].
     */
    fun toYaml(data: PlayerData, section: ConfigurationSection, itemFormat: ItemFormat = ItemCodec.writeFormat) {
        section.set("format-version", RECORD_FORMAT_VERSION)
        section.set("item-format", itemFormat.id)
        section.set("uuid", data.uuid.toString())
        section.set("player-name", data.playerName)
        section.set("group", data.group)
        section.set("gamemode", data.gameMode.name)
        section.set("timestamp", data.timestamp.toEpochMilli())

        // State
        section.set("health", data.health)
        section.set("max-health", data.maxHealth)
        section.set("food-level", data.foodLevel)
        section.set("saturation", data.saturation.toDouble())
        section.set("exhaustion", data.exhaustion.toDouble())
        section.set("experience", data.experience.toDouble())
        section.set("level", data.level)
        section.set("total-experience", data.totalExperience)

        // Inventories: item maps, or one byte-format string per section
        if (itemFormat == ItemFormat.PAPER_BYTES) {
            fun bytes(items: Map<Int, ItemStack>) =
                InventorySerializer.serializeInventoryMap(items, strict = true, format = itemFormat).ifEmpty { null }
            section.set("inventory.main", bytes(data.mainInventory))
            section.set("inventory.armor", bytes(data.armorInventory))
            section.set("inventory.offhand", data.offhand?.let { bytes(mapOf(0 to it)) })
            section.set("inventory.ender-chest", bytes(data.enderChest))
        } else {
            section.set("inventory.main", InventorySerializer.inventoryToYamlMap(data.mainInventory))
            section.set("inventory.armor", InventorySerializer.inventoryToYamlMap(data.armorInventory))
            section.set("inventory.offhand", data.offhand?.serialize())
            section.set("inventory.ender-chest", InventorySerializer.inventoryToYamlMap(data.enderChest))
        }

        // Potion effects
        section.set("potion-effects", PotionSerializer.serializeEffects(data.potionEffects))

        // Economy balances
        if (data.balances.isNotEmpty()) {
            val balancesSection = section.createSection("balances")
            data.balances.forEach { (group, balance) ->
                balancesSection.set(group, balance)
            }
        }

        // Version for sync
        section.set("version", data.version)

        // Statistics (optional - only if present)
        data.statistics?.let { stats ->
            if (stats.isNotEmpty()) {
                val statsSection = section.createSection("statistics")
                stats.statistics.forEach { (key, value) ->
                    statsSection.set(key, value)
                }
            }
        }

        // Advancements (optional - only if present)
        data.advancements?.let { advs ->
            if (advs.isNotEmpty()) {
                section.set("advancements", AdvancementSerializer.serializeToList(advs))
            }
        }

        // Recipes (optional - only if present)
        data.recipes?.let { recs ->
            if (recs.isNotEmpty()) {
                section.set("recipes", RecipeSerializer.serializeToList(recs))
            }
        }

        // PWI-style player state
        section.set("is-flying", data.isFlying)
        section.set("allow-flight", data.allowFlight)
        data.displayName?.let { section.set("display-name", it) }
        section.set("fall-distance", data.fallDistance.toDouble())
        section.set("fire-ticks", data.fireTicks)
        section.set("maximum-air", data.maximumAir)
        section.set("remaining-air", data.remainingAir)

        if (data.extra.isNotEmpty()) section.set("extra", data.extra)
    }

    /**
     * Deserializes PlayerData from a YAML configuration section.
     * Returns null when the section is not readable player data; see [fromYamlStrict] for callers
     * that must tell "unreadable" from "absent".
     */
    fun fromYaml(section: ConfigurationSection): PlayerData? {
        return try {
            fromYamlStrict(section)
        } catch (e: Exception) {
            Logging.error("Failed to deserialize player data from YAML", e)
            null
        }
    }

    /**
     * Deserializes PlayerData from a YAML configuration section, throwing when the section is not
     * valid player data. Items that cannot be read individually are skipped and counted in
     * [PlayerData.unreadableItems]; everything else that fails fails the whole read.
     */
    fun fromYamlStrict(section: ConfigurationSection): PlayerData {
        val uuid = section.getString("uuid")?.let { UUID.fromString(it) }
            ?: throw IllegalStateException("player data has no uuid")
        val playerName = section.getString("player-name")
            ?: throw IllegalStateException("player data has no player-name")
        val group = section.getString("group")
            ?: throw IllegalStateException("player data has no group")
        val gameMode = section.getString("gamemode")?.let {
            try { GameMode.valueOf(it) } catch (e: Exception) { GameMode.SURVIVAL }
        } ?: GameMode.SURVIVAL

        return readYaml(section, PlayerData(uuid, playerName, group, gameMode))
    }

    /**
     * Deserializes PlayerData from a YAML configuration section with default values.
     * Used when the section might not contain uuid/group/gamemode fields.
     */
    fun fromYamlSection(
        section: ConfigurationSection,
        defaultUuid: UUID,
        defaultGroup: String,
        defaultGameMode: GameMode
    ): PlayerData? {
        return try {
            val uuid = section.getString("uuid")?.let { UUID.fromString(it) } ?: defaultUuid
            val playerName = section.getString("player-name") ?: "Unknown"
            val group = section.getString("group") ?: defaultGroup
            val gameMode = section.getString("gamemode")?.let {
                try { GameMode.valueOf(it) } catch (e: Exception) { defaultGameMode }
            } ?: defaultGameMode

            readYaml(section, PlayerData(uuid, playerName, group, gameMode))
        } catch (e: Exception) {
            Logging.error("Failed to deserialize player data from YAML section", e)
            null
        }
    }

    /** Fills [data] from [section]; shared by every YAML entry point. Throws on malformed data. */
    @Suppress("UNCHECKED_CAST")
    private fun readYaml(section: ConfigurationSection, data: PlayerData): PlayerData {
        data.formatVersion = section.getInt("format-version", 1)
        data.storedItemFormat = itemFormatOf(section.getString("item-format"))
        data.timestamp = section.getLong("timestamp", System.currentTimeMillis())
            .let { Instant.ofEpochMilli(it) }

        // State
        data.health = section.getDouble("health", 20.0)
        data.maxHealth = section.getDouble("max-health", 20.0)
        data.foodLevel = section.getInt("food-level", 20)
        data.saturation = section.getDouble("saturation", 5.0).toFloat()
        data.exhaustion = section.getDouble("exhaustion", 0.0).toFloat()
        data.experience = section.getDouble("experience", 0.0).toFloat()
        data.level = section.getInt("level", 0)
        data.totalExperience = section.getInt("total-experience", 0)

        // Inventories. A key that is present but is not a section (or a byte-format string) is
        // corrupt, not empty.
        val unreadable: (Exception) -> Unit = { data.unreadableItems++ }
        data.mainInventory.putAll(readInventory(section, "inventory.main", unreadable))
        data.armorInventory.putAll(readInventory(section, "inventory.armor", unreadable))
        data.enderChest.putAll(readInventory(section, "inventory.ender-chest", unreadable))
        try {
            val offhand = section.get("inventory.offhand")
            data.offhand = if (offhand is String) {
                InventorySerializer.deserializeItemStack(offhand, strict = true)
            } else {
                InventorySerializer.mapToItemStack(inventorySection(section, "inventory.offhand"))
            }
        } catch (e: ItemFormatUnavailableException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Failed to deserialize the offhand item (slot dropped)", e)
            data.unreadableItems++
        }

        // Potion effects
        val effectsList = section.getList("potion-effects") as? List<Map<String, Any>>
        data.potionEffects.addAll(PotionSerializer.deserializeEffects(effectsList))

        // Economy balances
        section.getConfigurationSection("balances")?.let { balancesSection ->
            balancesSection.getKeys(false).forEach { groupName ->
                data.balances[groupName] = balancesSection.getDouble(groupName)
            }
        }

        // Version for sync
        data.version = section.getLong("version", 0)

        // Statistics (optional)
        section.getConfigurationSection("statistics")?.let { statsSection ->
            val statsMap = statsSection.getKeys(false).associateWith { key ->
                statsSection.getInt(key)
            }
            if (statsMap.isNotEmpty()) {
                data.statistics = PlayerStatistics(statsMap)
            }
        }

        // Advancements (optional)
        section.getStringList("advancements").takeIf { it.isNotEmpty() }?.let { advList ->
            data.advancements = AdvancementSerializer.deserializeFromList(advList)
        }

        // Recipes (optional)
        section.getStringList("recipes").takeIf { it.isNotEmpty() }?.let { recList ->
            data.recipes = RecipeSerializer.deserializeFromList(recList)
        }

        // PWI-style player state
        data.isFlying = section.getBoolean("is-flying", false)
        data.allowFlight = section.getBoolean("allow-flight", false)
        data.displayName = section.getString("display-name")
        data.fallDistance = section.getDouble("fall-distance", 0.0).toFloat()
        data.fireTicks = section.getInt("fire-ticks", 0)
        data.maximumAir = section.getInt("maximum-air", 300)
        data.remainingAir = section.getInt("remaining-air", 300)

        // A section once saved and re-read; a plain map when set in memory.
        (section.get("extra")?.let { plain(it) } as? Map<*, *>)?.forEach { (key, value) ->
            if (key != null && value != null) data.extra[key.toString()] = value
        }

        return data
    }

    /** An inventory section: item maps, or a byte-format string. */
    private fun readInventory(
        section: ConfigurationSection,
        path: String,
        unreadable: (Exception) -> Unit
    ): Map<Int, ItemStack> {
        val raw = section.get(path)
        if (raw is String) return InventorySerializer.deserializeInventoryMap(raw, strict = true, unreadable)
        return InventorySerializer.yamlMapToInventory(inventorySection(section, path), unreadable)
    }

    /**
     * The item format a record names; BUKKIT when it names none (before 1.3.0). A format this
     * version does not know means items it cannot read: the record is not readable here.
     */
    private fun itemFormatOf(id: String?): ItemFormat {
        if (id.isNullOrBlank()) return ItemFormat.BUKKIT
        return ItemFormat.fromId(id)
            ?: error("record uses item format '$id', which this version of Ashlar Inventories does not know")
    }

    /** A section's values as plain maps and lists, all the way down. */
    private fun plainValues(section: ConfigurationSection): Map<String, Any> =
        section.getValues(false).mapValues { (_, value) -> plain(value) }

    @Suppress("UNCHECKED_CAST")
    private fun plain(value: Any): Any = when (value) {
        is ConfigurationSection -> plainValues(value)
        is Map<*, *> -> (value as Map<Any?, Any?>).entries
            .filter { it.value != null }
            .associate { it.key.toString() to plain(it.value!!) }
        is List<*> -> value.filterNotNull().map { plain(it) }
        else -> value
    }

    /** [extra] as a YAML document for the SQL `extra` column; "" when empty. */
    fun extraToString(extra: Map<String, Any>): String {
        if (extra.isEmpty()) return ""
        val yaml = YamlConfiguration()
        extra.forEach { (key, value) -> yaml.set(key, value) }
        return yaml.saveToString()
    }

    /** The `extra` column back as a map. */
    fun extraFromString(value: String?): Map<String, Any> {
        if (value.isNullOrBlank()) return emptyMap()
        val yaml = YamlConfiguration()
        yaml.loadFromString(value)
        return plainValues(yaml)
    }

    /**
     * The values of an inventory section, null when the key is absent or an empty map. Throws when
     * the key holds something that is not a section (a truncated or hand-edited file).
     */
    private fun inventorySection(section: ConfigurationSection, path: String): Map<String, Any>? {
        section.getConfigurationSection(path)?.let { return it.getValues(false) }
        val raw = section.get(path) ?: return null
        // A map set in memory (not yet saved and re-read) is not turned into a section.
        if (raw is Map<*, *>) {
            val values = raw.entries.filter { it.value != null }.associate { it.key.toString() to it.value!! }
            return values.ifEmpty { null }
        }
        error("'$path' is not an inventory section (${raw::class.simpleName})")
    }

    /**
     * Serializes PlayerData to a map for SQL storage, its items in [itemFormat].
     */
    fun toSqlMap(data: PlayerData, itemFormat: ItemFormat = ItemCodec.writeFormat): Map<String, Any?> {
        return mapOf(
            "uuid" to data.uuid.toString(),
            "player_name" to data.playerName,
            "group_name" to data.group,
            // The key column: the gamemode for gamemode-separated groups, COMBINED_SLOT otherwise.
            "gamemode" to (data.storageGameMode?.name ?: COMBINED_SLOT),
            // The gamemode the player was actually in (differs from the key for combined entries).
            "actual_gamemode" to data.gameMode.name,
            "timestamp" to data.timestamp.toEpochMilli(),
            "health" to data.health,
            "max_health" to data.maxHealth,
            "food_level" to data.foodLevel,
            "saturation" to data.saturation,
            "exhaustion" to data.exhaustion,
            "experience" to data.experience,
            "level" to data.level,
            "total_experience" to data.totalExperience,
            // Strict: a failed serialization must fail the save, never store an empty inventory.
            "main_inventory" to
                InventorySerializer.serializeInventoryMap(data.mainInventory, strict = true, itemFormat),
            "armor_inventory" to
                InventorySerializer.serializeInventoryMap(data.armorInventory, strict = true, itemFormat),
            "offhand" to InventorySerializer.serializeItemStack(data.offhand, strict = true, itemFormat),
            "ender_chest" to InventorySerializer.serializeInventoryMap(data.enderChest, strict = true, itemFormat),
            "potion_effects" to PotionSerializer.serializeEffectsToString(data.potionEffects),
            "balances" to serializeBalancesMap(data.balances),
            "version" to data.version,
            "statistics" to (data.statistics?.let { StatisticsSerializer.serializeToString(it) } ?: ""),
            "advancements" to (data.advancements?.let { AdvancementSerializer.serializeToString(it) } ?: ""),
            "recipes" to (data.recipes?.let { RecipeSerializer.serializeToString(it) } ?: ""),
            // PWI-style player state
            "is_flying" to data.isFlying,
            "allow_flight" to data.allowFlight,
            "display_name" to (data.displayName ?: ""),
            "fall_distance" to data.fallDistance,
            "fire_ticks" to data.fireTicks,
            "maximum_air" to data.maximumAir,
            "remaining_air" to data.remainingAir,
            "format_version" to RECORD_FORMAT_VERSION,
            "item_format" to itemFormat.id,
            "extra" to extraToString(data.extra)
        )
    }

    /**
     * Serializes economy balances to JSON string.
     */
    private fun serializeBalancesMap(balances: Map<String, Double>): String {
        if (balances.isEmpty()) return ""
        return balances.entries.joinToString(";") { "${it.key}=${it.value}" }
    }

    /**
     * Deserializes economy balances from JSON string.
     */
    private fun deserializeBalancesMap(str: String?): Map<String, Double> {
        if (str.isNullOrEmpty()) return emptyMap()
        return str.split(";")
            .filter { it.contains("=") }
            .associate {
                val parts = it.split("=", limit = 2)
                parts[0] to (parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0)
            }
    }

    /**
     * Deserializes PlayerData from SQL row data.
     * Returns null when the row is not readable player data; see [fromSqlMapStrict].
     */
    fun fromSqlMap(row: Map<String, Any?>): PlayerData? {
        return try {
            fromSqlMapStrict(row)
        } catch (e: Exception) {
            Logging.error("Failed to deserialize player data from SQL", e)
            null
        }
    }

    /**
     * Deserializes PlayerData from SQL row data, throwing when the row is not valid player data.
     * Items that cannot be read individually are skipped and counted in
     * [PlayerData.unreadableItems]; an inventory column that cannot be read at all fails the read.
     */
    fun fromSqlMapStrict(row: Map<String, Any?>): PlayerData {
        run {
            val uuid = (row["uuid"] as? String)?.let { UUID.fromString(it) }
                ?: throw IllegalStateException("player data row has no uuid")
            val playerName = row["player_name"] as? String
                ?: throw IllegalStateException("player data row has no player_name")
            val group = row["group_name"] as? String
                ?: throw IllegalStateException("player data row has no group_name")
            val slot = row["gamemode"] as? String
            val combined = slot == COMBINED_SLOT
            val gameModeName = if (combined) row["actual_gamemode"] as? String else slot
            val gameMode = gameModeName?.let {
                try { GameMode.valueOf(it) } catch (e: Exception) { GameMode.SURVIVAL }
            } ?: GameMode.SURVIVAL

            val data = PlayerData(uuid, playerName, group, gameMode)
            data.combined = combined
            data.formatVersion = (row["format_version"] as? Number)?.toInt() ?: 1
            data.storedItemFormat = itemFormatOf(row["item_format"] as? String)

            data.timestamp = (row["timestamp"] as? Number)?.toLong()
                ?.let { Instant.ofEpochMilli(it) } ?: Instant.now()

            data.health = (row["health"] as? Number)?.toDouble() ?: 20.0
            data.maxHealth = (row["max_health"] as? Number)?.toDouble() ?: 20.0
            data.foodLevel = (row["food_level"] as? Number)?.toInt() ?: 20
            data.saturation = (row["saturation"] as? Number)?.toFloat() ?: 5.0f
            data.exhaustion = (row["exhaustion"] as? Number)?.toFloat() ?: 0.0f
            data.experience = (row["experience"] as? Number)?.toFloat() ?: 0.0f
            data.level = (row["level"] as? Number)?.toInt() ?: 0
            data.totalExperience = (row["total_experience"] as? Number)?.toInt() ?: 0

            val mainInv = row["main_inventory"] as? String ?: ""
            val armorInv = row["armor_inventory"] as? String ?: ""
            val offhandStr = row["offhand"] as? String ?: ""
            val enderInv = row["ender_chest"] as? String ?: ""
            val effectsStr = row["potion_effects"] as? String ?: ""

            val unreadable: (Exception) -> Unit = { data.unreadableItems++ }
            data.mainInventory.putAll(InventorySerializer.deserializeInventoryMap(mainInv, strict = true, unreadable))
            data.armorInventory.putAll(InventorySerializer.deserializeInventoryMap(armorInv, strict = true, unreadable))
            data.offhand = try {
                InventorySerializer.deserializeItemStack(offhandStr, strict = true)
            } catch (e: ItemFormatUnavailableException) {
                throw e
            } catch (e: Exception) {
                Logging.error("Failed to deserialize the offhand item (slot dropped)", e)
                data.unreadableItems++
                null
            }
            data.enderChest.putAll(InventorySerializer.deserializeInventoryMap(enderInv, strict = true, unreadable))
            data.potionEffects.addAll(PotionSerializer.deserializeEffectsFromString(effectsStr))

            // Economy balances
            val balancesStr = row["balances"] as? String
            data.balances.putAll(deserializeBalancesMap(balancesStr))

            // Version for sync
            data.version = (row["version"] as? Number)?.toLong() ?: 0

            // Statistics (optional)
            val statsStr = row["statistics"] as? String
            if (!statsStr.isNullOrBlank()) {
                data.statistics = StatisticsSerializer.deserializeFromString(statsStr)
            }

            // Advancements (optional)
            val advsStr = row["advancements"] as? String
            if (!advsStr.isNullOrBlank()) {
                data.advancements = AdvancementSerializer.deserializeFromString(advsStr)
            }

            // Recipes (optional)
            val recsStr = row["recipes"] as? String
            if (!recsStr.isNullOrBlank()) {
                data.recipes = RecipeSerializer.deserializeFromString(recsStr)
            }

            // PWI-style player state (optional - backwards compatible with older DBs)
            data.isFlying = sqlFlag(row["is_flying"])
            data.allowFlight = sqlFlag(row["allow_flight"])
            val displayNameStr = row["display_name"] as? String
            data.displayName = if (displayNameStr.isNullOrBlank()) null else displayNameStr
            data.fallDistance = (row["fall_distance"] as? Number)?.toFloat() ?: 0.0f
            data.fireTicks = (row["fire_ticks"] as? Number)?.toInt() ?: 0
            data.maximumAir = (row["maximum_air"] as? Number)?.toInt() ?: 300
            data.remainingAir = (row["remaining_air"] as? Number)?.toInt() ?: 300

            data.extra.putAll(extraFromString(row["extra"] as? String))

            return data
        }
    }

    /**
     * A flag column: a boolean (MySQL and PostgreSQL drivers) or 0/1 (SQLite, older rows).
     * Before 1.3.0 a boolean was compared with 1 and so always read as false.
     */
    private fun sqlFlag(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toInt() == 1
        else -> false
    }

    /**
     * Serializes a PlayerInventorySnapshot to YAML string.
     */
    fun snapshotToYamlString(snapshot: PlayerInventorySnapshot): String {
        val yaml = YamlConfiguration()
        val data = PlayerData.fromSnapshot(snapshot)
        toYaml(data, yaml)
        return yaml.saveToString()
    }

    /**
     * Deserializes a PlayerInventorySnapshot from YAML string.
     */
    fun snapshotFromYamlString(yamlString: String): PlayerInventorySnapshot? {
        return try {
            val yaml = YamlConfiguration()
            yaml.loadFromString(yamlString)
            fromYaml(yaml)?.toSnapshot()
        } catch (e: Exception) {
            Logging.error("Failed to parse snapshot from YAML string", e)
            null
        }
    }

    /**
     * Layout version written with every record (`format-version` / `format_version`).
     *
     * 1: every release before 1.3.0 (no marker). 2: 1.3.0, which added the record's item format
     * (`item-format`) and the open-ended `extra` map. New per-record state goes into `extra` (or
     * into a new column with a default) and does not change this number; it changes only when the
     * meaning of something already stored changes, and a reader then knows which rule applies.
     */
    const val RECORD_FORMAT_VERSION = 2

    /**
     * Name of the storage slot shared by every gamemode of a group that does not separate
     * gamemode inventories: the `<group>_DEFAULT.yml` file and the SQL `gamemode` key column.
     */
    const val COMBINED_SLOT = "DEFAULT"

    /**
     * The key under which loadAllPlayerData reports an entry: `<group>_<GAMEMODE>`, or
     * `<group>_DEFAULT` for the combined slot.
     */
    fun slotKey(data: PlayerData): String = "${data.group}_${data.storageGameMode?.name ?: COMBINED_SLOT}"

    /**
     * Creates a cache key for player data. A null gamemode is the group's combined slot.
     */
    fun cacheKey(uuid: UUID, group: String, gameMode: GameMode?): String {
        return if (gameMode != null) {
            "${uuid}_${group}_${gameMode.name}"
        } else {
            "${uuid}_${group}"
        }
    }

    /**
     * Parses a cache key back to components.
     */
    fun parseCacheKey(key: String): Triple<UUID, String, GameMode?>? {
        return try {
            val parts = key.split("_")
            if (parts.size < 2) return null

            val uuid = UUID.fromString(parts[0])
            val group = parts[1]
            val gameMode = if (parts.size > 2) {
                try { GameMode.valueOf(parts[2]) } catch (e: Exception) { null }
            } else null

            Triple(uuid, group, gameMode)
        } catch (e: Exception) {
            null
        }
    }
}
