package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.PoolConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import sh.pcx.ashlar.inventories.internal.storage.PooledSqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SchemaSteps
import sh.pcx.mortar.storage.Migrations
import sh.pcx.mortar.storage.StorageException
import sh.pcx.ashlar.inventories.internal.import.ImportDatabase
import sh.pcx.ashlar.inventories.internal.storage.SqlServer
import sh.pcx.ashlar.inventories.internal.storage.SqlStorage
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.query.SqlDialect
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.StorageContract
import sh.pcx.ashlar.inventories.testkit.TestDatabases
import java.sql.Connection
import java.sql.DriverManager
import java.util.OptionalLong
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * The kit's storage contract on Ashlar Inventories' SQL storage ([SqlStorage] and [SchemaMigrator]).
 * Its own operations are tested in the other classes of this package.
 */
abstract class XInventoriesStorageContract : StorageContract<SqlStorage>() {

    protected abstract val dialect: SqlDialect

    private val mortarDialect get() = sh.pcx.mortar.storage.SqlDialect.valueOf(dialect.name)

    protected val schema: SqlSchema by lazy { SqlSchema(dialect, tablePrefix()) }

    private val logger = Logger.getLogger("StorageContract-${javaClass.simpleName}").apply { useParentHandlers = false }

    @BeforeEach
    fun captureInfos() {
        // What the schema code reports at info level. The fixed lines every start and stop logs
        // ("SQLite storage initialized successfully", "... shut down") say nothing about the schema.
        logger.handlers.forEach(logger::removeHandler)
        logger.addHandler(object : Handler() {
            override fun publish(record: LogRecord) {
                val message = record.message ?: return
                if (record.level == Level.INFO && !message.startsWith("[DEBUG]") &&
                    !message.endsWith("storage initialized successfully") && !message.endsWith("storage shut down")
                ) {
                    infos.add(message)
                }
            }

            override fun flush() {}
            override fun close() {}
        })
        Logging.init(logger, debug = false)
    }

    protected fun plugin(): MockedPlugin {
        val folder = dataFolder.toFile()
        return mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns folder
        }
    }

    override fun init(storage: SqlStorage) = runBlocking { storage.initialize() }

    override fun shutdown(storage: SqlStorage) = runBlocking { storage.shutdown() }

    override fun mysql(): Boolean = dialect == SqlDialect.MYSQL

    override fun currentVersion(): Int = SchemaSteps.of(schema).latest()

    override fun schemaVersion(connection: Connection): Int = SchemaSteps.of(schema).currentVersion(connection, schema.prefix)

    override fun steps(): List<Step> = SchemaSteps.of(schema).steps().map { step ->
        Step(step.version(), step.description()) { connection -> step.body().apply(connection, mortarDialect, schema.prefix) }
    }

    override fun migrate(connection: Connection, steps: List<Step>) {
        val migrations = steps.map { step -> Migrations.Step(step.version, step.description) { c, _, _ -> step.body.apply(c) } }
        Migrations(migrations).migrate(connection, mortarDialect, schema.prefix, System.currentTimeMillis())
    }

    override fun recordVersion(connection: Connection, version: Int) {
        connection.prepareStatement(
            "INSERT INTO ${schema.schemaVersion} (version, applied_at) VALUES (?, 0)"
        ).use { stmt ->
            stmt.setInt(1, version)
            stmt.executeUpdate()
        }
    }

    override fun refusal(): Class<out Throwable> = StorageException::class.java

    override fun notReady(): Class<out Throwable> = IllegalStateException::class.java

    /** Ashlar Inventories never asks the database for its clock (see the MySQL test's reason). */
    override fun storageClock(storage: SqlStorage): OptionalLong = OptionalLong.empty()

    @Test
    @Disabled(
        "Ashlar Inventories has no read-only storage client: every server that uses the database migrates it " +
            "(the template's read-only mode is for proxies, and Ashlar Inventories' Velocity companion has no storage)."
    )
    override fun aReadOnlyClientWaitsUntilAWriterHasCreatedTheSchema() {
    }
}

@DisplayName("Storage contract (SQLite)")
class SqliteStorageContractTest : XInventoriesStorageContract() {

    override val dialect = SqlDialect.SQLITE

    override fun tablePrefix(): String = SqlSchema.DEFAULT_PREFIX

    override fun newStorage(readOnly: Boolean): SqlStorage = SqliteStorage(plugin(), "data/test.db", tablePrefix())

    override fun connect(): Connection {
        val file = dataFolder.resolve("data/test.db")
        file.parent.toFile().mkdirs()
        return DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}")
    }
}

/** Runs when [TestDatabases.MYSQL_URL] names a MySQL or MariaDB server (MySQL's driver, as servers ship it). */
@DisplayName("Storage contract (MySQL/MariaDB)")
@EnabledIfEnvironmentVariable(named = TestDatabases.MYSQL_URL, matches = ".+")
class MysqlStorageContractTest : XInventoriesStorageContract() {

    override val dialect = SqlDialect.MYSQL

    private val server = TestDatabases.mysql()

    private val config = SqlServerConfig(
        host = server.host,
        port = server.port,
        database = server.database,
        username = server.user,
        password = server.password,
        pool = PoolConfig(maximumPoolSize = 3, minimumIdle = 1, connectionTimeout = 10_000)
    )

    override fun tablePrefix(): String = server.prefix

    override fun newStorage(readOnly: Boolean): SqlStorage =
        PooledSqlStorage(plugin(), SqlServer.MYSQL, config, tablePrefix())

    override fun connect(): Connection =
        ImportDatabase(SqlServer.MYSQL, config).connect(plugin())

    @Test
    @Disabled(
        "Ashlar Inventories stamps record versions with each server's own clock and never reads the database's: " +
            "a save's version is above every version that server has seen for the slot and at least its own " +
            "time (StorageService.stampVersion), so a server whose clock is behind still writes above what it loaded."
    )
    override fun aSharedDatabaseReportsItsClockAndALocalFileLeavesItToThisMachine() {
    }
}
