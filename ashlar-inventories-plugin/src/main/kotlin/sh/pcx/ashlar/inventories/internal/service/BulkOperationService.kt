package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Represents the progress of a bulk operation.
 */
data class BulkOperationProgress(
    val operationId: String,
    val operationType: BulkOperationType,
    val group: String,
    val totalPlayers: Int,
    val processedPlayers: AtomicInteger = AtomicInteger(0),
    val successCount: AtomicInteger = AtomicInteger(0),
    val failCount: AtomicInteger = AtomicInteger(0),
    val startTime: Instant = Instant.now(),
    var endTime: Instant? = null,
    var status: BulkOperationStatus = BulkOperationStatus.RUNNING,
    var error: String? = null
) {
    val processed: Int get() = processedPlayers.get()
    val successful: Int get() = successCount.get()
    val failed: Int get() = failCount.get()
    val percentComplete: Int get() = if (totalPlayers > 0) (processed * 100) / totalPlayers else 0
    val isComplete: Boolean get() = status != BulkOperationStatus.RUNNING

    fun markSuccess() {
        processedPlayers.incrementAndGet()
        successCount.incrementAndGet()
    }

    fun markFailure() {
        processedPlayers.incrementAndGet()
        failCount.incrementAndGet()
    }

    fun complete(newStatus: BulkOperationStatus = BulkOperationStatus.COMPLETED) {
        status = newStatus
        endTime = Instant.now()
    }
}

/**
 * Types of bulk operations.
 */
enum class BulkOperationType {
    CLEAR,
    APPLY_TEMPLATE,
    RESET_STATS,
    EXPORT
}

/**
 * Status of a bulk operation.
 */
enum class BulkOperationStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

/**
 * Result of a bulk operation.
 */
data class BulkOperationResult(
    val operationId: String,
    val operationType: BulkOperationType,
    val group: String,
    val totalPlayers: Int,
    val successCount: Int,
    val failCount: Int,
    val durationMs: Long,
    val status: BulkOperationStatus,
    /** English, for the console and the API. */
    val error: String? = null,
    /** [error] in the reader's language when the plugin knows it (MessageService.describe). */
    val failure: LocalizedException? = null
) {
    /** What went wrong, to show with MessageService.describe. */
    val problem: Throwable? get() = failure ?: error?.let { IllegalStateException(it) }
}

/**
 * Service for performing bulk operations on player inventories.
 * Operations are executed asynchronously with progress reporting.
 */
class BulkOperationService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    private val activeOperations = ConcurrentHashMap<String, Pair<BulkOperationProgress, Job>>()
    private var operationCounter = 0
    private val records = StoredRecords(plugin)

    /** Players online with this inventory, or refused by a plugin, are counted as failed, and named in the log. */
    private fun refused(what: String, e: LocalizedException) = Logging.warning("Bulk $what: skipped, ${e.message}")

    /**
     * How many players an operation processes before it pauses for the server: `performance.batch-size`.
     */
    internal fun pauseEvery(): Int = plugin.configManager.mainConfig.performance.batchSize.coerceAtLeast(1)

    /**
     * Gets all active bulk operations.
     */
    fun getActiveOperations(): List<BulkOperationProgress> {
        return activeOperations.values.map { it.first }
    }

    /**
     * Cancels an active operation.
     */
    suspend fun cancelOperation(operationId: String): Boolean {
        val operation = activeOperations[operationId] ?: return false
        operation.second.cancelAndJoin()
        operation.first.complete(BulkOperationStatus.CANCELLED)
        activeOperations.remove(operationId)
        return true
    }

    /**
     * Clears all inventories in a group.
     */
    suspend fun clearGroup(
        sender: CommandSender,
        groupName: String,
        onProgress: ((BulkOperationProgress) -> Unit)? = null
    ): BulkOperationResult {
        val operationId = generateOperationId()
        val storageService = plugin.serviceManager.storageService
        // Never on what an outage leaves visible: refused while storage cannot be reached.
        storageService.requireAvailable()
        val auditService = plugin.serviceManager.auditService

        // Get all players with data in this group
        val allUuids = storageService.getAllPlayerUUIDs()
        val playersInGroup = mutableListOf<UUID>()

        for (uuid in allUuids) {
            val groups = storageService.getPlayerGroups(uuid)
            if (groupName in groups) {
                playersInGroup.add(uuid)
            }
        }

        val progress = BulkOperationProgress(
            operationId = operationId,
            operationType = BulkOperationType.CLEAR,
            group = groupName,
            totalPlayers = playersInGroup.size
        )

        // Started by the join below, once it is registered: a quick one would otherwise end before.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (uuid in playersInGroup) {
                    // Storage lost meanwhile: stop (the operation fails) rather than count each player as failed or done.
                    storageService.requireAvailable()
                    if (!isActive) {
                        progress.complete(BulkOperationStatus.CANCELLED)
                        break
                    }

                    try {
                        records.change(uuid, groupName) {
                            records.announce(uuid, groupName, sender.name, after = null) { storageService.loadPlayerData(uuid, groupName, null) }
                            // Delete data for all game modes
                            for (gameMode in GameMode.entries) {
                                storageService.deletePlayerData(uuid, groupName, gameMode)
                            }
                            storageService.deletePlayerData(uuid, groupName, null)
                            check(!storageService.hasPlayerData(uuid, groupName)) { "storage did not delete the record" }
                        }
                        progress.markSuccess()
                    } catch (e: LocalizedException) {
                        refused("clear", e)
                        progress.markFailure()
                    } catch (e: Exception) {
                        Logging.error("Failed to clear inventory for $uuid in $groupName", e)
                        progress.markFailure()
                    }

                    onProgress?.invoke(progress)

                    // Yield to prevent blocking
                    if (progress.processed % pauseEvery() == 0) {
                        delay(1)
                    }
                }

                if (progress.status == BulkOperationStatus.RUNNING) {
                    progress.complete()
                }

                // Log audit entry
                auditService?.logBulkOperation(
                    sender,
                    AuditAction.BULK_CLEAR,
                    groupName,
                    progress.successful
                )
            } catch (e: Exception) {
                progress.error = e.message
                progress.complete(BulkOperationStatus.FAILED)
                Logging.error("Bulk clear operation failed", e)
            } finally {
                activeOperations.remove(operationId)
            }
        }

        activeOperations[operationId] = progress to job

        // Wait for completion
        job.join()

        return BulkOperationResult(
            operationId = operationId,
            operationType = BulkOperationType.CLEAR,
            group = groupName,
            totalPlayers = progress.totalPlayers,
            successCount = progress.successful,
            failCount = progress.failed,
            durationMs = java.time.Duration.between(progress.startTime, progress.endTime ?: Instant.now()).toMillis(),
            status = progress.status,
            error = progress.error
        )
    }

    /**
     * Applies a template to all players in a group.
     */
    suspend fun applyTemplateToGroup(
        sender: CommandSender,
        groupName: String,
        templateName: String,
        onProgress: ((BulkOperationProgress) -> Unit)? = null
    ): BulkOperationResult {
        val operationId = generateOperationId()
        val storageService = plugin.serviceManager.storageService
        // Never on what an outage leaves visible: refused while storage cannot be reached.
        storageService.requireAvailable()
        val templateService = plugin.serviceManager.templateService
        val auditService = plugin.serviceManager.auditService

        // Verify template exists
        val template = templateService.getTemplate(templateName)
            ?: return BulkOperationResult(
                operationId = operationId,
                operationType = BulkOperationType.APPLY_TEMPLATE,
                group = groupName,
                totalPlayers = 0,
                successCount = 0,
                failCount = 0,
                durationMs = 0,
                status = BulkOperationStatus.FAILED,
                error = "Template '$templateName' not found",
                failure = LocalizedException(
                    "failure-template-not-found", "Template '$templateName' not found", "template" to templateName
                )
            )

        // Get all players with data in this group
        val allUuids = storageService.getAllPlayerUUIDs()
        val playersInGroup = mutableListOf<UUID>()

        for (uuid in allUuids) {
            val groups = storageService.getPlayerGroups(uuid)
            if (groupName in groups) {
                playersInGroup.add(uuid)
            }
        }

        val progress = BulkOperationProgress(
            operationId = operationId,
            operationType = BulkOperationType.APPLY_TEMPLATE,
            group = groupName,
            totalPlayers = playersInGroup.size
        )

        // Started by the join below, once it is registered: a quick one would otherwise end before.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (uuid in playersInGroup) {
                    // Storage lost meanwhile: stop (the operation fails) rather than count each player as failed or done.
                    storageService.requireAvailable()
                    if (!isActive) {
                        progress.complete(BulkOperationStatus.CANCELLED)
                        break
                    }

                    try {
                        records.change(uuid, groupName) {
                            // Load existing data or create new. An unreadable record throws and is
                            // counted as a failure: the template is not written over it.
                            var data = storageService.loadPlayerDataForUpdate(uuid, groupName, GameMode.SURVIVAL)
                            if (data == null) {
                                val playerName = Bukkit.getOfflinePlayer(uuid).name ?: "Unknown"
                                data = PlayerData(uuid, playerName, groupName, GameMode.SURVIVAL)
                            }

                            // Apply template data to PlayerData
                            val templateData = template.inventory
                            data.mainInventory.clear()
                            templateData.mainInventory.forEach { (slot, item) ->
                                data.mainInventory[slot] = item.clone()
                            }
                            data.armorInventory.clear()
                            templateData.armorInventory.forEach { (slot, item) ->
                                data.armorInventory[slot] = item.clone()
                            }
                            data.offhand = templateData.offhand?.clone()
                            data.enderChest.clear()
                            templateData.enderChest.forEach { (slot, item) ->
                                data.enderChest[slot] = item.clone()
                            }
                            data.health = templateData.health
                            data.maxHealth = templateData.maxHealth
                            data.foodLevel = templateData.foodLevel
                            data.saturation = templateData.saturation
                            data.experience = templateData.experience
                            data.level = templateData.level
                            data.potionEffects.clear()
                            data.potionEffects.addAll(templateData.potionEffects)
                            data.dirty = true

                            // Save
                            records.announce(uuid, groupName, sender.name, data) { storageService.loadPlayerData(uuid, groupName, GameMode.SURVIVAL) }
                            check(storageService.savePlayerDataImmediate(data)) { "storage did not take the record" }
                            plugin.serviceManager.antiDupeService.forgetGroupItemCount(uuid, groupName)
                        }
                        progress.markSuccess()
                    } catch (e: LocalizedException) {
                        refused("template", e)
                        progress.markFailure()
                    } catch (e: Exception) {
                        Logging.error("Failed to apply template to $uuid in $groupName", e)
                        progress.markFailure()
                    }

                    onProgress?.invoke(progress)

                    // Yield to prevent blocking
                    if (progress.processed % pauseEvery() == 0) {
                        delay(1)
                    }
                }

                if (progress.status == BulkOperationStatus.RUNNING) {
                    progress.complete()
                }

                // Log audit entry
                auditService?.logBulkOperation(
                    sender,
                    AuditAction.TEMPLATE_APPLY,
                    groupName,
                    progress.successful,
                    "Template: $templateName"
                )
            } catch (e: Exception) {
                progress.error = e.message
                progress.complete(BulkOperationStatus.FAILED)
                Logging.error("Bulk template apply operation failed", e)
            } finally {
                activeOperations.remove(operationId)
            }
        }

        activeOperations[operationId] = progress to job

        // Wait for completion
        job.join()

        return BulkOperationResult(
            operationId = operationId,
            operationType = BulkOperationType.APPLY_TEMPLATE,
            group = groupName,
            totalPlayers = progress.totalPlayers,
            successCount = progress.successful,
            failCount = progress.failed,
            durationMs = java.time.Duration.between(progress.startTime, progress.endTime ?: Instant.now()).toMillis(),
            status = progress.status,
            error = progress.error
        )
    }

    /**
     * Resets statistics for all players in a group.
     */
    suspend fun resetStatsForGroup(
        sender: CommandSender,
        groupName: String,
        onProgress: ((BulkOperationProgress) -> Unit)? = null
    ): BulkOperationResult {
        val operationId = generateOperationId()
        val storageService = plugin.serviceManager.storageService
        // Never on what an outage leaves visible: refused while storage cannot be reached.
        storageService.requireAvailable()
        val auditService = plugin.serviceManager.auditService

        // Get all players with data in this group
        val allUuids = storageService.getAllPlayerUUIDs()
        val playersInGroup = mutableListOf<UUID>()

        for (uuid in allUuids) {
            val groups = storageService.getPlayerGroups(uuid)
            if (groupName in groups) {
                playersInGroup.add(uuid)
            }
        }

        val progress = BulkOperationProgress(
            operationId = operationId,
            operationType = BulkOperationType.RESET_STATS,
            group = groupName,
            totalPlayers = playersInGroup.size
        )

        // Started by the join below, once it is registered: a quick one would otherwise end before.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                for (uuid in playersInGroup) {
                    // Storage lost meanwhile: stop (the operation fails) rather than count each player as failed or done.
                    storageService.requireAvailable()
                    if (!isActive) {
                        progress.complete(BulkOperationStatus.CANCELLED)
                        break
                    }

                    try {
                        records.change(uuid, groupName) {
                            // Load and reset stats for all game modes
                            for (gameMode in listOf(GameMode.SURVIVAL, GameMode.CREATIVE, GameMode.ADVENTURE, GameMode.SPECTATOR, null)) {
                                // An unreadable record throws: reported as a failure, not skipped.
                                val data = storageService.loadPlayerDataForUpdate(uuid, groupName, gameMode)
                                if (data != null) {
                                    data.resetState()
                                    records.announce(uuid, groupName, sender.name, data) { storageService.loadPlayerData(uuid, groupName, gameMode) }
                                    check(storageService.savePlayerDataImmediate(data)) { "storage did not take the record" }
                                }
                            }
                        }
                        progress.markSuccess()
                    } catch (e: LocalizedException) {
                        refused("reset", e)
                        progress.markFailure()
                    } catch (e: Exception) {
                        Logging.error("Failed to reset stats for $uuid in $groupName", e)
                        progress.markFailure()
                    }

                    onProgress?.invoke(progress)

                    // Yield to prevent blocking
                    if (progress.processed % pauseEvery() == 0) {
                        delay(1)
                    }
                }

                if (progress.status == BulkOperationStatus.RUNNING) {
                    progress.complete()
                }

                // Log audit entry
                auditService?.logBulkOperation(
                    sender,
                    AuditAction.BULK_RESET_STATS,
                    groupName,
                    progress.successful
                )
            } catch (e: Exception) {
                progress.error = e.message
                progress.complete(BulkOperationStatus.FAILED)
                Logging.error("Bulk reset stats operation failed", e)
            } finally {
                activeOperations.remove(operationId)
            }
        }

        activeOperations[operationId] = progress to job

        // Wait for completion
        job.join()

        return BulkOperationResult(
            operationId = operationId,
            operationType = BulkOperationType.RESET_STATS,
            group = groupName,
            totalPlayers = progress.totalPlayers,
            successCount = progress.successful,
            failCount = progress.failed,
            durationMs = java.time.Duration.between(progress.startTime, progress.endTime ?: Instant.now()).toMillis(),
            status = progress.status,
            error = progress.error
        )
    }

    /**
     * Exports all player data in a group to a file.
     */
    suspend fun exportGroup(
        sender: CommandSender,
        groupName: String,
        outputFile: File,
        onProgress: ((BulkOperationProgress) -> Unit)? = null
    ): BulkOperationResult {
        val operationId = generateOperationId()
        val storageService = plugin.serviceManager.storageService
        // Never on what an outage leaves visible: refused while storage cannot be reached.
        storageService.requireAvailable()
        val auditService = plugin.serviceManager.auditService

        // Get all players with data in this group
        val allUuids = storageService.getAllPlayerUUIDs()
        val playersInGroup = mutableListOf<UUID>()

        for (uuid in allUuids) {
            val groups = storageService.getPlayerGroups(uuid)
            if (groupName in groups) {
                playersInGroup.add(uuid)
            }
        }

        val progress = BulkOperationProgress(
            operationId = operationId,
            operationType = BulkOperationType.EXPORT,
            group = groupName,
            totalPlayers = playersInGroup.size
        )

        // Started by the join below, once it is registered: a quick one would otherwise end before.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val exportData = mutableListOf<Map<String, Any?>>()

                for (uuid in playersInGroup) {
                    // Storage lost meanwhile: stop (the operation fails) rather than count each player as failed or done.
                    storageService.requireAvailable()
                    if (!isActive) {
                        progress.complete(BulkOperationStatus.CANCELLED)
                        break
                    }

                    try {
                        val allData = storageService.loadAllPlayerData(uuid)
                        val groupData = allData.filter { it.value.group == groupName }

                        for ((key, data) in groupData) {
                            val snapshot = data.toSnapshot()
                            exportData.add(mapOf(
                                "uuid" to uuid.toString(),
                                "playerName" to data.playerName,
                                "group" to groupName,
                                "gameMode" to data.gameMode.name,
                                "health" to data.health,
                                "foodLevel" to data.foodLevel,
                                "level" to data.level,
                                "experience" to data.experience,
                                "timestamp" to data.timestamp.toString()
                            ))
                        }
                        progress.markSuccess()
                    } catch (e: Exception) {
                        Logging.error("Failed to export data for $uuid in $groupName", e)
                        progress.markFailure()
                    }

                    onProgress?.invoke(progress)

                    // Yield to prevent blocking
                    if (progress.processed % pauseEvery() == 0) {
                        delay(1)
                    }
                }

                if (progress.status == BulkOperationStatus.RUNNING) {
                    // Write to file
                    withContext(Dispatchers.IO) {
                        outputFile.parentFile?.mkdirs()
                        outputFile.writeText(com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(exportData))
                    }
                    progress.complete()
                }

                // Log audit entry
                auditService?.logBulkOperation(
                    sender,
                    AuditAction.BULK_EXPORT,
                    groupName,
                    progress.successful,
                    "File: ${outputFile.name}"
                )
            } catch (e: Exception) {
                progress.error = e.message
                progress.complete(BulkOperationStatus.FAILED)
                Logging.error("Bulk export operation failed", e)
            } finally {
                activeOperations.remove(operationId)
            }
        }

        activeOperations[operationId] = progress to job

        // Wait for completion
        job.join()

        return BulkOperationResult(
            operationId = operationId,
            operationType = BulkOperationType.EXPORT,
            group = groupName,
            totalPlayers = progress.totalPlayers,
            successCount = progress.successful,
            failCount = progress.failed,
            durationMs = java.time.Duration.between(progress.startTime, progress.endTime ?: Instant.now()).toMillis(),
            status = progress.status,
            error = progress.error
        )
    }

    @Synchronized
    private fun generateOperationId(): String {
        return "bulk-${++operationCounter}-${System.currentTimeMillis()}"
    }
}
