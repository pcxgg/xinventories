package sh.pcx.ashlar.inventories.internal.import

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.ImportSourceConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.toMortar
import sh.pcx.mortar.storage.DataSources
import java.sql.Connection
import java.sql.PreparedStatement
import java.util.UUID

/**
 * Where an import source's database is (`import-sources.<id>` in config.yml, or the source
 * plugin's own config). One plain connection per import step; nothing is pooled or kept open.
 * MariaDB's and PostgreSQL's drivers are the feature sets storage uses too.
 */
internal data class ImportDatabase(val server: SqlServer, val config: SqlServerConfig) {

    /** Opens a connection; the caller closes it. Blocking: call off the server thread. */
    fun connect(plugin: PluginContext): Connection {
        server.feature?.let { plugin.driverLoader(it) }
        val pool = DataSources.create(
            server.toMortar(config.copy(pool = config.pool.copy(maximumPoolSize = 1)), ""),
            plugin.plugin.dataFolder.toPath(), "Ashlar-Inventories import"
        )
        try {
            return PoolOfOne(pool.connection, pool)
        } catch (e: Exception) {
            pool.close()
            throw e
        }
    }

    /** Takes its pool with it. */
    private class PoolOfOne(connection: Connection, private val pool: AutoCloseable) : Connection by connection {
        private val own = connection
        override fun close() = pool.use { own.close() }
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
