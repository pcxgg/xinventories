package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.internal.util.LocalizedArgumentException
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.legacy.model.BackupMetadata
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.toReadableSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** backup-info is in the first lines of a backup file. */
private const val HEAD_LINES = 12

/** What a restore did. [skipped]: players who were online, whose records it left alone. */
data class RestoreReport(val players: Int, val records: Int, val skipped: List<UUID>)

/**
 * Service for backup and restore operations. The file's format is [BackupFile]'s.
 */
class BackupService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope,
    private val storageService: StorageService
) {
    private lateinit var backupDir: File
    private var autoBackupJob: Job? = null

    private val config get() = plugin.configManager.mainConfig.backup
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        .withZone(ZoneId.systemDefault())

    /**
     * Initializes the backup service.
     */
    fun initialize() {
        backupDir = File(plugin.plugin.dataFolder, config.directory)
        if (!backupDir.exists()) {
            backupDir.mkdirs()
        }

        if (config.autoBackup) {
            startAutoBackup()
        }

        Logging.debug { "Backup service initialized" }
    }

    /**
     * Shuts down the backup service.
     */
    fun shutdown() {
        autoBackupJob?.cancel()
        autoBackupJob = null
    }

    /**
     * Creates a backup.
     *
     * @param name Optional custom name for the backup
     * @return BackupMetadata on success
     */
    suspend fun createBackup(name: String? = null): Result<BackupMetadata> = createBackup(name, keep = null)

    /** @param keep a backup the clean-up of old ones must leave alone */
    private suspend fun createBackup(name: String?, keep: File?): Result<BackupMetadata> {
        return withContext(Dispatchers.IO) {
            try {
                val timestamp = Instant.now()
                val backupName = name ?: "backup_${dateFormatter.format(timestamp)}"
                val backupId = UUID.randomUUID().toString().substring(0, 8)

                val fileName = if (config.compression) {
                    "${backupName}_$backupId.gz"
                } else {
                    "${backupName}_$backupId.yml"
                }

                val backupFile = File(backupDir, fileName)

                // Get all player data
                val allUUIDs = storageService.getAllPlayerUUIDs()
                var playerCount = 0
                var entryCount = 0

                val yamlContent = StringBuilder()
                yamlContent.appendLine("# Ashlar Inventories Backup")
                yamlContent.appendLine("# Created: $timestamp")
                yamlContent.appendLine("# Storage Type: ${storageService.storageType}")
                yamlContent.appendLine("backup-info:")
                yamlContent.appendLine("  id: $backupId")
                yamlContent.appendLine("  name: $backupName")
                yamlContent.appendLine("  timestamp: ${timestamp.toEpochMilli()}")
                yamlContent.appendLine("  storage-type: ${storageService.storageType}")
                yamlContent.appendLine("  records: ${BackupFile.FULL_RECORDS}")
                // The player count goes into backup-info once the players are written (it is read
                // back from the head of the file for the backup list).
                val playersAt = yamlContent.length
                yamlContent.appendLine("players:")

                val unreadable = mutableListOf<String>()
                val incomplete = mutableListOf<String>()
                for (uuid in allUUIDs) {
                    val loaded = storageService.loadAllPlayerDataResult(uuid)
                    loaded.failures.forEach { (record, error) -> unreadable.add("$uuid $record: ${error.message}") }
                    val playerData = loaded.data
                    if (playerData.isNotEmpty()) {
                        playerCount++
                        yamlContent.appendLine("  $uuid:")

                        playerData.forEach { (key, data) ->
                            entryCount++
                            BackupFile.writeRecord(yamlContent, key, data)
                            if (data.unreadableItems > 0) incomplete.add("$uuid $key: ${data.unreadableItems} item(s)")
                        }
                    }
                }

                if (unreadable.isNotEmpty()) {
                    // Not in the backup: say so in the file and the console instead of leaving
                    // them out without a trace.
                    yamlContent.appendLine("# ${unreadable.size} stored record(s) could not be read and are NOT in this backup:")
                    unreadable.forEach { yamlContent.appendLine("#   ${it.replace('\n', ' ')}") }
                    Logging.severe(
                        "Backup $backupName: ${unreadable.size} stored record(s) could not be read and are not in " +
                            "the backup: ${unreadable.joinToString("; ")}"
                    )
                }

                if (incomplete.isNotEmpty()) {
                    yamlContent.appendLine("# Items that could not be read and are NOT in this backup:")
                    incomplete.forEach { yamlContent.appendLine("#   $it") }
                    Logging.severe("Backup $backupName: items could not be read and are not in the backup: ${incomplete.joinToString("; ")}")
                }

                yamlContent.insert(playersAt, "  player-count: $playerCount\n  record-count: $entryCount\n")

                BackupFile.write(backupFile, yamlContent.toString())

                val metadata = BackupMetadata(
                    id = backupId,
                    name = backupName,
                    timestamp = timestamp,
                    playerCount = playerCount,
                    sizeBytes = backupFile.length(),
                    storageType = storageService.storageType,
                    compressed = config.compression
                )

                // Clean up old backups
                cleanupOldBackups(keep)

                Logging.info("Created backup: $backupName ($playerCount players, $entryCount entries, ${backupFile.length().toReadableSize()})")
                Result.success(metadata)
            } catch (e: Exception) {
                Logging.error("Failed to create backup", e)
                Result.failure(e)
            }
        }
    }

    /** [restore], for callers that need only know whether it worked. */
    suspend fun restoreBackup(backupId: String): Result<Unit> = restore(backupId).map { }

    /**
     * Puts the records of a backup back in place of the stored ones. Records the backup does not
     * have are left as they are.
     *
     * The whole backup is read and checked first, and a new backup of what is stored now is made;
     * if either fails, nothing is changed. A player who is online, here or (with sync) on another
     * server, is skipped: their next save would write over what was restored, and whose items they
     * carry would no longer be known.
     *
     * A backup made before 2.0.0 lacks balances, flight, advancements and the like; those stay as
     * the stored record has them.
     */
    suspend fun restore(backupId: String): Result<RestoreReport> = withContext(Dispatchers.IO) {
        try {
            val file = findBackupFile(backupId) ?: throw LocalizedArgumentException(
                "failure-backup-not-found", "Backup not found: $backupId", "backup" to backupId
            )
            storageService.requireAvailable()
            val content = BackupFile.read(file)
            refuseSharedSlots(content)
            if (content.players.isNotEmpty()) {
                createBackup("before-restore-of-$backupId", keep = file).getOrThrow()
            }

            var records = 0
            val skipped = mutableListOf<UUID>()
            for ((uuid, backedUp) in content.players) {
                val done = plugin.serviceManager.inventoryService.whileOffline(uuid) {
                    val stored = if (content.full) emptyMap() else storageService.loadAllPlayerDataResult(uuid).data
                    for (data in backedUp) {
                        val record = if (content.full) data else completed(data, stored)
                        if (!storageService.savePlayerDataImmediate(record)) {
                            error("storage did not take $uuid's '${record.group}' record ($records records were restored before it)")
                        }
                        records++
                    }
                    storageService.invalidateCache(uuid)
                    true
                }
                if (done == null) skipped += uuid
            }

            val players = content.players.size - skipped.size
            Logging.info("Restored backup $backupId: $records records of $players players")
            if (skipped.isNotEmpty()) {
                Logging.warning(
                    "Backup $backupId was not restored for ${skipped.size} player(s) who are online: ${skipped.joinToString()}. " +
                        "Restore it again when they are off the network."
                )
            }
            Result.success(RestoreReport(players, records, skipped))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Failed to restore backup $backupId", e)
            Result.failure(e)
        }
    }

    /** Two gamemodes' records of a group that keeps one inventory now: which one counts is not for us to pick. */
    private fun refuseSharedSlots(content: BackupFile.Content) {
        content.players.forEach { (uuid, records) ->
            records.groupBy { it.group to storageService.storageGameMode(it.group, it.storageGameMode) }.values
                .firstOrNull { it.size > 1 }
                ?.let { same ->
                    error(
                        "$uuid has ${same.size} records of group '${same.first().group}' in the backup, and the group keeps one " +
                            "inventory for every gamemode now. Turn separate gamemode inventories on for it to restore this backup"
                    )
                }
        }
    }

    /** A record of an older backup, with what that backup did not hold taken from the [stored] record. */
    private fun completed(data: PlayerData, stored: Map<String, PlayerData>): PlayerData {
        val slot = storageService.storageGameMode(data.group, data.storageGameMode)
        val current = stored.values.firstOrNull { it.group == data.group && it.storageGameMode == slot } ?: return data
        return current.also { it.loadFromSnapshot(data.toSnapshot()) }
    }

    /**
     * Lists available backups.
     */
    suspend fun listBackups(): List<BackupMetadata> {
        return withContext(Dispatchers.IO) {
            if (!backupDir.exists()) return@withContext emptyList()

            backupDir.listFiles { file ->
                file.extension == "yml" || file.extension == "gz"
            }?.mapNotNull { file ->
                parseBackupMetadata(file)
            }?.sortedByDescending { it.timestamp } ?: emptyList()
        }
    }

    /**
     * Deletes a backup.
     */
    suspend fun deleteBackup(backupId: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val file = findBackupFile(backupId)
                    ?: return@withContext Result.failure(LocalizedArgumentException("failure-backup-not-found", "Backup not found: $backupId", "backup" to backupId))

                if (file.delete()) {
                    Logging.info("Deleted backup: $backupId")
                    Result.success(Unit)
                } else {
                    Result.failure(LocalizedException("failure-backup-not-deleted", "Failed to delete backup file"))
                }
            } catch (e: Exception) {
                Logging.error("Failed to delete backup", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Gets backup metadata by ID.
     */
    suspend fun getBackup(backupId: String): BackupMetadata? {
        return withContext(Dispatchers.IO) {
            findBackupFile(backupId)?.let { parseBackupMetadata(it) }
        }
    }

    private fun findBackupFile(backupId: String): File? {
        return backupDir.listFiles { file ->
            file.nameWithoutExtension.endsWith("_$backupId")
        }?.firstOrNull()
    }

    /** The `backup-info` values from the first lines of [file] (gzip or plain YAML). */
    private fun readHead(file: File): Map<String, String> = try {
        BackupFile.open(file).use { reader ->
            generateSequence { reader.readLine() }.take(HEAD_LINES)
                .mapNotNull { Regex("""^  ([a-z-]+): (.+)$""").find(it) }
                .associate { it.groupValues[1] to it.groupValues[2].trim() }
        }
    } catch (e: java.io.IOException) {
        emptyMap()
    }

    private fun parseBackupMetadata(file: File): BackupMetadata? {
        return try {
            val name = file.nameWithoutExtension
            val parts = name.split("_")
            if (parts.size < 2) return null

            val id = parts.last()
            val backupName = parts.dropLast(1).joinToString("_")

            val head = readHead(file)
            BackupMetadata(
                id = id,
                name = backupName,
                timestamp = head["timestamp"]?.toLongOrNull()?.let(Instant::ofEpochMilli) ?: Instant.ofEpochMilli(file.lastModified()),
                // Backups made before 1.3.1 do not say how many players they hold: -1, unknown.
                playerCount = head["player-count"]?.toIntOrNull() ?: -1,
                sizeBytes = file.length(),
                storageType = StorageType.YAML, // Assume YAML
                compressed = file.extension == "gz"
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun cleanupOldBackups(keep: File?) {
        if (config.maxBackups <= 0) return

        val backups = backupDir.listFiles { file ->
            file.extension == "yml" || file.extension == "gz"
        }?.sortedByDescending { it.lastModified() } ?: return

        if (backups.size > config.maxBackups) {
            backups.drop(config.maxBackups).filter { it != keep }.forEach { file ->
                if (file.delete()) {
                    Logging.debug { "Deleted old backup: ${file.name}" }
                }
            }
        }
    }

    private fun startAutoBackup() {
        autoBackupJob = scope.launch {
            // Initial delay before first backup
            delay(60_000) // 1 minute

            while (isActive) {
                try {
                    createBackup("auto")
                } catch (e: Exception) {
                    Logging.error("Auto backup failed", e)
                }

                // Wait for next interval
                delay(config.intervalHours * 60 * 60 * 1000L)
            }
        }

        Logging.info("Auto backup enabled (every ${config.intervalHours} hours)")
    }
}
