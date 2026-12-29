package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.model.TemporaryGroupAssignment
import org.bukkit.GameMode
import java.time.Instant
import java.util.UUID

/**
 * Interface for all storage backends.
 * All operations are suspending functions to support async execution.
 */
interface Storage {

    /**
     * Initializes the storage backend.
     * Called once when the plugin enables.
     */
    suspend fun initialize()

    /**
     * Shuts down the storage backend.
     * Called when the plugin disables.
     */
    suspend fun shutdown()

    /**
     * Saves player data.
     *
     * @param data The player data to save
     * @return true if successful
     */
    suspend fun savePlayerData(data: PlayerData): Boolean

    /**
     * Writes [data] only when its slot holds no record, or one with a lower version: a record that
     * this or another server saved after [data] was made is never replaced by it. Used for saves
     * replayed from the pending-writes journal after a restart, which may be older than what a
     * server of the network wrote meanwhile.
     *
     * The default reads the stored record and compares before writing (enough for storage one
     * server owns, such as YAML); the SQL backends make the write itself conditional.
     *
     * @return [ConditionalSaveResult.Written], or [ConditionalSaveResult.NotNewer] when storage holds
     *   the same version or a newer one (nothing was written)
     * @throws Exception when storage could not be read or written: nothing is known to be written
     */
    suspend fun savePlayerDataIfNewer(data: PlayerData): ConditionalSaveResult {
        when (val current = loadPlayerDataResult(data.uuid, data.group, data.storageGameMode)) {
            is LoadResult.Found ->
                if (current.data.version >= data.version) return ConditionalSaveResult.NotNewer(current.data.version)
            LoadResult.Missing -> Unit
            // A corrupt record that was copied to quarantine may be replaced; anything else may not.
            is LoadResult.Failed -> if (current.quarantinedTo == null) {
                throw IllegalStateException("the stored record could not be read to compare versions", current.error)
            }
        }
        if (!savePlayerData(data)) throw IllegalStateException("$name storage did not take the save")
        return ConditionalSaveResult.Written
    }

    /**
     * Loads player data for a specific group and gamemode.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode (null = default/combined)
     * @return PlayerData or null if not found
     */
    suspend fun loadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData?

    /**
     * Loads player data like [loadPlayerData] but tells a missing entry from one that could not be
     * read. Callers that act on the answer (apply it to a player, save over it) must use this.
     */
    suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult =
        loadPlayerData(uuid, group, gameMode)?.let { LoadResult.Found(it) } ?: LoadResult.Missing

    /**
     * The record of [uuid] in [group] saved most recently, whichever slot holds it (the combined
     * slot or a gamemode's): what "the player's last inventory in the group" means for a group
     * that separates gamemodes, or whose settings are not known. Unlike asking for the combined
     * slot ([loadPlayerDataResult] with no gamemode), it is not the old per-gamemode fallback of a
     * group that keeps one inventory, and the record keeps the slot it was saved in.
     */
    suspend fun loadNewestInGroupResult(uuid: UUID, group: String): LoadResult =
        loadPlayerDataResult(uuid, group, null)

    /**
     * Loads all player data for a specific player across all groups.
     *
     * @param uuid Player UUID
     * @return Map of group name to PlayerData
     */
    suspend fun loadAllPlayerData(uuid: UUID): Map<String, PlayerData>

    /**
     * Loads every record of a player like [loadAllPlayerData], also naming the records that exist
     * but could not be read. Anything that copies, converts or reports on all records must use this.
     */
    suspend fun loadAllPlayerDataResult(uuid: UUID): AllPlayerDataResult =
        AllPlayerDataResult(loadAllPlayerData(uuid))

    /**
     * Deletes player data for a specific group and gamemode.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode (null = all gamemodes in group)
     * @return true if any data was deleted
     */
    suspend fun deletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean

    /**
     * Deletes all player data for a player.
     *
     * @param uuid Player UUID
     * @return Number of entries deleted
     */
    suspend fun deleteAllPlayerData(uuid: UUID): Int

    /**
     * Checks if player data exists.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode
     * @return true if data exists
     */
    suspend fun hasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean

    /**
     * Gets all unique player UUIDs in storage.
     *
     * @return Set of player UUIDs
     */
    suspend fun getAllPlayerUUIDs(): Set<UUID>

    /**
     * The UUID stored with [name] (the player name saved in the records, case-insensitive), the
     * most recently saved one when several players used it; null when no record has that name.
     * Reads storage only: never a web lookup. Implementations without an index may scan.
     */
    suspend fun findPlayerUuid(name: String): UUID? = null

    /**
     * Every player name stored with the records, per player and name, with the time the newest
     * record carrying it was saved. Read once at startup, off the server thread, to fill the
     * in-memory name index ([sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex]). Implementations
     * without an index may scan.
     */
    suspend fun loadPlayerNames(): List<StoredPlayerName> = emptyList()

    /**
     * Gets all groups that have data for a player.
     *
     * @param uuid Player UUID
     * @return Set of group names
     */
    suspend fun getPlayerGroups(uuid: UUID): Set<String>

    /**
     * Saves multiple player data entries in a batch.
     * Default implementation calls savePlayerData for each entry.
     *
     * @param dataList List of player data to save
     * @return Number of entries successfully saved
     */
    suspend fun savePlayerDataBatch(dataList: List<PlayerData>): Int {
        var count = 0
        for (data in dataList) {
            if (savePlayerData(data)) count++
        }
        return count
    }

    /**
     * Gets the total number of stored entries.
     *
     * @return Entry count
     */
    suspend fun getEntryCount(): Int

    /**
     * Gets the storage size in bytes (approximate).
     *
     * @return Size in bytes, or -1 if unknown
     */
    suspend fun getStorageSize(): Long

    /**
     * Checks if the storage backend is healthy/connected.
     *
     * @return true if healthy
     */
    suspend fun isHealthy(): Boolean

    /**
     * Gets the name of this storage type.
     */
    val name: String

    /**
     * Copies every player data record, as stored, to a place of its own (a folder, a database
     * file, a table) and returns where. Used before rewriting records in bulk.
     *
     * @throws Exception when the copy cannot be made; nothing must be rewritten then
     */
    suspend fun backupPlayerData(): String =
        throw UnsupportedOperationException("$name storage cannot back up its records")

    /**
     * Writes the items of [data], a record as loaded, again in [format], only if the stored record
     * is still the one [data] was read from (same version and timestamp): a save that came in
     * meanwhile is newer and is kept. Nothing else in the record changes.
     *
     * @return true if the record was rewritten, false if it changed or is gone
     */
    suspend fun rewriteItemFormat(data: PlayerData, format: ItemFormat): Boolean =
        throw UnsupportedOperationException("$name storage cannot rewrite records")

    // ═══════════════════════════════════════════════════════════════════
    // Inventory Version Storage
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Saves an inventory version.
     *
     * @param version The version to save
     * @return true if successful
     */
    suspend fun saveVersion(version: InventoryVersion): Boolean

    /**
     * Loads versions for a player.
     *
     * @param playerUuid Player UUID
     * @param group Optional group filter (null = all groups)
     * @param limit Maximum number of versions to return
     * @return List of versions, ordered by timestamp descending
     */
    suspend fun loadVersions(playerUuid: UUID, group: String?, limit: Int): List<InventoryVersion>

    /**
     * Loads a specific version by ID.
     *
     * @param versionId The version ID
     * @return The version, or null if not found
     */
    suspend fun loadVersion(versionId: String): InventoryVersion?

    /**
     * Deletes a specific version.
     *
     * @param versionId The version ID to delete
     * @return true if deleted
     */
    suspend fun deleteVersion(versionId: String): Boolean

    /**
     * Deletes all versions older than the specified timestamp.
     *
     * @param olderThan Delete versions before this timestamp
     * @return Number of versions deleted
     */
    suspend fun pruneVersions(olderThan: Instant): Int

    // ═══════════════════════════════════════════════════════════════════
    // Death Record Storage
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Saves a death record.
     *
     * @param record The death record to save
     * @return true if successful
     */
    suspend fun saveDeathRecord(record: DeathRecord): Boolean

    /**
     * Loads death records for a player.
     *
     * @param playerUuid Player UUID
     * @param limit Maximum number of records to return
     * @return List of death records, ordered by timestamp descending
     */
    suspend fun loadDeathRecords(playerUuid: UUID, limit: Int): List<DeathRecord>

    /**
     * Loads a specific death record by ID.
     *
     * @param deathId The death record ID
     * @return The death record, or null if not found
     */
    suspend fun loadDeathRecord(deathId: String): DeathRecord?

    /**
     * Deletes a specific death record.
     *
     * @param deathId The death record ID to delete
     * @return true if deleted
     */
    suspend fun deleteDeathRecord(deathId: String): Boolean

    /**
     * Deletes all death records older than the specified timestamp.
     *
     * @param olderThan Delete records before this timestamp
     * @return Number of records deleted
     */
    suspend fun pruneDeathRecords(olderThan: Instant): Int

    // ═══════════════════════════════════════════════════════════════════
    // Temporary Group Assignment Storage
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Saves a temporary group assignment.
     *
     * @param assignment The assignment to save
     * @return true if successful
     */
    suspend fun saveTempGroupAssignment(assignment: TemporaryGroupAssignment): Boolean

    /**
     * Loads a temporary group assignment for a player.
     *
     * @param playerUuid Player UUID
     * @return The assignment, or null if not found
     */
    suspend fun loadTempGroupAssignment(playerUuid: UUID): TemporaryGroupAssignment?

    /**
     * Loads all temporary group assignments.
     *
     * @return List of all assignments
     */
    suspend fun loadAllTempGroupAssignments(): List<TemporaryGroupAssignment>

    /**
     * Deletes a temporary group assignment.
     *
     * @param playerUuid Player UUID
     * @return true if deleted
     */
    suspend fun deleteTempGroupAssignment(playerUuid: UUID): Boolean

    /**
     * Deletes all expired temporary group assignments.
     *
     * @return Number of assignments deleted
     */
    suspend fun pruneExpiredTempGroups(): Int
}

/** A player name stored with a player's records, and when the newest record with it was saved. */
data class StoredPlayerName(val uuid: UUID, val name: String, val savedAt: Long)
