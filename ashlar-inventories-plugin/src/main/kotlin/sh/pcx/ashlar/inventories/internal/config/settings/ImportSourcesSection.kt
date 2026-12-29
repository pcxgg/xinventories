package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.Renamed
import sh.pcx.mortar.config.Secret
import sh.pcx.mortar.core.config.sections.StorageSettings

/** `import-sources` in config.yml: where other plugins keep what `/ashinv import` reads. */
data class ImportSourcesSection(
    val husksync: HuskSyncSection,
    val mpdb: MpdbSection,
)

/** A database another plugin keeps its data in. */
data class ImportServer(
    val type: String,
    val host: String,
    val port: Int,
    val database: String,
    val username: String,
    val password: String,
    val ssl: Boolean,
    val sslVerify: Boolean,
    val properties: Map<String, String>,
)

/** `import-sources.husksync` in config.yml. */
data class HuskSyncSection(
    @Comment("Leave host empty to use HuskSync's own plugins/HuskSync/config.yml.")
    @Default("MYSQL")
    val type: String,

    @Default("")
    val host: String,

    @Default("3306")
    val port: Int,

    @Default("HuskSync")
    val database: String,

    @Default("root")
    val username: String,

    @Secret @Default("")
    val password: String,

    @Comment("Encrypt the connection.")
    @Default("false") @Renamed(from = "use-ssl", since = 5)
    val ssl: Boolean,

    @Comment("With ssl: check the server's certificate, as in storage.mysql.ssl-verify.")
    @Default("true")
    @Renamed(from = "ssl", since = 5, values = ["true: false", "*: true"], keep = true, warning = StorageSettings.SSL_VERIFY_OFF)
    val sslVerify: Boolean,

    @Comment("Extra JDBC driver properties, as in storage.mysql.properties.")
    val properties: Map<String, String>,

    @Default("husksync_users")
    val usersTable: String,

    @Default("husksync_user_data")
    val userDataTable: String,
) {
    /** The connection settings. */
    fun server(): ImportServer = ImportServer(type, host, port, database, username, password, ssl, sslVerify, properties)
}

/** `import-sources.mpdb` in config.yml. */
data class MpdbSection(
    @Comment(
        "MySQLPlayerDataBridge must be installed on the server running the import: only it can",
        "decode its item format.",
    )
    @Default("MYSQL")
    val type: String,

    @Default("")
    val host: String,

    @Default("3306")
    val port: Int,

    @Default("minecraft")
    val database: String,

    @Default("root")
    val username: String,

    @Secret @Default("")
    val password: String,

    @Comment("Encrypt the connection.")
    @Default("false") @Renamed(from = "use-ssl", since = 5)
    val ssl: Boolean,

    @Comment("With ssl: check the server's certificate, as in storage.mysql.ssl-verify.")
    @Default("true")
    @Renamed(from = "ssl", since = 5, values = ["true: false", "*: true"], keep = true, warning = StorageSettings.SSL_VERIFY_OFF)
    val sslVerify: Boolean,

    @Comment("Extra JDBC driver properties, as in storage.mysql.properties.")
    val properties: Map<String, String>,

    @Default("mpdb_inventory")
    val inventoryTable: String,

    @Default("mpdb_enderchest")
    val enderChestTable: String,

    @Default("mpdb_experience")
    val experienceTable: String,
) {
    /** The connection settings. */
    fun server(): ImportServer = ImportServer(type, host, port, database, username, password, ssl, sslVerify, properties)
}
