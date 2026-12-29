package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.internal.model.PlayerData
import java.io.File

/**
 * Outcome of loading one player data entry.
 *
 * "There is no entry" and "there is an entry but it could not be read" must never be confused:
 * the first may be answered with an empty inventory, the second must leave both the player and
 * the stored record alone, or the next save replaces good data with nothing.
 */
sealed interface LoadResult {

    /**
     * The entry was read. [PlayerData.unreadableItems] counts items that could not be read and are
     * missing from [data]; when non-zero the raw record was copied to [quarantinedTo] first. A
     * record with unreadable items that could not be copied is reported as [Failed] instead.
     */
    data class Found(val data: PlayerData, val quarantinedTo: File? = null) : LoadResult

    /** There is no entry for this key. */
    data object Missing : LoadResult

    /**
     * The entry could not be read: storage unreachable, or the record is corrupt. A corrupt record
     * was copied to [quarantinedTo] when that was possible.
     */
    data class Failed(val error: Throwable, val quarantinedTo: File? = null) : LoadResult

    /** The data when found, null when missing or failed. */
    val dataOrNull: PlayerData?
        get() = (this as? Found)?.data
}

/**
 * Thrown by a storage backend when a record exists but its content is not valid player data, as
 * opposed to the backend itself failing (I/O, connection). Corrupt records are quarantined.
 */
class CorruptRecordException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Thrown to a writer that loads a record to change and save it ([LoadResult.Failed]): the record
 * exists but could not be read, so it must not be replaced by a new or partial one.
 */
class UnreadableRecordException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * A record read back older than the version the previous server said it wrote (network handoff),
 * and it stayed that way for as long as the load waited.
 */
class StaleRecordException(message: String) : Exception(message)

/**
 * Storage cannot be reached right now (it never connected since the start, or the connection was
 * lost): nothing was read. Not a statement about the record, which may well exist.
 */
class StorageUnavailableException(message: String) : Exception(message)

/** What [Storage.savePlayerDataIfNewer] did. */
sealed interface ConditionalSaveResult {

    /** The record was written. */
    data object Written : ConditionalSaveResult

    /** Storage holds [storedVersion], the same as the record's version or newer; nothing was written. */
    data class NotNewer(val storedVersion: Long) : ConditionalSaveResult
}

/**
 * Every stored record of one player: the ones that were read ([data], keyed like
 * [Storage.loadAllPlayerData]) and the ones that exist but could not be read ([failures], keyed by
 * record name, a file or `group_GAMEMODE`; the key `*` when the backend could not be read at all).
 * Bulk readers (storage conversion, backups, the item format scan) report [failures] instead of
 * treating those records as absent.
 */
data class AllPlayerDataResult(
    val data: Map<String, PlayerData>,
    val failures: Map<String, Throwable> = emptyMap()
)
