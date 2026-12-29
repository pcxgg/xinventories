package sh.pcx.ashlar.inventories.internal.model.legacy.model

import java.time.Instant

/**
 * Backup metadata.
 */
data class BackupMetadata(
    val id: String,
    val name: String,
    val timestamp: Instant,
    val playerCount: Int,
    val sizeBytes: Long,
    val storageType: StorageType,
    val compressed: Boolean
)
