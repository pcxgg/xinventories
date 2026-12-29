package sh.pcx.ashlar.inventories.internal.import

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.ImportSourceConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.JdbcDrivers
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.storage.certificateRefusal
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import java.sql.Connection
import java.sql.Driver
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.util.Properties
import java.util.UUID

/**
 * Where an import source's database is (`import-sources.<id>` in config.yml, or the source
 * plugin's own config). One plain connection per import step; nothing is pooled or kept open.
 * MariaDB's and PostgreSQL's drivers are the feature sets storage uses too.
 */
internal data class ImportDatabase(val server: SqlServer, val config: SqlServerConfig) {

    /** Opens a connection; the caller closes it. Blocking: call off the server thread. */
    fun connect(plugin: PluginContext): Connection = try {
        open(plugin)
    } catch (e: Exception) {
        throw certificateRefusal(server, config, e) ?: e
    }

    private fun open(plugin: PluginContext): Connection {
        val url = server.jdbcUrl(config)
        val feature = server.feature ?: return DriverManager.getConnection(url, config.username, config.password)
        val loader = plugin.driverLoader(feature)
        val driver = Class.forName(server.driverClass, true, loader).getDeclaredConstructor().newInstance() as Driver
        val properties = Properties().apply {
            setProperty("user", config.username)
            setProperty("password", config.password)
        }
        return driver.connect(url, properties) ?: error("The ${server.displayName} driver did not accept $url")
    }

    /** [name] quoted as a table name for this database. */
    fun table(name: String): String =
        if (server.dialect == SqlDialect.POSTGRESQL) "\"$name\"" else "`$name`"

    /** Binds a UUID: PostgreSQL tables use the uuid type, MySQL ones text. */
    fun bindUuid(statement: PreparedStatement, index: Int, uuid: UUID) {
        if (server.dialect == SqlDialect.POSTGRESQL) statement.setObject(index, uuid) else statement.setString(index, uuid.toString())
    }

    override fun toString(): String = "${server.displayName} ${config.host}:${config.port}/${config.database}"

    companion object {
        /** MYSQL, MARIADB, POSTGRES or POSTGRESQL; null for anything else (MongoDB, H2, SQLite). */
        fun serverType(name: String?): SqlServer? = when (name?.trim()?.uppercase()) {
            "MYSQL" -> SqlServer.MYSQL
            "MARIADB" -> SqlServer.MARIADB
            "POSTGRES", "POSTGRESQL" -> SqlServer.POSTGRESQL
            else -> null
        }

        /** The database of [source]; null when its host is blank (not configured) or its type is not one of these. */
        fun from(source: ImportSourceConfig): ImportDatabase? {
            if (source.server.host.isBlank()) return null
            val server = serverType(source.type) ?: return null
            return ImportDatabase(server, source.server)
        }
    }
}
