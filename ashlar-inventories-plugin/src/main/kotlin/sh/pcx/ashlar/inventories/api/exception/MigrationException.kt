package sh.pcx.ashlar.inventories.api.exception

/**
 * Exception thrown when a migration operation fails.
 */
class MigrationException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
