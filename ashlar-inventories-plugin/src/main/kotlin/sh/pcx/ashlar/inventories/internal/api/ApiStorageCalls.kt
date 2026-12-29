package sh.pcx.ashlar.inventories.internal.api

import kotlinx.coroutines.runBlocking
import sh.pcx.ashlar.inventories.internal.model.legacy.exception.StorageException
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException

/**
 * Runs an API call that reads or changes storage. While storage cannot be reached it fails with
 * the public [StorageException] (the future completes exceptionally) rather than answering with
 * an empty result.
 */
internal fun <T> storageCall(block: suspend () -> T): T = runBlocking {
    try {
        block()
    } catch (e: StorageUnavailableException) {
        throw StorageException(e.message ?: "storage cannot be reached right now", e)
    }
}
