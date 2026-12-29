package sh.pcx.ashlar.inventories.internal.model.legacy.exception

/**
 * Exception thrown when a storage operation fails.
 */
class StorageException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
