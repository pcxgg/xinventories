package sh.pcx.ashlar.inventories.internal.import

import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.ImportGroup
import sh.pcx.ashlar.inventories.internal.model.ImportSource
import sh.pcx.ashlar.inventories.internal.model.ImportValidationResult
import sh.pcx.ashlar.inventories.internal.model.ImportedPlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.SafeObjectInput
import java.io.ByteArrayInputStream
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * Import source for MySQLPlayerDataBridge (MPDB, a closed-source premium plugin), table layout of
 * MPDB up to 4.9.2 as documented by HuskSync's MPDB migration guide; later versions changed their
 * data and are not known to work. No MPDB data or source was available: the tests use tables
 * built to that layout.
 *
 * MPDB syncs one inventory per player, so there is a single source group, [GROUP]. Its MySQL
 * database is read from `import-sources.mpdb` in config.yml (MPDB's own config is not read):
 * - `mpdb_inventory (player_uuid, player_name, inventory, armor, …)`
 * - `mpdb_enderchest (player_uuid, enderchest, …)`
 * - `mpdb_experience (player_uuid, exp, exp_lvl, total_exp, …)`
 *
 * MPDB encodes item arrays in its own Base64 format ("none" or empty for no items). They are
 * decoded by MPDB itself (its `getItemStackSerializer().fromBase64`), so MPDB must be installed
 * on the server running the import. Without it, Bukkit's object stream format is tried; that is a
 * guess, and records it cannot read are reported, not imported empty.
 */
class MpdbImportSource internal constructor(
    private val plugin: PluginContext,
    private val connect: (ImportDatabase) -> Connection,
    private val decodeItems: ((String) -> Array<ItemStack?>)?
) : ImportSource {

    constructor(plugin: PluginContext) : this(plugin, { it.connect(plugin) }, null)

    override val name: String = "MySQLPlayerDataBridge"
    override val id: String = "mpdb"

    internal data class Settings(
        val database: ImportDatabase,
        val inventoryTable: String,
        val enderChestTable: String,
        val experienceTable: String
    )

    internal fun settings(): Settings? {
        val section = plugin.plugin.config.getConfigurationSection("import-sources.mpdb") ?: return null
        val database = ImportDatabase.from(section) ?: return null
        return Settings(
            database,
            section.getString("inventory-table", "mpdb_inventory")!!,
            section.getString("ender-chest-table", "mpdb_enderchest")!!,
            section.getString("experience-table", "mpdb_experience")!!
        )
    }

    override val isAvailable: Boolean
        get() = settings() != null

    override val hasApiAccess: Boolean
        get() = mpdbSerializer() != null

    /** MPDB's item serializer, when MPDB is installed and enabled here. */
    private fun mpdbSerializer(): Any? {
        val mpdb = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME)?.takeIf { it.isEnabled } ?: return null
        return try {
            mpdb.javaClass.getMethod("getItemStackSerializer").invoke(mpdb)
        } catch (e: ReflectiveOperationException) {
            Logging.debug { "MySQLPlayerDataBridge's item serializer is not reachable: ${e.message}" }
            null
        }
    }

    /** Decodes one stored item array; empty for MPDB's "none". */
    private fun items(encoded: String?): Array<ItemStack?> {
        if (encoded.isNullOrBlank() || encoded == "none") return emptyArray()
        decodeItems?.let { return it(encoded) }
        mpdbSerializer()?.let { serializer ->
            @Suppress("UNCHECKED_CAST")
            return serializer.javaClass.getMethod("fromBase64", String::class.java).invoke(serializer, encoded) as Array<ItemStack?>
        }
        return decodeBukkitStream(encoded)
    }

    override fun getGroups(): List<ImportGroup> =
        listOf(ImportGroup(name = GROUP, worlds = emptySet(), isDefault = true))

    private fun <T> withDatabase(block: (Connection, Settings) -> T): T? {
        val settings = settings() ?: return null
        return connect(settings.database).use { block(it, settings) }
    }

    override fun getPlayers(): List<UUID> = try {
        withDatabase { conn, settings ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT player_uuid FROM ${settings.database.table(settings.inventoryTable)}").use { rs ->
                    buildList { while (rs.next()) runCatching { UUID.fromString(rs.getString(1)) }.onSuccess { add(it) } }
                }
            }
        }.orEmpty()
    } catch (e: Exception) {
        Logging.error("Failed to list MySQLPlayerDataBridge players", e)
        emptyList()
    }

    override fun getPlayerData(uuid: UUID, group: String, gameMode: GameMode?): ImportedPlayerData? {
        if (!group.equals(GROUP, ignoreCase = true)) return null
        return try {
            withDatabase { conn, settings -> read(conn, settings, uuid, gameMode) }
        } catch (e: Exception) {
            Logging.error("Failed to import MySQLPlayerDataBridge data of $uuid", e)
            null
        }
    }

    private fun read(conn: Connection, settings: Settings, uuid: UUID, gameMode: GameMode?): ImportedPlayerData? {
        val db = settings.database
        val inv = db.table(settings.inventoryTable)
        val ender = db.table(settings.enderChestTable)
        val xp = db.table(settings.experienceTable)
        val sql = "SELECT $inv.player_name, $inv.inventory, $inv.armor, $ender.enderchest, " +
            "$xp.exp, $xp.exp_lvl, $xp.total_exp FROM $inv " +
            "LEFT JOIN $ender ON $inv.player_uuid = $ender.player_uuid " +
            "LEFT JOIN $xp ON $inv.player_uuid = $xp.player_uuid " +
            "WHERE $inv.player_uuid = ?"
        return conn.prepareStatement(sql).use { stmt ->
            db.bindUuid(stmt, 1, uuid)
            stmt.executeQuery().use { rs -> if (rs.next()) toImported(rs, uuid, gameMode) else null }
        }
    }

    private fun toImported(rs: ResultSet, uuid: UUID, gameMode: GameMode?): ImportedPlayerData {
        val contents = items(rs.getString("inventory"))
        val mainInventory = mutableMapOf<Int, ItemStack>()
        var offhand: ItemStack? = null
        contents.forEachIndexed { slot, item ->
            if (item == null || item.type == Material.AIR || item.amount <= 0) return@forEachIndexed
            when (slot) {
                in 0..35 -> mainInventory[slot] = item
                OFFHAND_SLOT -> offhand = item
            }
        }
        val armor = items(rs.getString("armor")).withIndex()
            .filter { (slot, item) -> slot in 0..3 && item != null && item.type != Material.AIR }
            .associate { (slot, item) -> slot to item!! }
        val enderChest = items(rs.getString("enderchest")).withIndex()
            .filter { (slot, item) -> slot in 0..26 && item != null && item.type != Material.AIR }
            .associate { (slot, item) -> slot to item!! }

        val exp = rs.getDouble("exp").takeUnless { rs.wasNull() } ?: 0.0
        return ImportedPlayerData(
            uuid = uuid,
            playerName = rs.getString("player_name") ?: uuid.toString(),
            sourceGroup = GROUP,
            gameMode = gameMode ?: GameMode.SURVIVAL,
            mainInventory = mainInventory,
            armorInventory = armor,
            offhand = offhand,
            enderChest = enderChest,
            health = DEFAULT_HEALTH,
            maxHealth = DEFAULT_HEALTH,
            foodLevel = 20,
            saturation = 5.0f,
            exhaustion = 0.0f,
            // MPDB stores the progress into the level (0-1); larger values are not a fraction.
            experience = exp.toFloat().takeIf { it in 0f..1f } ?: 0f,
            level = rs.getInt("exp_lvl"),
            totalExperience = rs.getInt("total_exp"),
            potionEffects = emptyList(),
            balance = null,
            sourceTimestamp = Instant.now(),
            sourceId = id
        )
    }

    override fun getAllPlayerData(uuid: UUID): Map<String, ImportedPlayerData> =
        getPlayerData(uuid, GROUP, null)?.let { mapOf(GROUP to it) }.orEmpty()

    override fun validate(): ImportValidationResult {
        val settings = settings() ?: return ImportValidationResult(
            isValid = false,
            issues = listOf("No MySQLPlayerDataBridge database configured: set import-sources.mpdb in config.yml")
        )
        val warnings = mutableListOf<String>()
        if (decodeItems == null && !hasApiAccess) {
            warnings += "MySQLPlayerDataBridge is not installed here: its item format is unknown without it, so items " +
                "are read as Bukkit object streams, which may fail. Install MPDB on this server for the import."
        }
        return try {
            val players = getPlayers()
            if (players.isEmpty()) warnings += "No players found in ${settings.inventoryTable} (${settings.database})"
            ImportValidationResult(isValid = true, warnings = warnings, playerCount = players.size, groupCount = 1)
        } catch (e: Exception) {
            ImportValidationResult(
                isValid = false,
                issues = listOf("Cannot read MySQLPlayerDataBridge's database (${settings.database}): ${e.message}")
            )
        }
    }

    internal companion object {
        /** The one source group: MPDB keeps a single inventory per player. */
        const val GROUP = "mpdb"
        const val PLUGIN_NAME = "MySQLPlayerDataBridge"
        const val OFFHAND_SLOT = 40
        const val DEFAULT_HEALTH = 20.0

        /**
         * Bukkit's object stream: an int count, then each ItemStack (or null). Used only when MPDB
         * is not installed.
         */
        fun decodeBukkitStream(encoded: String): Array<ItemStack?> {
            // Another plugin's data: only the classes an item stream holds may be deserialized.
            SafeObjectInput.bukkitInput(ByteArrayInputStream(Base64.getMimeDecoder().decode(encoded))).use { input ->
                return Array(input.readInt()) { input.readObject() as ItemStack? }
            }
        }
    }
}
