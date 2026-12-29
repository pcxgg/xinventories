package sh.pcx.ashlar.inventories.internal.import

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.compat.PotionEffectCompat
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.model.ImportGroup
import sh.pcx.ashlar.inventories.internal.model.ImportSource
import sh.pcx.ashlar.inventories.internal.model.ImportValidationResult
import sh.pcx.ashlar.inventories.internal.model.ImportedPlayerData
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.sql.Connection
import java.time.Instant
import java.util.UUID

/**
 * Import source for HuskSync (William278), versions 3.0 to 4.1 (snapshot format versions 4 and 5),
 * Bukkit/Paper data only. Written from HuskSync's documented storage layout and open-source data
 * classes; no HuskSync code is used. It was not run against a real HuskSync database: the tests use
 * snapshots built to that layout.
 *
 * HuskSync syncs one inventory per player across the whole network, so there is a single source
 * group, [GROUP]. Its database (MySQL, MariaDB or PostgreSQL; not MongoDB) is read directly:
 * `import-sources.husksync` in config.yml, or, when its host is empty, HuskSync's own
 * `plugins/HuskSync/config.yml` (`database.credentials`, `database.table_names`).
 *
 * - `husksync_users (uuid, username)` and `husksync_user_data (version_uuid, player_uuid,
 *   timestamp, save_cause, pinned, data)`; the player's newest snapshot is imported.
 * - `data` is a JSON snapshot, Snappy-compressed when HuskSync's `compress_data` is on (default):
 *   `minecraft_version`, `platform_type`, `format_version` and a `data` map of serialized parts
 *   (`husksync:inventory`, `husksync:ender_chest`, `husksync:health`, `husksync:hunger`,
 *   `husksync:experience`, `husksync:game_mode`, `husksync:flight_status`,
 *   `husksync:potion_effects`, `husksync:attributes`).
 * - Inventory and ender chest are SNBT: `{items:{size:41,items:[…]},held_item_slot:…}` and
 *   `{size:27,items:[…]}`, one vanilla item compound per slot (index = slot unless it has `Slot`).
 *   Items go through Paper's `ItemStack.deserializeBytes`, which upgrades them from the data
 *   version of the snapshot's Minecraft version, so importing needs Paper.
 * - Format version 3 and older (HuskSync 2.x) is not read; HuskSync itself converts those.
 */
class HuskSyncImportSource internal constructor(
    private val plugin: PluginContext,
    private val connect: (ImportDatabase) -> Connection,
    private val decodeItem: (Map<String, Any>) -> ItemStack?,
    private val serverVersion: () -> String,
    private val serverDataVersion: () -> Int
) : ImportSource {

    constructor(plugin: PluginContext) : this(
        plugin,
        connect = { it.connect(plugin) },
        decodeItem = { tag ->
            ServerPlatform.bridge.itemFromBytes(Nbt.writeGzipped(tag)).takeUnless { it.type == Material.AIR || it.amount <= 0 }
        },
        serverVersion = { Bukkit.getBukkitVersion().substringBefore('-') },
        serverDataVersion = {
            @Suppress("DEPRECATION")
            Bukkit.getUnsafe().dataVersion
        }
    )

    override val name: String = "HuskSync"
    override val id: String = "husksync"

    /** HuskSync's database and table names, or null when neither config names a host. */
    internal data class Settings(val database: ImportDatabase, val usersTable: String, val userDataTable: String)

    internal fun settings(): Settings? {
        plugin.plugin.config.getConfigurationSection("import-sources.husksync")?.let { section ->
            ImportDatabase.from(section)?.let { database ->
                return Settings(
                    database,
                    section.getString("users-table", "husksync_users")!!,
                    section.getString("user-data-table", "husksync_user_data")!!
                )
            }
        }
        val file = File(plugin.plugin.dataFolder.parentFile, "HuskSync/config.yml")
        if (!file.isFile) return null
        val yaml = YamlConfiguration.loadConfiguration(file)
        val server = ImportDatabase.serverType(yaml.getString("database.type", "MYSQL")) ?: return null
        val credentials = yaml.getConfigurationSection("database.credentials") ?: return null
        val host = credentials.getString("host").orEmpty()
        if (host.isBlank()) return null
        return Settings(
            ImportDatabase(
                server,
                SqlServerConfig(
                    host = host,
                    port = credentials.getInt("port", 3306),
                    database = credentials.getString("database", "HuskSync")!!,
                    username = credentials.getString("username").orEmpty(),
                    password = credentials.getString("password").orEmpty(),
                    properties = credentials.getString("parameters").orEmpty().removePrefix("?")
                )
            ),
            yaml.getString("database.table_names.users", "husksync_users")!!,
            yaml.getString("database.table_names.user_data", "husksync_user_data")!!
        )
    }

    override val isAvailable: Boolean
        get() = settings() != null

    /** HuskSync has no API for reading other players' snapshots in bulk: the database is read. */
    override val hasApiAccess: Boolean = false

    override fun getGroups(): List<ImportGroup> =
        listOf(ImportGroup(name = GROUP, worlds = emptySet(), isDefault = true))

    private fun <T> withDatabase(block: (Connection, Settings) -> T): T? {
        val settings = settings() ?: return null
        return connect(settings.database).use { block(it, settings) }
    }

    override fun getPlayers(): List<UUID> = try {
        withDatabase { conn, settings ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT DISTINCT player_uuid FROM ${settings.database.table(settings.userDataTable)}").use { rs ->
                    buildList { while (rs.next()) runCatching { UUID.fromString(rs.getString(1)) }.onSuccess { add(it) } }
                }
            }
        }.orEmpty()
    } catch (e: Exception) {
        Logging.error("Failed to list HuskSync players", e)
        emptyList()
    }

    override fun getPlayerData(uuid: UUID, group: String, gameMode: GameMode?): ImportedPlayerData? {
        if (!group.equals(GROUP, ignoreCase = true)) return null
        return try {
            withDatabase { conn, settings -> readLatest(conn, settings, uuid, gameMode) }
        } catch (e: Exception) {
            Logging.error("Failed to import HuskSync data of $uuid", e)
            null
        }
    }

    private fun readLatest(conn: Connection, settings: Settings, uuid: UUID, gameMode: GameMode?): ImportedPlayerData? {
        val db = settings.database
        val name = conn.prepareStatement("SELECT username FROM ${db.table(settings.usersTable)} WHERE uuid = ?").use { stmt ->
            db.bindUuid(stmt, 1, uuid)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
        return conn.prepareStatement(
            "SELECT timestamp, data FROM ${db.table(settings.userDataTable)} WHERE player_uuid = ? " +
                "ORDER BY timestamp DESC LIMIT 1"
        ).use { stmt ->
            db.bindUuid(stmt, 1, uuid)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return null
                val timestamp = runCatching { rs.getTimestamp(1)?.toInstant() }.getOrNull()
                toImported(rs.getBytes(2), uuid, name ?: uuid.toString(), timestamp, gameMode)
            }
        }
    }

    /**
     * Converts one stored snapshot (the `data` column).
     *
     * @throws IllegalArgumentException when the snapshot is in a format this importer does not read
     */
    internal fun toImported(
        stored: ByteArray,
        uuid: UUID,
        playerName: String,
        timestamp: Instant?,
        gameMode: GameMode?
    ): ImportedPlayerData {
        val snapshot = readSnapshot(stored)
        val format = snapshot.get("format_version")?.asInt ?: 0
        require(format >= MIN_FORMAT_VERSION) {
            "snapshot format $format is from HuskSync 2.x; let HuskSync 3+ convert it first"
        }
        require(format <= MAX_FORMAT_VERSION) { "snapshot format $format is newer than this importer reads ($MAX_FORMAT_VERSION)" }
        val platform = snapshot.get("platform_type")?.asString.orEmpty()
        require(platform.equals("bukkit", ignoreCase = true)) { "snapshot is from a '$platform' server, not Bukkit" }

        val mcVersion = snapshot.get("minecraft_version")?.asString.orEmpty()
        val dataVersion = dataVersionFor(mcVersion)
        val data = snapshot.getAsJsonObject("data") ?: JsonObject()
        fun part(key: String): JsonObject? =
            data.get("husksync:$key")?.asString?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }

        val mainInventory = mutableMapOf<Int, ItemStack>()
        val armor = mutableMapOf<Int, ItemStack>()
        var offhand: ItemStack? = null
        data.get("husksync:inventory")?.asString?.let { text ->
            val root = Nbt.parseSnbt(text) as? Map<*, *> ?: error("inventory is not a compound")
            (root["items"] as? Map<*, *>)?.let { readItems(it, dataVersion) }?.forEach { (slot, item) ->
                when (slot) {
                    in 0..35 -> mainInventory[slot] = item
                    in 36..39 -> armor[slot - 36] = item // boots, leggings, chestplate, helmet
                    OFFHAND_SLOT -> offhand = item
                }
            }
        }
        val enderChest = data.get("husksync:ender_chest")?.asString?.let { text ->
            val root = Nbt.parseSnbt(text) as? Map<*, *> ?: error("ender chest is not a compound")
            readItems(root, dataVersion).filterKeys { it in 0..26 }
        }.orEmpty()

        val health = part("health")
        val hunger = part("hunger")
        val experience = part("experience")
        val mode = part("game_mode")
        val flight = part("flight_status")
        val maxHealth = part("attributes")?.getAsJsonArray("attributes")
            ?.map { it.asJsonObject }
            ?.firstOrNull { it.get("name")?.asString?.endsWith("max_health") == true }
            ?.let { (it.get("baseValue") ?: it.get("base_value"))?.asDouble }
            ?: health?.get("max_health")?.asDouble
            ?: DEFAULT_MAX_HEALTH
        val storedMode = mode?.get("game_mode")?.asString
            ?.let { runCatching { GameMode.valueOf(it.uppercase()) }.getOrNull() }

        return ImportedPlayerData(
            uuid = uuid,
            playerName = playerName,
            sourceGroup = GROUP,
            gameMode = gameMode ?: storedMode ?: GameMode.SURVIVAL,
            mainInventory = mainInventory,
            armorInventory = armor,
            offhand = offhand,
            enderChest = enderChest,
            health = health?.get("health")?.asDouble ?: DEFAULT_MAX_HEALTH,
            maxHealth = maxHealth,
            foodLevel = hunger?.get("food_level")?.asInt ?: 20,
            saturation = hunger?.get("saturation")?.asFloat ?: 5.0f,
            exhaustion = hunger?.get("exhaustion")?.asFloat ?: 0.0f,
            experience = experience?.get("exp_progress")?.asFloat ?: 0.0f,
            level = experience?.get("exp_level")?.asInt ?: 0,
            totalExperience = experience?.get("total_experience")?.asInt ?: 0,
            potionEffects = potionEffects(data.get("husksync:potion_effects")?.asString),
            balance = null,
            sourceTimestamp = timestamp,
            sourceId = id,
            metadata = mapOf("minecraft_version" to mcVersion, "format_version" to format.toString()),
            // 3.x kept flight in the game mode part, 3.3+ in its own.
            isFlying = (flight ?: mode)?.get("is_flying")?.asBoolean ?: false,
            allowFlight = (flight ?: mode)?.get("allow_flight")?.asBoolean ?: false
        )
    }

    /** The snapshot JSON: plain when HuskSync's compression was off, Snappy otherwise. */
    private fun readSnapshot(stored: ByteArray): JsonObject {
        val plain = stored.firstOrNull { !it.toInt().toChar().isWhitespace() } == '{'.code.toByte()
        val bytes = if (plain) stored else SnappyDecoder.decompress(stored)
        return JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
    }

    /**
     * The data version items of a snapshot from Minecraft [mcVersion] are in: this server's own
     * when the snapshot comes from the same version, else the release's from [DATA_VERSIONS].
     */
    private fun dataVersionFor(mcVersion: String): Int {
        if (mcVersion == serverVersion()) return serverDataVersion()
        return DATA_VERSIONS[mcVersion] ?: throw IllegalArgumentException(
            "snapshot is from Minecraft $mcVersion, whose item data version this importer does not know; " +
                "import it on a $mcVersion server, or let HuskSync on ${serverVersion()} save the player once first"
        )
    }

    /** `{size, items:[…]}` into slot to item; empty compounds and unreadable items are skipped. */
    private fun readItems(compound: Map<*, *>, dataVersion: Int): Map<Int, ItemStack> {
        val list = compound["items"] as? NbtList ?: return emptyMap()
        val result = mutableMapOf<Int, ItemStack>()
        list.items.forEachIndexed { index, entry ->
            @Suppress("UNCHECKED_CAST")
            val tag = entry as? Map<String, Any> ?: return@forEachIndexed
            if (tag.isEmpty() || tag["id"] == null) return@forEachIndexed
            val slot = (tag["Slot"] as? Number)?.toInt() ?: index
            val item = LinkedHashMap(tag).apply {
                remove("Slot")
                putIfAbsent("DataVersion", dataVersion)
            }
            try {
                decodeItem(item)?.let { result.putIfAbsent(slot, it) }
            } catch (e: Throwable) {
                Logging.warning("Skipping an unreadable HuskSync item (${tag["id"]}): ${e.message}")
            }
        }
        return result
    }

    private fun potionEffects(text: String?): List<PotionEffect> {
        if (text.isNullOrBlank()) return emptyList()
        return try {
            JsonParser.parseString(text).asJsonArray.mapNotNull { element ->
                val effect = element.asJsonObject
                val type = effect.get("type")?.asString?.let { PotionEffectCompat.getByName(it) } ?: return@mapNotNull null
                PotionEffect(
                    type,
                    effect.get("duration")?.asInt ?: 0,
                    effect.get("amplifier")?.asInt ?: 0,
                    effect.get("is_ambient")?.asBoolean ?: false,
                    effect.get("show_particles")?.asBoolean ?: true,
                    effect.get("has_icon")?.asBoolean ?: true
                )
            }
        } catch (e: Exception) {
            Logging.warning("Skipping unreadable HuskSync potion effects: ${e.message}")
            emptyList()
        }
    }

    override fun getAllPlayerData(uuid: UUID): Map<String, ImportedPlayerData> =
        getPlayerData(uuid, GROUP, null)?.let { mapOf(GROUP to it) }.orEmpty()

    override fun validate(): ImportValidationResult {
        val settings = settings() ?: return ImportValidationResult(
            isValid = false,
            issues = listOf(
                "No HuskSync database configured: set import-sources.husksync in config.yml, " +
                    "or keep plugins/HuskSync/config.yml (MySQL, MariaDB or PostgreSQL)"
            )
        )
        if (!ServerPlatform.bridge.supportsItemBytes) {
            return ImportValidationResult(
                isValid = false,
                issues = listOf("Importing HuskSync items needs a Paper server (${ServerPlatform.kind.displayName} cannot read them)")
            )
        }
        return try {
            val players = getPlayers()
            ImportValidationResult(
                isValid = true,
                warnings = if (players.isEmpty()) listOf("No HuskSync snapshots found in ${settings.database}") else emptyList(),
                playerCount = players.size,
                groupCount = 1
            )
        } catch (e: Exception) {
            ImportValidationResult(isValid = false, issues = listOf("Cannot read HuskSync's database (${settings.database}): ${e.message}"))
        }
    }

    internal companion object {
        /** The one source group: HuskSync keeps a single inventory per player. */
        const val GROUP = "husksync"

        const val MIN_FORMAT_VERSION = 4
        const val MAX_FORMAT_VERSION = 5
        const val OFFHAND_SLOT = 40
        const val DEFAULT_MAX_HEALTH = 20.0

        /** Item data versions of the releases HuskSync 3.0-4.1 ran on (minecraft.wiki "Data version"). */
        val DATA_VERSIONS = mapOf(
            "1.16.5" to 2586,
            "1.17" to 2724, "1.17.1" to 2730,
            "1.18" to 2860, "1.18.1" to 2865, "1.18.2" to 2975,
            "1.19" to 3105, "1.19.1" to 3117, "1.19.2" to 3120, "1.19.3" to 3218, "1.19.4" to 3337,
            "1.20" to 3463, "1.20.1" to 3465, "1.20.2" to 3578, "1.20.3" to 3698, "1.20.4" to 3700,
            "1.20.5" to 3837, "1.20.6" to 3839,
            "1.21" to 3953, "1.21.1" to 3955, "1.21.2" to 4080, "1.21.3" to 4082, "1.21.4" to 4189,
            "1.21.5" to 4325, "1.21.6" to 4435, "1.21.7" to 4438, "1.21.8" to 4440
        )
    }
}
