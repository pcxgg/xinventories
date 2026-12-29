package sh.pcx.ashlar.inventories.internal.util

import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Logger
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider
import java.util.concurrent.ConcurrentHashMap

/**
 * Where the libraries xInventories loads in its own class loader (HikariCP, Jedis) log to: the
 * plugin's own logger. Without a provider, SLF4J found none in that class loader and printed
 * "No SLF4J providers were found" (three lines on the server's standard error, which the server
 * logs at ERROR) the first time a database or Redis connection was made, and dropped everything
 * the libraries logged.
 *
 * Warnings and errors go to the console as warnings, with the library's logger and the error's
 * own text but no stack trace (the plugin reports a failed connection itself, at SEVERE, once);
 * everything below them only with `debug: true`. Registered in
 * META-INF/services/org.slf4j.spi.SLF4JServiceProvider.
 *
 * It writes to the logger [Logging] was given ([target], [debug]) rather than through [Logging]
 * itself, so a library that logs from inside a test double of [Logging] (MockK logs through
 * SLF4J too) does not call back into it.
 */
class Slf4jBridge : SLF4JServiceProvider {
    companion object {
        /** The plugin's logger; set by [Logging.init]. Nothing is written before. */
        @Volatile
        internal var target: java.util.logging.Logger? = null

        /** Whether `debug: true` is set; follows [Logging.setDebug]. */
        @Volatile
        internal var debug: Boolean = false
    }

    private val loggers = ConcurrentHashMap<String, Logger>()
    private val loggerFactory = ILoggerFactory { name -> loggers.computeIfAbsent(name) { BridgeLogger(it) } }
    private val markerFactory = BasicMarkerFactory()
    private val mdcAdapter = NOPMDCAdapter()

    override fun getLoggerFactory(): ILoggerFactory = loggerFactory
    override fun getMarkerFactory(): IMarkerFactory = markerFactory
    override fun getMDCAdapter(): MDCAdapter = mdcAdapter
    override fun getRequestedApiVersion(): String = "2.0.99"
    override fun initialize() = Unit

    /** One library logger, by name (`com.zaxxer.hikari.pool.HikariPool`). */
    private class BridgeLogger(loggerName: String) : LegacyAbstractLogger() {
        init {
            name = loggerName
        }

        private val shortName = loggerName.substringAfterLast('.')

        override fun isTraceEnabled() = debug
        override fun isDebugEnabled() = debug
        override fun isInfoEnabled() = debug
        override fun isWarnEnabled() = true
        override fun isErrorEnabled() = true
        override fun getFullyQualifiedCallerName(): String? = null

        override fun handleNormalizedLoggingCall(
            level: Level,
            marker: Marker?,
            messagePattern: String?,
            arguments: Array<out Any?>?,
            throwable: Throwable?
        ) {
            val text = MessageFormatter.basicArrayFormat(messagePattern, arguments) +
                (throwable?.let { " ($it)" } ?: "")
            val logger = target ?: return
            when (level) {
                Level.ERROR, Level.WARN -> logger.warning("$shortName: $text")
                else -> if (debug) logger.info("[DEBUG] $shortName: $text")
            }
        }
    }
}
