package sh.pcx.ashlar.inventories.internal.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.storage.DataSources
import java.time.Duration

/** MySQL, MariaDB or PostgreSQL storage, through Mortar's pool. */
class PooledSqlStorage(
    plugin: PluginContext,
    val server: SqlServer,
    private val config: SqlServerConfig,
    tablePrefix: String = SqlSchema.DEFAULT_PREFIX
) : SqlStorage(plugin, SqlSchema(server.dialect, tablePrefix)) {

    override val name = server.displayName

    override val dispatcher get() = Dispatchers.IO

    override fun settings() = server.toMortar(config, schema.prefix)

    /** A copy of the player data table next to it: `<prefix>player_data_bak_<stamp>`. */
    override suspend fun doBackupPlayerData(stamp: String): String {
        val target = "${schema.playerData}_bak_$stamp"
        db { conn -> conn.createStatement().use { stmt -> schema.copyPlayerData(target).forEach { stmt.execute(it) } } }
        return "table $target"
    }

    override suspend fun doGetStorageSize(): Long = db { conn ->
        val query = if (server.dialect == SqlDialect.POSTGRESQL) {
            "SELECT pg_total_relation_size(CAST(? AS regclass)) AS size"
        } else {
            "SELECT data_length + index_length AS size FROM information_schema.tables " +
                "WHERE table_schema = DATABASE() AND table_name = ?"
        }
        conn.prepareStatement(query).use { stmt ->
            stmt.setString(1, schema.playerData)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getLong("size") else -1L }
        }
    }

    // Asked past the pool: a database that went away is noticed in seconds, not after the pool's
    // connection-timeout (30 s in the bundled config), and one that is back at once.
    override suspend fun doIsHealthy(): Boolean = withContext(dispatcher) {
        try {
            DataSources.probe(settings(), plugin.plugin.dataFolder.toPath(), POOL_NAME, HEALTH_CHECK_TIMEOUT)
            true
        } catch (e: Exception) {
            Logging.debug { "${server.displayName} health check failed: ${e.message}" }
            false
        }
    }

    companion object {
        /** Room for Floodgate names (a prefix plus a Bedrock gamertag) and other long names. */
        const val PLAYER_NAME_LENGTH = SchemaSteps.PLAYER_NAME_LENGTH

        private val HEALTH_CHECK_TIMEOUT = Duration.ofSeconds(5)
    }
}
