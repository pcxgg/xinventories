package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.InventorySerializer
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PotionSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bukkit.GameMode
import org.bukkit.inventory.ItemStack
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Result of an export operation.
 */
data class ExportResult(
    val success: Boolean,
    val filePath: String?,
    val playerCount: Int,
    val message: String
)

/**
 * Result of an import operation.
 */
data class ImportResult(
    val success: Boolean,
    val playersImported: Int,
    val playersSkipped: Int,
    val playersFailed: Int,
    val errors: List<String>,
    val message: String
)

/**
 * Result of a validation operation.
 */
data class ValidationResult(
    val valid: Boolean,
    val version: String?,
    val playerCount: Int,
    val groupName: String?,
    val errors: List<String>,
    val warnings: List<String>
)

/**
 * JSON-serializable player export data.
 */
@Serializable
data class PlayerExportData(
    val version: String = "1.1.0",
    val exported: String,
    val player: PlayerInfo,
    val group: String,
    val data: InventoryData
)

@Serializable
data class PlayerInfo(
    val uuid: String,
    val name: String
)

@Serializable
data class InventoryData(
    val inventory: Map<String, SerializedItem>,
    val armor: Map<String, SerializedItem>,
    val offhand: SerializedItem?,
    val enderChest: Map<String, SerializedItem>,
    val experience: Int,
    val level: Int,
    val health: Double,
    val maxHealth: Double,
    val hunger: Int,
    val saturation: Float,
    val exhaustion: Float,
    val effects: List<SerializedEffect>,
    val gameMode: String
)

@Serializable
data class SerializedItem(
    val type: String,
    val amount: Int,
    val data: String // Base64 encoded full item data
)

@Serializable
data class SerializedEffect(
    val type: String,
    val duration: Int,
    val amplifier: Int,
    val ambient: Boolean,
    val particles: Boolean,
    val icon: Boolean
)

/**
 * Bulk export data for multiple players.
 */
@Serializable
data class BulkExportData(
    val version: String = "1.1.0",
    val exported: String,
    val group: String,
    val playerCount: Int,
    val players: List<PlayerExportData>
)

/**
 * Service for exporting and importing player inventory data as JSON.
 *
 * Supports:
 * - Export single player inventory to JSON
 * - Export all players in a group
 * - Import from JSON with validation
 * - Partial imports
 */
class ExportService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope,
    private val storageService: StorageService
) {
    // Results carry text for the admin who asked, in their language (plain text from the message files).
    private val messages get() = plugin.serviceManager.messageService

    /** This plain text with its `{name}` placeholders filled in. */
    private fun String.fill(vararg values: Pair<String, String>): String =
        values.fold(this) { text, (name, value) -> text.replace("{$name}", value) }

    private val records = StoredRecords(plugin)

    private val exportDir: File by lazy {
        File(plugin.plugin.dataFolder, "exports").also { it.mkdirs() }
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val dateFormatter = DateTimeFormatter.ISO_INSTANT
        .withZone(ZoneId.of("UTC"))

    /**
     * Initializes the export service.
     */
    fun initialize() {
        Logging.debug { "ExportService initialized" }
    }

    /**
     * Shuts down the export service.
     */
    fun shutdown() {
        // Nothing to clean up
    }

    /**
     * Exports a single player's inventory to JSON.
     *
     * @param playerUUID The player's UUID
     * @param group The group to export (or current group if null)
     * @param fileName Custom file name (auto-generated if null)
     * @param gameMode GameMode for data lookup (null for non-separated)
     * @return ExportResult with file path on success
     */
    suspend fun exportPlayer(
        playerUUID: UUID,
        group: String,
        fileName: String? = null,
        gameMode: GameMode? = null,
        recipient: CommandSender? = null
    ): ExportResult {
        return withContext(Dispatchers.IO) {
            try {
                // Unreadable or unreachable is not "no data".
                val playerData = when (val loaded = storageService.loadPlayerDataResult(playerUUID, group, gameMode)) {
                    is LoadResult.Found -> loaded.data
                    is LoadResult.Failed -> throw loaded.error
                    LoadResult.Missing -> return@withContext ExportResult(
                        success = false,
                        filePath = null,
                        playerCount = 0,
                        message = messages.getRawFor(recipient, "export-text-no-data").fill("group" to group)
                    )
                }

                val exportData = playerDataToExport(playerData)
                val jsonContent = json.encodeToString(exportData)

                val actualFileName = fileName
                    ?: "${playerData.playerName}_${group}_${System.currentTimeMillis()}.json"
                val outputFile = File(exportDir, actualFileName)

                outputFile.writeText(jsonContent)

                Logging.info("Exported player ${playerData.playerName} (group: $group) to ${outputFile.name}")

                ExportResult(
                    success = true,
                    filePath = outputFile.absolutePath,
                    playerCount = 1,
                    message = messages.getRawFor(recipient, "export-text-exported").fill("file" to outputFile.name)
                )
            } catch (e: StorageUnavailableException) {
                throw e
            } catch (e: Exception) {
                Logging.error("Failed to export player $playerUUID", e)
                ExportResult(
                    success = false,
                    filePath = null,
                    playerCount = 0,
                    message = messages.getRawFor(recipient, "export-text-failed").fill("error" to e.message.orEmpty())
                )
            }
        }
    }

    /**
     * Exports all players in a group to a single JSON file.
     *
     * @param group The group to export
     * @param fileName Custom file name (auto-generated if null)
     * @return ExportResult with file path on success
     */
    suspend fun exportGroup(
        group: String,
        fileName: String? = null,
        recipient: CommandSender? = null
    ): ExportResult {
        return withContext(Dispatchers.IO) {
            try {
                val allUUIDs = storageService.getAllPlayerUUIDs()
                val exportedPlayers = mutableListOf<PlayerExportData>()

                for (uuid in allUUIDs) {
                    val playerData = storageService.loadPlayerData(uuid, group, null)
                        ?: continue

                    if (playerData.group == group) {
                        exportedPlayers.add(playerDataToExport(playerData))
                    }
                }

                if (exportedPlayers.isEmpty()) {
                    return@withContext ExportResult(
                        success = false,
                        filePath = null,
                        playerCount = 0,
                        message = messages.getRawFor(recipient, "export-text-no-players").fill("group" to group)
                    )
                }

                val bulkExport = BulkExportData(
                    version = "1.1.0",
                    exported = dateFormatter.format(Instant.now()),
                    group = group,
                    playerCount = exportedPlayers.size,
                    players = exportedPlayers
                )

                val jsonContent = json.encodeToString(bulkExport)

                val actualFileName = fileName
                    ?: "group_${group}_${System.currentTimeMillis()}.json"
                val outputFile = File(exportDir, actualFileName)

                outputFile.writeText(jsonContent)

                Logging.info("Exported ${exportedPlayers.size} players from group $group to ${outputFile.name}")

                ExportResult(
                    success = true,
                    filePath = outputFile.absolutePath,
                    playerCount = exportedPlayers.size,
                    message = messages.getRawFor(recipient, "export-text-exported-players").fill("count" to exportedPlayers.size.toString(), "file" to outputFile.name)
                )
            } catch (e: StorageUnavailableException) {
                throw e
            } catch (e: Exception) {
                Logging.error("Failed to export group $group", e)
                ExportResult(
                    success = false,
                    filePath = null,
                    playerCount = 0,
                    message = messages.getRawFor(recipient, "export-text-failed").fill("error" to e.message.orEmpty())
                )
            }
        }
    }

    /**
     * Validates a JSON import file without importing.
     *
     * @param filePath Path to the JSON file
     * @return ValidationResult with details about the file
     */
    suspend fun validateImport(filePath: String, recipient: CommandSender? = null): ValidationResult {
        return withContext(Dispatchers.IO) {
            try {
                val file = resolveFile(filePath)
                    ?: return@withContext ValidationResult(
                        valid = false,
                        version = null,
                        playerCount = 0,
                        groupName = null,
                        errors = listOf(messages.getRawFor(recipient, "export-text-file-not-found").fill("file" to filePath)),
                        warnings = emptyList()
                    )

                val content = file.readText()
                val errors = mutableListOf<String>()
                val warnings = mutableListOf<String>()

                // Try parsing as single player export first
                try {
                    val singleExport = json.decodeFromString<PlayerExportData>(content)
                    return@withContext validateSingleExport(singleExport, errors, warnings, recipient)
                } catch (e: Exception) {
                    // Try as bulk export
                    try {
                        val bulkExport = json.decodeFromString<BulkExportData>(content)
                        return@withContext validateBulkExport(bulkExport, errors, warnings, recipient)
                    } catch (e2: Exception) {
                        return@withContext ValidationResult(
                            valid = false,
                            version = null,
                            playerCount = 0,
                            groupName = null,
                            errors = listOf(messages.getRawFor(recipient, "export-text-invalid-json").fill("error" to e2.message.orEmpty())),
                            warnings = emptyList()
                        )
                    }
                }
            } catch (e: Exception) {
                ValidationResult(
                    valid = false,
                    version = null,
                    playerCount = 0,
                    groupName = null,
                    errors = listOf(messages.getRawFor(recipient, "export-text-validation-failed").fill("error" to e.message.orEmpty())),
                    warnings = emptyList()
                )
            }
        }
    }

    /**
     * Imports player data from a JSON file.
     *
     * @param filePath Path to the JSON file
     * @param targetPlayerUUID Override player UUID (for single imports)
     * @param targetGroup Override target group
     * @param overwrite Whether to overwrite existing data
     * @return ImportResult with import statistics
     */
    suspend fun importFromFile(
        filePath: String,
        targetPlayerUUID: UUID? = null,
        targetGroup: String? = null,
        overwrite: Boolean = false,
        recipient: CommandSender? = null
    ): ImportResult {
        // Not while storage cannot be reached: nothing could be checked or saved.
        storageService.requireAvailable()
        return withContext(Dispatchers.IO) {
            try {
                val file = resolveFile(filePath)
                    ?: return@withContext ImportResult(
                        success = false,
                        playersImported = 0,
                        playersSkipped = 0,
                        playersFailed = 0,
                        errors = listOf(messages.getRawFor(recipient, "export-text-file-not-found").fill("file" to filePath)),
                        message = messages.getRawFor(recipient, "export-text-import-file-not-found")
                    )

                val content = file.readText()

                // Try parsing as single player export first
                try {
                    val singleExport = json.decodeFromString<PlayerExportData>(content)
                    return@withContext importSinglePlayer(singleExport, targetPlayerUUID, targetGroup, overwrite, recipient)
                } catch (e: Exception) {
                    // Try as bulk export
                    try {
                        val bulkExport = json.decodeFromString<BulkExportData>(content)
                        return@withContext importBulkExport(bulkExport, targetGroup, overwrite, recipient)
                    } catch (e2: Exception) {
                        return@withContext ImportResult(
                            success = false,
                            playersImported = 0,
                            playersSkipped = 0,
                            playersFailed = 0,
                            errors = listOf(messages.getRawFor(recipient, "export-text-invalid-json").fill("error" to e2.message.orEmpty())),
                            message = messages.getRawFor(recipient, "export-text-import-invalid-json")
                        )
                    }
                }
            } catch (e: Exception) {
                Logging.error("Failed to import from $filePath", e)
                ImportResult(
                    success = false,
                    playersImported = 0,
                    playersSkipped = 0,
                    playersFailed = 0,
                    errors = listOf(messages.getRawFor(recipient, "export-text-import-failed").fill("error" to e.message.orEmpty())),
                    message = messages.getRawFor(recipient, "export-text-import-failed").fill("error" to e.message.orEmpty())
                )
            }
        }
    }

    /**
     * Lists available export files.
     */
    fun listExportFiles(): List<File> {
        return exportDir.listFiles { file ->
            file.extension.lowercase() == "json"
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    /**
     * Gets the export directory path.
     */
    fun getExportDirectory(): File = exportDir

    // =========================================================================
    // Private Helper Methods
    // =========================================================================

    private fun playerDataToExport(data: PlayerData): PlayerExportData {
        val inventoryMap = data.mainInventory.mapKeys { it.key.toString() }
            .mapValues { serializeItem(it.value) }

        val armorMap = data.armorInventory.mapKeys { it.key.toString() }
            .mapValues { serializeItem(it.value) }

        val enderChestMap = data.enderChest.mapKeys { it.key.toString() }
            .mapValues { serializeItem(it.value) }

        val effects = data.potionEffects.map { effect ->
            SerializedEffect(
                type = effect.type.key.toString(),
                duration = effect.duration,
                amplifier = effect.amplifier,
                ambient = effect.isAmbient,
                particles = effect.hasParticles(),
                icon = effect.hasIcon()
            )
        }

        return PlayerExportData(
            version = "1.1.0",
            exported = dateFormatter.format(data.timestamp),
            player = PlayerInfo(
                uuid = data.uuid.toString(),
                name = data.playerName
            ),
            group = data.group,
            data = InventoryData(
                inventory = inventoryMap,
                armor = armorMap,
                offhand = data.offhand?.let { serializeItem(it) },
                enderChest = enderChestMap,
                experience = data.totalExperience,
                level = data.level,
                health = data.health,
                maxHealth = data.maxHealth,
                hunger = data.foodLevel,
                saturation = data.saturation,
                exhaustion = data.exhaustion,
                effects = effects,
                gameMode = data.gameMode.name
            )
        )
    }

    private fun serializeItem(item: ItemStack): SerializedItem {
        return SerializedItem(
            type = item.type.name,
            amount = item.amount,
            data = InventorySerializer.serializeItemStack(item)
        )
    }

    private fun deserializeItem(item: SerializedItem): ItemStack? {
        return InventorySerializer.deserializeItemStack(item.data)
    }

    /**
     * The exported inventory as [uuid]'s record of [group].
     *
     * @throws LocalizedException when an item cannot be read: a record without it would replace one
     * that may still have it
     */
    private fun exportToPlayerData(export: PlayerExportData, uuid: UUID, group: String): PlayerData {
        fun item(where: String, item: SerializedItem) = deserializeItem(item) ?: throw LocalizedException(
            "failure-export-item", "the item in $where (${item.amount} ${item.type}) cannot be read on this server",
            "item" to "${item.amount} ${item.type}"
        )
        val gameMode = try {
            GameMode.valueOf(export.data.gameMode)
        } catch (e: Exception) {
            GameMode.SURVIVAL
        }

        val data = PlayerData(uuid, export.player.name, group, gameMode)

        // Deserialize inventory
        for ((slot, item) in export.data.inventory) {
            val slotNum = slot.toIntOrNull() ?: continue
            data.mainInventory[slotNum] = item("slot $slot", item)
        }

        // Deserialize armor
        for ((slot, item) in export.data.armor) {
            val slotNum = slot.toIntOrNull() ?: continue
            data.armorInventory[slotNum] = item("armour slot $slot", item)
        }

        // Deserialize offhand
        export.data.offhand?.let { data.offhand = item("the off hand", it) }

        // Deserialize ender chest
        for ((slot, item) in export.data.enderChest) {
            val slotNum = slot.toIntOrNull() ?: continue
            data.enderChest[slotNum] = item("ender chest slot $slot", item)
        }

        // Set stats
        data.totalExperience = export.data.experience
        data.level = export.data.level
        data.health = export.data.health
        data.maxHealth = export.data.maxHealth
        data.foodLevel = export.data.hunger
        data.saturation = export.data.saturation
        data.exhaustion = export.data.exhaustion

        // Deserialize effects
        for (effect in export.data.effects) {
            try {
                val potionEffect = PotionSerializer.deserializeEffect(effect.type, effect.duration, effect.amplifier, effect.ambient, effect.particles, effect.icon)
                potionEffect?.let { data.potionEffects.add(it) }
            } catch (e: Exception) {
                Logging.debug { "Failed to deserialize effect ${effect.type}: ${e.message}" }
            }
        }

        return data
    }

    private fun validateSingleExport(
        export: PlayerExportData,
        errors: MutableList<String>,
        warnings: MutableList<String>,
        recipient: CommandSender?
    ): ValidationResult {
        // Validate UUID
        try {
            UUID.fromString(export.player.uuid)
        } catch (e: Exception) {
            errors.add(messages.getRawFor(recipient, "export-text-invalid-uuid").fill("uuid" to export.player.uuid))
        }

        // Check version
        if (export.version != "1.1.0") {
            warnings.add(messages.getRawFor(recipient, "export-text-version-warning").fill("version" to export.version))
        }

        // Validate inventory data exists
        val itemCount = export.data.inventory.size + export.data.armor.size + export.data.enderChest.size
        if (itemCount == 0 && export.data.offhand == null) {
            warnings.add(messages.getRawFor(recipient, "export-text-no-items"))
        }

        return ValidationResult(
            valid = errors.isEmpty(),
            version = export.version,
            playerCount = 1,
            groupName = export.group,
            errors = errors,
            warnings = warnings
        )
    }

    private fun validateBulkExport(
        export: BulkExportData,
        errors: MutableList<String>,
        warnings: MutableList<String>,
        recipient: CommandSender?
    ): ValidationResult {
        if (export.players.isEmpty()) {
            errors.add(messages.getRawFor(recipient, "export-text-no-players-in-file"))
        }

        // Check version
        if (export.version != "1.1.0") {
            warnings.add(messages.getRawFor(recipient, "export-text-version-warning").fill("version" to export.version))
        }

        // Validate each player
        var invalidPlayers = 0
        for (player in export.players) {
            try {
                UUID.fromString(player.player.uuid)
            } catch (e: Exception) {
                invalidPlayers++
            }
        }

        if (invalidPlayers > 0) {
            warnings.add(messages.getRawFor(recipient, "export-text-invalid-uuids").fill("count" to invalidPlayers.toString()))
        }

        return ValidationResult(
            valid = errors.isEmpty(),
            version = export.version,
            playerCount = export.playerCount,
            groupName = export.group,
            errors = errors,
            warnings = warnings
        )
    }

    private suspend fun importSinglePlayer(
        export: PlayerExportData,
        targetPlayerUUID: UUID?,
        targetGroup: String?,
        overwrite: Boolean,
        recipient: CommandSender?
    ): ImportResult {
        val uuid = targetPlayerUUID ?: try {
            UUID.fromString(export.player.uuid)
        } catch (e: Exception) {
            return ImportResult(
                success = false,
                playersImported = 0,
                playersSkipped = 0,
                playersFailed = 1,
                errors = listOf(messages.getRawFor(recipient, "export-text-invalid-uuid").fill("uuid" to export.player.uuid)),
                message = messages.getRawFor(recipient, "export-text-import-invalid-uuid")
            )
        }

        val group = targetGroup ?: export.group

        // Check if data exists. A record that exists but cannot be read is never replaced, not
        // even with --overwrite: it may be all that is left of the player's inventory.
        val existingData = try {
            storageService.loadPlayerDataForUpdate(uuid, group, null)
        } catch (e: UnreadableRecordException) {
            return ImportResult(
                success = false,
                playersImported = 0,
                playersSkipped = 0,
                playersFailed = 1,
                errors = listOf(messages.getRawFor(recipient, "export-text-not-imported").fill("error" to e.message.orEmpty())),
                message = messages.getRawFor(recipient, "export-text-import-unreadable").fill("player" to export.player.name)
            )
        }
        if (existingData != null && !overwrite) {
            return ImportResult(
                success = true,
                playersImported = 0,
                playersSkipped = 1,
                playersFailed = 0,
                errors = emptyList(),
                message = messages.getRawFor(recipient, "export-text-skipped-exists")
            )
        }

        val success = try {
            write(uuid, group, export, overwrite, recipient)
        } catch (e: LocalizedException) {
            return ImportResult(
                success = false,
                playersImported = 0,
                playersSkipped = 0,
                playersFailed = 1,
                errors = listOf(messages.getRawFor(recipient, "export-text-not-imported").fill("error" to messages.describe(recipient, e))),
                message = messages.getRawFor(recipient, "export-text-import-save-failed")
            )
        }

        if (success) {
            Logging.info("Imported player ${export.player.name} to group $group")
            return ImportResult(
                success = true,
                playersImported = 1,
                playersSkipped = 0,
                playersFailed = 0,
                errors = emptyList(),
                message = messages.getRawFor(recipient, "export-text-imported-player").fill("player" to export.player.name)
            )
        } else {
            return ImportResult(
                success = false,
                playersImported = 0,
                playersSkipped = 0,
                playersFailed = 1,
                errors = listOf(messages.getRawFor(recipient, "export-text-save-failed")),
                message = messages.getRawFor(recipient, "export-text-import-save-failed")
            )
        }
    }

    /**
     * Writes one exported inventory over [uuid]'s record of [group]; false when storage refused it.
     *
     * @throws LocalizedException when that inventory is in use or a plugin refused the change
     */
    private suspend fun write(uuid: UUID, group: String, export: PlayerExportData, overwrite: Boolean, recipient: CommandSender?): Boolean =
        records.change(uuid, group) {
            // Read in the player's turn: what is replaced now, not what there was before the wait.
            val replaced = storageService.loadPlayerDataForUpdate(uuid, group, null)
            if (replaced != null && !overwrite) {
                // They joined and left while this one waited.
                throw LocalizedException("failure-record-in-use", "$uuid has a '$group' inventory by now", "player" to export.player.name, "group" to group)
            }
            val data = exportToPlayerData(export, uuid, group).keepingRestOf(replaced)
            records.announce(uuid, group, recipient?.name ?: "JSON import", data) { replaced }
            storageService.savePlayerData(data).also {
                if (it) plugin.serviceManager.antiDupeService.forgetGroupItemCount(uuid, group)
            }
        }

    private suspend fun importBulkExport(
        export: BulkExportData,
        targetGroup: String?,
        overwrite: Boolean,
        recipient: CommandSender?
    ): ImportResult {
        val group = targetGroup ?: export.group
        var imported = 0
        var skipped = 0
        var failed = 0
        val errors = mutableListOf<String>()

        for (playerExport in export.players) {
            try {
                val uuid = UUID.fromString(playerExport.player.uuid)

                // Check if data exists. An unreadable record throws (counted as failed below)
                // and is never replaced, not even with --overwrite.
                val existingData = storageService.loadPlayerDataForUpdate(uuid, group, null)
                if (existingData != null && !overwrite) {
                    skipped++
                    continue
                }

                val success = write(uuid, group, playerExport, overwrite, recipient)

                if (success) {
                    imported++
                } else {
                    failed++
                    errors.add(messages.getRawFor(recipient, "export-text-save-failed-player").fill("player" to playerExport.player.name))
                }
            } catch (e: Exception) {
                failed++
                errors.add(messages.getRawFor(recipient, "export-text-import-error-player").fill("player" to playerExport.player.name, "error" to messages.describe(recipient, e)))
            }
        }

        val message = messages.getRawFor(recipient, "export-text-bulk-summary").fill(
            "imported" to imported.toString(), "skipped" to skipped.toString(), "failed" to failed.toString()
        )

        Logging.info("Bulk import to group $group: imported=$imported, skipped=$skipped, failed=$failed")

        return ImportResult(
            success = failed == 0,
            playersImported = imported,
            playersSkipped = skipped,
            playersFailed = failed,
            errors = errors,
            message = message
        )
    }

    private fun resolveFile(filePath: String): File? {
        // Try as absolute path first
        val absoluteFile = File(filePath)
        if (absoluteFile.exists()) return absoluteFile

        // Try in exports directory
        val exportFile = File(exportDir, filePath)
        if (exportFile.exists()) return exportFile

        // Try with .json extension
        val withExtension = File(exportDir, "$filePath.json")
        if (withExtension.exists()) return withExtension

        return null
    }
}
