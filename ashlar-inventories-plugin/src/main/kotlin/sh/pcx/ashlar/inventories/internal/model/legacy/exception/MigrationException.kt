package sh.pcx.ashlar.inventories.internal.model.legacy.exception

/**
 * Exception thrown when a migration operation fails.
 */
class MigrationException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
