package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.TemporaryGroupAssignment
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.bukkit.GameMode
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.sql.SQLException
import java.sql.SQLNonTransientConnectionException
import java.sql.SQLTransientConnectionException
import java.util.UUID

/**
 * Abstract base class for storage implementations.
 * Provides common functionality and error handling.
 */
abstract class AbstractStorage(
    protected val plugin: PluginContext
) : Storage {

    protected var initialized = false

    override suspend fun initialize() {
        if (initialized) {
            Logging.warning("Storage already initialized")
            return
        }

        try {
            doInitialize()
            initialized = true
            Logging.info("$name storage initialized successfully")
        } catch (e: Exception) {
            // One line: the caller says what happens next (StorageService retries for as long as
            // storage cannot be reached, which would repeat a stack trace every attempt).
            Logging.warning("Failed to initialize $name storage: ${e.message}")
            Logging.debug { "Storage initialization failure: ${e.stackTraceToString()}" }
            throw e
        }
    }

    override suspend fun shutdown() {
        if (!initialized) return

        try {
            doShutdown()
            initialized = false
            Logging.info("$name storage shut down")
        } catch (e: Exception) {
            Logging.error("Error shutting down $name storage", e)
        }
    }

    override suspend fun savePlayerData(data: PlayerData): Boolean {
        if (!initialized) {
            Logging.warning("Cannot save: storage not initialized")
            return false
        }

        return try {
            doSavePlayerData(data)
            Logging.debug { "Saved data for ${data.uuid} in group ${data.group}" }
            true
        } catch (e: Exception) {
            Logging.error("Failed to save player data for ${data.uuid}", e)
            false
        }
    }

    override suspend fun loadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? =
        loadPlayerDataResult(uuid, group, gameMode).dataOrNull

    override suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult =
        loadResult(uuid, group, gameMode, newestInGroup = false)

    override suspend fun loadNewestInGroupResult(uuid: UUID, group: String): LoadResult =
        loadResult(uuid, group, null, newestInGroup = true)

    /** Whether [error] is a connection that broke or was not to be had (SQLSTATE class 08), not an answer. */
    private fun lostConnection(error: Throwable): Boolean = generateSequence(error) { it.cause }.take(8).any {
        it is SQLTransientConnectionException || it is SQLNonTransientConnectionException || (it as? SQLException)?.sqlState?.startsWith("08") == true
    }

    /**
     * Loads (uuid, group, gameMode); with no gamemode, the combined slot, or when that is empty
     * the newest per-gamemode entry: the old data of a group that keeps one inventory
     * ([newestInGroup] false, see [loadLegacyCombined]), or simply the newest record of a group
     * that separates gamemodes ([newestInGroup] true, see [loadNewestInGroupResult]).
     */
    private suspend fun loadResult(uuid: UUID, group: String, gameMode: GameMode?, newestInGroup: Boolean): LoadResult {
        val slot = gameMode?.name ?: if (newestInGroup) "newest slot" else "combined slot"
        if (!initialized) {
            Logging.warning("Cannot load: storage not initialized")
            return LoadResult.Failed(IllegalStateException("$name storage is not initialized"))
        }

        // The slot the data was actually read from (a legacy per-gamemode entry for the fallback).
        var sourceSlot = gameMode
        val data = try {
            if (newestInGroup) {
                doLoadGroupEntries(uuid, group).maxByOrNull { it.timestamp }?.also { if (!it.combined) sourceSlot = it.gameMode }
            } else {
                doLoadPlayerData(uuid, group, gameMode)
                    ?: if (gameMode == null) loadLegacyCombined(uuid, group)?.also { sourceSlot = it.gameMode } else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A read its caller gave up on (StorageService stops waiting once storage is marked
            // lost) failed after it was cancelled: nobody acts on it, so it is not reported.
            currentCoroutineContext().ensureActive()
            if (lostConnection(e)) {
                // Nothing is wrong with the record. StorageService asks whether storage still answers and reports that.
                Logging.warning("The inventory of $uuid in group '$group' ($slot) was not read: the connection to $name storage broke (${e.message?.lineSequence()?.first()})")
                return LoadResult.Failed(e)
            }
            val quarantined = if (e is CorruptRecordException) quarantine(uuid, group, gameMode) else null
            Logging.severe(
                "Could not read the inventory of $uuid in group '$group' ($slot) from $name storage: " +
                    "${e.message}. It is treated as unreadable, not as empty: nothing will be applied to " +
                    "the player or saved over it." + (quarantined?.let { " A copy of the record is in $it." } ?: "")
            )
            Logging.error("Load failure details for $uuid in group '$group'", e)
            return LoadResult.Failed(e, quarantined)
        }

        Logging.debug { "Loaded data for $uuid in group $group: ${data != null}" }
        if (data == null) return LoadResult.Missing

        if (data.unreadableItems > 0 && !ServerPlatform.bridge.supportsItemBytes) {
            // Paper and Folia write an item in a form Spigot does not read, in the bukkit format too: a
            // server moved to Spigot, or one Spigot in a Paper network, would empty every inventory it opens.
            Logging.severe(
                "${data.unreadableItems} item(s) in the inventory of $uuid in group '$group' ($slot) could not be read. Spigot " +
                    "cannot read what a Paper or Folia server saved, so the whole record is left as it is: nothing will be " +
                    "applied to the player or saved over it. Run this server on Paper, as the one that saved it."
            )
            return LoadResult.Failed(CorruptRecordException("${data.unreadableItems} item(s) Spigot cannot read"))
        }
        if (data.unreadableItems > 0) {
            // The readable part is usable, but the next save writes it back without the unreadable
            // items. Keep the raw record before that can happen.
            val quarantined = quarantine(uuid, group, sourceSlot)
            if (quarantined == null) {
                // Without a copy, applying the readable part and saving it back would lose the
                // unreadable items for good. Treat the record as unreadable instead.
                Logging.severe(
                    "${data.unreadableItems} item(s) in the inventory of $uuid in group '$group' ($slot) could " +
                        "not be read, and the original record could NOT be copied to quarantine (see the " +
                        "errors above). The whole record is treated as unreadable: nothing will be applied " +
                        "to the player or saved over it."
                )
                return LoadResult.Failed(
                    CorruptRecordException(
                        "${data.unreadableItems} unreadable item(s) and the record could not be quarantined"
                    )
                )
            }
            Logging.severe(
                "${data.unreadableItems} item(s) in the inventory of $uuid in group '$group' ($slot) could " +
                    "not be read and are left out. The original record was copied to $quarantined."
            )
            return LoadResult.Found(data, quarantined)
        }
        return LoadResult.Found(data)
    }

    /**
     * Copies the raw record of (uuid, group, slot) to the quarantine folder, returning the copy, or
     * null when there was nothing to copy or the copy failed. Never throws.
     */
    private suspend fun quarantine(uuid: UUID, group: String, gameMode: GameMode?): File? {
        return try {
            val target = File(
                File(File(File(plugin.plugin.dataFolder, "data"), "quarantine"), uuid.toString()),
                "${group.replace(Regex("[^a-zA-Z0-9_-]"), "_")}_${gameMode?.name ?: "DEFAULT"}-" +
                    "${QUARANTINE_STAMP.format(LocalDateTime.now())}.yml"
            )
            if (!doQuarantineRecord(uuid, group, gameMode, target)) return null
            // A record that keeps failing (every retry of a switch) is copied once.
            val prefix = target.name.substringBeforeLast('-').substringBeforeLast('-').substringBeforeLast('-')
            val bytes = target.readBytes()
            target.parentFile.listFiles()
                ?.firstOrNull { it != target && it.name.startsWith("$prefix-") && it.readBytes().contentEquals(bytes) }
                ?.let { earlier ->
                    target.delete()
                    return earlier
                }
            target
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Failed to copy the unreadable record of $uuid in group '$group' to quarantine", e)
            null
        }
    }

    /**
     * Writes the raw stored record of (uuid, group, slot) to [target] (a YAML file whose parent may
     * not exist yet), byte for byte where the backend allows. Returns false if there is no record.
     */
    protected abstract suspend fun doQuarantineRecord(uuid: UUID, group: String, gameMode: GameMode?, target: File): Boolean

    /** Writes a raw SQL row (column name to value, as stored) to [target] as YAML. */
    protected fun writeQuarantineRow(row: Map<String, Any?>, target: File) {
        val yaml = YamlConfiguration()
        yaml.set("quarantined-from", "$name row, columns as stored")
        row.forEach { (column, value) -> if (value != null) yaml.set(column, value) }
        target.parentFile?.mkdirs()
        yaml.save(target)
    }

    /**
     * Combined-slot fallback for data written before 1.3.0.
     *
     * Older versions saved a group that does not separate gamemode inventories under the player's
     * gamemode at save time (`<group>_SURVIVAL.yml`, a SURVIVAL row, ...) but loaded it from the
     * combined slot, which was never written. When the combined slot is empty, the group's
     * per-gamemode entries are therefore the only copies of the player's inventory.
     *
     * Rule: the most recently saved entry wins (it is the inventory the player last held in the
     * group); on equal timestamps SURVIVAL, CREATIVE, ADVENTURE, SPECTATOR in that order. The entry
     * is returned as a combined entry, so the next save writes the combined slot, which from then
     * on takes precedence. The per-gamemode entries are left in place untouched.
     *
     * Only for a group that keeps one inventory: a group that separates gamemodes has no combined
     * slot by design, and asks [loadNewestInGroupResult] instead (whose log line would otherwise
     * claim the group keeps one inventory for all gamemodes).
     */
    private suspend fun loadLegacyCombined(uuid: UUID, group: String): PlayerData? {
        val legacy = doLoadGroupEntries(uuid, group).filter { !it.combined }
        val chosen = legacy.sortedWith(
            compareByDescending<PlayerData> { it.timestamp }
                .thenBy { LEGACY_GAMEMODE_ORDER.indexOf(it.gameMode) }
        ).firstOrNull() ?: return null

        Logging.info(
            "Group '$group' keeps one inventory for all gamemodes but $uuid only has data saved per " +
                "gamemode (${legacy.joinToString { it.gameMode.name }}); using the most recent " +
                "(${chosen.gameMode.name}, saved ${chosen.timestamp})"
        )
        chosen.combined = true
        return chosen
    }

    override suspend fun loadAllPlayerData(uuid: UUID): Map<String, PlayerData> =
        loadAllPlayerDataResult(uuid).data

    override suspend fun loadAllPlayerDataResult(uuid: UUID): AllPlayerDataResult {
        if (!initialized) {
            Logging.warning("Cannot load: storage not initialized")
            return AllPlayerDataResult(emptyMap(), mapOf("*" to IllegalStateException("$name storage is not initialized")))
        }

        val result = try {
            doLoadAllPlayerData(uuid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Failed to load all player data for $uuid", e)
            return AllPlayerDataResult(emptyMap(), mapOf("*" to e))
        }
        result.failures.forEach { (record, error) ->
            Logging.severe("Could not read the record $record of $uuid from $name storage: ${error.message}")
        }
        Logging.debug { "Loaded ${result.data.size} groups for $uuid" }
        return result
    }

    override suspend fun deletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        if (!initialized) {
            Logging.warning("Cannot delete: storage not initialized")
            return false
        }

        return try {
            val deleted = doDeletePlayerData(uuid, group, gameMode)
            Logging.debug { "Deleted data for $uuid in group $group: $deleted" }
            deleted
        } catch (e: Exception) {
            Logging.error("Failed to delete player data for $uuid", e)
            false
        }
    }

    override suspend fun deleteAllPlayerData(uuid: UUID): Int {
        if (!initialized) {
            Logging.warning("Cannot delete: storage not initialized")
            return 0
        }

        return try {
            val count = doDeleteAllPlayerData(uuid)
            Logging.debug { "Deleted $count entries for $uuid" }
            count
        } catch (e: Exception) {
            Logging.error("Failed to delete all player data for $uuid", e)
            0
        }
    }

    override suspend fun hasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        if (!initialized) return false

        return try {
            doHasPlayerData(uuid, group, gameMode)
        } catch (e: Exception) {
            Logging.error("Failed to check player data for $uuid", e)
            false
        }
    }

    override suspend fun getAllPlayerUUIDs(): Set<UUID> {
        if (!initialized) return emptySet()

        return try {
            doGetAllPlayerUUIDs()
        } catch (e: Exception) {
            Logging.error("Failed to get all player UUIDs", e)
            emptySet()
        }
    }

    override suspend fun getPlayerGroups(uuid: UUID): Set<String> {
        if (!initialized) return emptySet()

        return try {
            doGetPlayerGroups(uuid)
        } catch (e: Exception) {
            Logging.error("Failed to get player groups for $uuid", e)
            emptySet()
        }
    }

    override suspend fun savePlayerDataBatch(dataList: List<PlayerData>): Int {
        if (!initialized) {
            Logging.warning("Cannot save batch: storage not initialized")
            return 0
        }

        return try {
            val count = doSavePlayerDataBatch(dataList)
            Logging.debug { "Batch saved $count/${dataList.size} entries" }
            count
        } catch (e: Exception) {
            Logging.error("Failed to save player data batch", e)
            0
        }
    }

    override suspend fun getEntryCount(): Int {
        if (!initialized) return 0

        return try {
            doGetEntryCount()
        } catch (e: Exception) {
            Logging.error("Failed to get entry count", e)
            0
        }
    }

    override suspend fun getStorageSize(): Long {
        if (!initialized) return -1

        return try {
            doGetStorageSize()
        } catch (e: Exception) {
            Logging.error("Failed to get storage size", e)
            -1
        }
    }

    override suspend fun isHealthy(): Boolean {
        if (!initialized) return false

        return try {
            doIsHealthy()
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun backupPlayerData(): String {
        check(initialized) { "$name storage is not initialized" }
        val where = doBackupPlayerData(BACKUP_STAMP.format(LocalDateTime.now()))
        Logging.info("Backed up the $name player data to $where")
        return where
    }

    override suspend fun rewriteItemFormat(data: PlayerData, format: ItemFormat): Boolean {
        check(initialized) { "$name storage is not initialized" }
        check(data.unreadableItems == 0) { "a record with unreadable items must not be rewritten" }
        return doRewriteItemFormat(data, format)
    }

    /** Copies the player data records as stored; [stamp] (yyyyMMddHHmmss) names the copy. */
    protected abstract suspend fun doBackupPlayerData(stamp: String): String

    /** See [Storage.rewriteItemFormat]. */
    protected abstract suspend fun doRewriteItemFormat(data: PlayerData, format: ItemFormat): Boolean

    /** The plugin's backup folder for [what] made at [stamp], created. */
    protected fun backupFolder(what: String, stamp: String): File =
        File(File(plugin.plugin.dataFolder, "backups"), "$what-$stamp").apply { mkdirs() }

    private companion object {
        val BACKUP_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        val QUARANTINE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
        val LEGACY_GAMEMODE_ORDER = listOf(
            GameMode.SURVIVAL, GameMode.CREATIVE, GameMode.ADVENTURE, GameMode.SPECTATOR
        )
    }

    // Abstract methods to be implemented by subclasses
    protected abstract suspend fun doInitialize()
    protected abstract suspend fun doShutdown()
    protected abstract suspend fun doSavePlayerData(data: PlayerData)
    protected abstract suspend fun doLoadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData?
    /** Every entry [uuid] has in [group]: the combined slot and any per-gamemode entries. */
    protected abstract suspend fun doLoadGroupEntries(uuid: UUID, group: String): List<PlayerData>
    /**
     * Reads every record of [uuid]. A record that exists but cannot be read goes into
     * [AllPlayerDataResult.failures], not silently left out.
     */
    protected abstract suspend fun doLoadAllPlayerData(uuid: UUID): AllPlayerDataResult
    protected abstract suspend fun doDeletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean
    protected abstract suspend fun doDeleteAllPlayerData(uuid: UUID): Int
    protected abstract suspend fun doHasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean
    protected abstract suspend fun doGetAllPlayerUUIDs(): Set<UUID>
    protected abstract suspend fun doGetPlayerGroups(uuid: UUID): Set<String>
    protected abstract suspend fun doGetEntryCount(): Int
    protected abstract suspend fun doGetStorageSize(): Long
    protected abstract suspend fun doIsHealthy(): Boolean

    protected open suspend fun doSavePlayerDataBatch(dataList: List<PlayerData>): Int {
        var count = 0
        for (data in dataList) {
            try {
                doSavePlayerData(data)
                count++
            } catch (e: Exception) {
                Logging.error("Failed to save data in batch for ${data.uuid}", e)
            }
        }
        return count
    }

    // ═══════════════════════════════════════════════════════════════════
    // Inventory Version Storage
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun saveVersion(version: InventoryVersion): Boolean {
        if (!initialized) {
            Logging.warning("Cannot save version: storage not initialized")
            return false
        }

        return try {
            doSaveVersion(version)
            Logging.debug { "Saved version ${version.id} for ${version.playerUuid}" }
            true
        } catch (e: Exception) {
            Logging.error("Failed to save version ${version.id}", e)
            false
        }
    }

    override suspend fun loadVersions(playerUuid: UUID, group: String?, limit: Int): List<InventoryVersion> {
        if (!initialized) {
            Logging.warning("Cannot load versions: storage not initialized")
            return emptyList()
        }

        return try {
            doLoadVersions(playerUuid, group, limit)
        } catch (e: Exception) {
            Logging.error("Failed to load versions for $playerUuid", e)
            emptyList()
        }
    }

    override suspend fun loadVersion(versionId: String): InventoryVersion? {
        if (!initialized) {
            Logging.warning("Cannot load version: storage not initialized")
            return null
        }

        return try {
            doLoadVersion(versionId)
        } catch (e: Exception) {
            Logging.error("Failed to load version $versionId", e)
            null
        }
    }

    override suspend fun deleteVersion(versionId: String): Boolean {
        if (!initialized) {
            Logging.warning("Cannot delete version: storage not initialized")
            return false
        }

        return try {
            doDeleteVersion(versionId)
        } catch (e: Exception) {
            Logging.error("Failed to delete version $versionId", e)
            false
        }
    }

    override suspend fun pruneVersions(olderThan: Instant): Int {
        if (!initialized) {
            Logging.warning("Cannot prune versions: storage not initialized")
            return 0
        }

        return try {
            doPruneVersions(olderThan)
        } catch (e: Exception) {
            Logging.error("Failed to prune versions", e)
            0
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Death Record Storage
    // ═══════════════════════════════════════════════════════════════════

    override suspend fun saveDeathRecord(record: DeathRecord): Boolean {
        if (!initialized) {
            Logging.warning("Cannot save death record: storage not initialized")
            return false
        }

        return try {
            doSaveDeathRecord(record)
            Logging.debug { "Saved death record ${record.id} for ${record.playerUuid}" }
            true
        } catch (e: Exception) {
            Logging.error("Failed to save death record ${record.id}", e)
            false
        }
    }

    override suspend fun loadDeathRecords(playerUuid: UUID, limit: Int): List<DeathRecord> {
        if (!initialized) {
            Logging.warning("Cannot load death records: storage not initialized")
            return emptyList()
        }

        return try {
            doLoadDeathRecords(playerUuid, limit)
        } catch (e: Exception) {
            Logging.error("Failed to load death records for $playerUuid", e)
            emptyList()
        }
    }

    override suspend fun loadDeathRecord(deathId: String): DeathRecord? {
        if (!initialized) {
            Logging.warning("Cannot load death record: storage not initialized")
            return null
        }

        return try {
            doLoadDeathRecord(deathId)
        } catch (e: Exception) {
            Logging.error("Failed to load death record $deathId", e)
            null
        }
    }

    override suspend fun deleteDeathRecord(deathId: String): Boolean {
        if (!initialized) {
            Logging.warning("Cannot delete death record: storage not initialized")
            return false
        }

        return try {
            doDeleteDeathRecord(deathId)
        } catch (e: Exception) {
            Logging.error("Failed to delete death record $deathId", e)
            false
        }
    }

    override suspend fun pruneDeathRecords(olderThan: Instant): Int {
        if (!initialized) {
            Logging.warning("Cannot prune death records: storage not initialized")
            return 0
        }

        return try {
            doPruneDeathRecords(olderThan)
        } catch (e: Exception) {
            Logging.error("Failed to prune death records", e)
            0
        }
    }

    // Abstract methods for version storage
    protected abstract suspend fun doSaveVersion(version: InventoryVersion)
    protected abstract suspend fun doLoadVersions(playerUuid: UUID, group: String?, limit: Int): List<InventoryVersion>
    protected abstract suspend fun doLoadVersion(versionId: String): InventoryVersion?
    protected abstract suspend fun doDeleteVersion(versionId: String): Boolean
    protected abstract suspend fun doPruneVersions(olderThan: Instant): Int

    // Abstract methods for death record storage
    protected abstract suspend fun doSaveDeathRecord(record: DeathRecord)
    protected abstract suspend fun doLoadDeathRecords(playerUuid: UUID, limit: Int): List<DeathRecord>
    protected abstract suspend fun doLoadDeathRecord(deathId: String): DeathRecord?
    protected abstract suspend fun doDeleteDeathRecord(deathId: String): Boolean
    protected abstract suspend fun doPruneDeathRecords(olderThan: Instant): Int

    // ═══════════════════════════════════════════════════════════════════
    // Temporary Group Assignment Storage
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Saves a temporary group assignment.
     */
    override suspend fun saveTempGroupAssignment(assignment: TemporaryGroupAssignment): Boolean {
        if (!initialized) {
            Logging.warning("Cannot save temp group assignment - storage not initialized")
            return false
        }

        return try {
            doSaveTempGroupAssignment(assignment)
            true
        } catch (e: Exception) {
            Logging.error("Failed to save temp group assignment for ${assignment.playerUuid}", e)
            false
        }
    }

    /**
     * Loads a temporary group assignment for a player.
     */
    override suspend fun loadTempGroupAssignment(playerUuid: UUID): TemporaryGroupAssignment? {
        if (!initialized) return null

        return try {
            doLoadTempGroupAssignment(playerUuid)
        } catch (e: Exception) {
            Logging.error("Failed to load temp group assignment for $playerUuid", e)
            null
        }
    }

    /**
     * Loads all temporary group assignments.
     */
    override suspend fun loadAllTempGroupAssignments(): List<TemporaryGroupAssignment> {
        if (!initialized) return emptyList()

        return try {
            doLoadAllTempGroupAssignments()
        } catch (e: Exception) {
            Logging.error("Failed to load all temp group assignments", e)
            emptyList()
        }
    }

    /**
     * Deletes a temporary group assignment.
     */
    override suspend fun deleteTempGroupAssignment(playerUuid: UUID): Boolean {
        if (!initialized) return false

        return try {
            doDeleteTempGroupAssignment(playerUuid)
            true
        } catch (e: Exception) {
            Logging.error("Failed to delete temp group assignment for $playerUuid", e)
            false
        }
    }

    // Abstract methods for temporary group storage
    protected abstract suspend fun doSaveTempGroupAssignment(assignment: TemporaryGroupAssignment)
    protected abstract suspend fun doLoadTempGroupAssignment(playerUuid: UUID): TemporaryGroupAssignment?
    protected abstract suspend fun doLoadAllTempGroupAssignments(): List<TemporaryGroupAssignment>
    protected abstract suspend fun doDeleteTempGroupAssignment(playerUuid: UUID)
}
