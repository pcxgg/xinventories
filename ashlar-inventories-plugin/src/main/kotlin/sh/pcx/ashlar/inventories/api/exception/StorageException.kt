package sh.pcx.ashlar.inventories.api.exception

/**
 * Exception thrown when a storage operation fails.
 */
class StorageException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
