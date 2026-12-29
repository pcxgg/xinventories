package sh.pcx.ashlar.inventories.internal.model.legacy.model

/**
 * Storage type enum.
 */
enum class StorageType {
    YAML,
    SQLITE,
    MYSQL,

    /** MariaDB through its own driver (downloaded on first use); same settings as MySQL. */
    MARIADB,

    /** PostgreSQL (driver downloaded on first use). */
    POSTGRESQL
}
