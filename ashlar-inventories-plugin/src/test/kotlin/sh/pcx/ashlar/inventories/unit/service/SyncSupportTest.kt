package sh.pcx.ashlar.inventories.unit.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import sh.pcx.ashlar.inventories.internal.config.SyncMode
import sh.pcx.ashlar.inventories.internal.model.ConflictStrategy
import sh.pcx.ashlar.inventories.internal.service.SyncSupport
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

@DisplayName("SyncSupport")
class SyncSupportTest {

    @Test
    @DisplayName("only REDIS sync starts; the other modes are refused with the reason")
    fun onlyRedis() {
        assertNull(SyncSupport.modeError(SyncMode.REDIS))
        val notifyError = SyncSupport.modeError(SyncMode.MYSQL_NOTIFY)
        assertNotNull(notifyError)
        assertTrue(notifyError!!.contains("not implemented") && notifyError.contains("OFF"), notifyError)
        val messagingError = SyncSupport.modeError(SyncMode.PLUGIN_MESSAGING)
        assertNotNull(messagingError)
        assertTrue(messagingError!!.contains("removed") && messagingError.contains("OFF"), messagingError)
    }

    @Test
    @DisplayName("conflict strategies other than last-write-wins are warned about")
    fun conflictStrategies() {
        assertNull(SyncSupport.conflictWarning(ConflictStrategy.LAST_WRITE_WINS))
        ConflictStrategy.entries.filter { it != ConflictStrategy.LAST_WRITE_WINS }.forEach {
            assertNotNull(SyncSupport.conflictWarning(it), "$it")
        }
    }

    @Test
    @DisplayName("a LinkageError while sync starts turns sync off with a clear message, cleans up and does not reach the plugin")
    fun linkageErrorTurnsOnlySyncOff() = runBlocking {
        val records = mutableListOf<LogRecord>()
        val logger = Logger.getLogger("xInventories-sync-start-test").apply {
            useParentHandlers = false
            addHandler(object : Handler() {
                override fun publish(record: LogRecord) { records += record }
                override fun flush() = Unit
                override fun close() = Unit
            })
        }
        Logging.init(logger, false)
        var cleanedUp = false

        val started: String? = SyncSupport.startOrNull(
            start = { throw NoClassDefFoundError("redis/clients/authentication/core/Token") },
            cleanUp = { cleanedUp = true }
        )

        assertNull(started)
        assertTrue(cleanedUp, "the half-started service is shut down")
        val message = records.single().message
        assertTrue(message.contains("Network sync could not start"), message)
        assertTrue(message.contains("NoClassDefFoundError") && message.contains("redis/clients/authentication/core/Token"), message)
        assertTrue(message.contains("network sync is OFF") && message.contains("The rest of Ashlar Inventories runs normally"), message)
    }

    @Test
    @DisplayName("an exception from the clean-up after a failed start is swallowed too; a working start is returned")
    fun cleanUpFailureAndSuccess() = runBlocking {
        val failed: String? = SyncSupport.startOrNull(
            start = { throw IllegalStateException("boom") },
            cleanUp = { throw NoClassDefFoundError("again") }
        )
        assertNull(failed)
        assertEquals("sync", SyncSupport.startOrNull(start = { "sync" }))
    }

    @Test
    @DisplayName("cancellation is passed on, not taken for a failed start")
    fun cancellationPassesThrough() {
        assertThrows<CancellationException> {
            runBlocking { SyncSupport.startOrNull<String>(start = { throw CancellationException("stop") }) }
        }
    }
}
