package sh.pcx.ashlar.inventories.integration.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.lang.reflect.Proxy
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import java.sql.SQLTransientConnectionException
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * A read the caller gave up on (StorageService stops waiting for a database that went away) and
 * that fails afterwards, when the pool's connection-timeout runs out, is not reported as an
 * unreadable record: seen as a late SEVERE "Could not read the inventory ... treated as
 * unreadable" in the e2e mysql environment, half a minute after the outage was already handled.
 * A read nobody gave up on is still reported.
 */
@DisplayName("A storage read its caller gave up on")
class AbandonedReadTest {

    @TempDir
    lateinit var folder: Path

    private val records = mutableListOf<LogRecord>()
    private val uuid = UUID(0xABA, 1)

    private fun storage(onQuery: () -> Unit, failure: SQLException = NO_CONNECTION): SqliteStorage {
        Logging.init(Logger.getLogger("AbandonedReadTest-${System.nanoTime()}").apply {
            useParentHandlers = false
            addHandler(object : Handler() {
                override fun publish(record: LogRecord) { records += record }
                override fun flush() = Unit
                override fun close() = Unit
            })
        }, false)
        val dataFolder = folder.toFile()
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { this@mockk.dataFolder } returns dataFolder
        }
        val storage = SqliteStorage(plugin, "abandoned.db")
        runBlocking { storage.initialize() }
        // The pool waited for a connection that never came and gave up.
        val failing = Proxy.newProxyInstance(Connection::class.java.classLoader, arrayOf(Connection::class.java)) { _, _, _ ->
            onQuery()
            throw failure
        } as Connection
        storage.connections = { failing }
        return storage
    }

    private fun severe() = records.filter { it.level == Level.SEVERE }.map { it.message }

    @Test
    fun `a read that fails after its caller gave up is not reported`() {
        lateinit var reader: Job
        val storage = storage(onQuery = { reader.cancel() })

        val outcome = runBlocking {
            // Lazy: the read must not reach the query before `reader` is set.
            val read = async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL)
            }
            reader = read
            runCatching { read.await() }
        }

        assertInstanceOf(CancellationException::class.java, outcome.exceptionOrNull())
        assertTrue(severe().isEmpty(), "nothing reported: ${severe()}")
    }

    @Test
    fun `a read that finds no connection while its caller still waits is reported as that, not as unreadable`() {
        val storage = storage(onQuery = {})

        val result = runBlocking { storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) }

        assertInstanceOf(LoadResult.Failed::class.java, result)
        val said = records.filter { it.level.intValue() >= Level.WARNING.intValue() }.map { it.message }
        assertEquals(1, said.size, "$said")
        assertTrue(said.single().startsWith("The inventory of $uuid in group 'survival' (SURVIVAL) was not read: the connection to"), "$said")
        assertTrue(said.single().contains("request timed out after 30000ms"), "$said")
    }

    @Test
    fun `a read that fails for any other reason is reported as unreadable`() {
        val storage = storage(onQuery = {}, failure = SQLException("no such column: gamemode", "42S22"))

        val result = runBlocking { storage.loadPlayerDataResult(uuid, "survival", GameMode.SURVIVAL) }

        assertInstanceOf(LoadResult.Failed::class.java, result)
        assertTrue(severe().any { it.startsWith("Could not read the inventory of $uuid") }, "${severe()}")
    }

    private companion object {
        val NO_CONNECTION = SQLTransientConnectionException("xInventories-MySQL - Connection is not available, request timed out after 30000ms")
    }
}
