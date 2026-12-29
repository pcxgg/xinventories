package sh.pcx.ashlar.inventories.unit.util

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.slf4j.spi.SLF4JServiceProvider
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.Slf4jBridge
import java.util.ServiceLoader
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * HikariCP and Jedis log through SLF4J. In the plugin's own class loader there was no provider,
 * so SLF4J printed "No SLF4J providers were found" on standard error (logged by the server at
 * ERROR, three lines, seen in the e2e outage run on Paper 26.3) and dropped their messages.
 */
@DisplayName("SLF4J provider for the plugin's libraries")
class Slf4jBridgeTest {

    private val records = mutableListOf<LogRecord>()
    private val logger = Logger.getLogger("Slf4jBridgeTest").apply {
        useParentHandlers = false
        addHandler(object : Handler() {
            override fun publish(record: LogRecord) { records += record }
            override fun flush() {}
            override fun close() {}
        })
    }

    @AfterEach
    fun debugOff() = Logging.setDebug(false)

    @Test
    fun `the jar names it as its SLF4J provider`() {
        val providers = ServiceLoader.load(SLF4JServiceProvider::class.java, Slf4jBridge::class.java.classLoader)
            .map { it.javaClass.name }
        assertTrue(Slf4jBridge::class.java.name in providers, providers.toString())
    }

    @Test
    fun `warnings and errors reach the console without a stack trace, the rest only in debug`() {
        Logging.init(logger, debug = false)
        val bridge = Slf4jBridge().also { it.initialize() }
        val hikari = bridge.loggerFactory.getLogger("com.zaxxer.hikari.pool.HikariPool")

        hikari.info("HikariPool-1 - Starting...")
        hikari.error("HikariPool-1 - Exception during pool initialization.", IllegalStateException("Connection refused"))
        hikari.warn("HikariPool-1 - Thread starvation or clock leap detected (housekeeper delta={}).", "1m")

        assertEquals(listOf(Level.WARNING, Level.WARNING), records.map { it.level })
        assertEquals(
            "HikariPool: HikariPool-1 - Exception during pool initialization. (java.lang.IllegalStateException: Connection refused)",
            records[0].message
        )
        assertEquals("HikariPool: HikariPool-1 - Thread starvation or clock leap detected (housekeeper delta=1m).", records[1].message)
        assertTrue(records.none { it.thrown != null })

        Logging.setDebug(true)
        hikari.info("HikariPool-1 - Start completed.")
        assertTrue(records.last().message.endsWith("HikariPool: HikariPool-1 - Start completed."), records.last().message)
    }
}
