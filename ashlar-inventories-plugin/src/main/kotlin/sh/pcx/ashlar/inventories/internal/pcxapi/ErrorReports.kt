package sh.pcx.ashlar.inventories.internal.pcxapi

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord

/**
 * The two halves of `/ashinv report`: remembering the plugin's last error, and holding a prepared
 * report until the admin who asked for it confirms. Nothing is sent from here and nothing is sent
 * automatically; the report is written to [PREVIEW_FILE] so the admin can read every byte that
 * will go out, and only [take] hands it to the command that sends it. Any thread.
 */
class ErrorReports(private val dataFolder: File, private val clock: () -> Long = System::currentTimeMillis) {

    /** Facts about the server that go into a report. */
    data class Environment(
        val plugin: String,
        val pluginVersion: String,
        val platform: String,
        val minecraftVersion: String,
        val javaVersion: String
    )

    private data class Pending(val report: ErrorReport, val expires: Long)

    private val pending = ConcurrentHashMap<String, Pending>()
    private val lastError = LastError()

    /** The handler to add to the plugin's logger, so its errors are remembered. */
    fun handler(): Handler = lastError

    /** The last error the plugin logged, with its stack trace; empty when there was none. */
    fun lastError(): String = lastError.text

    /**
     * Builds a report for [requester] (a player's UUID or "console"), writes it to [PREVIEW_FILE]
     * and keeps it for [CONFIRM_MS]. Blocking file work.
     *
     * @param configText the config.yml as it is on disk; it is stripped here
     */
    fun prepare(requester: String, environment: Environment, configText: String?, notes: String?): ErrorReport {
        val report = ErrorReport.of(
            environment.plugin, environment.pluginVersion, environment.platform, environment.minecraftVersion,
            environment.javaVersion, lastError(), Secrets.strip(configText), notes?.trim() ?: ""
        )
        dataFolder.mkdirs()
        File(dataFolder, PREVIEW_FILE).writeText(report.preview(), Charsets.UTF_8)
        pending[requester] = Pending(report, clock() + CONFIRM_MS)
        return report
    }

    /** The report [requester] prepared, if it has not expired; it is removed either way. */
    fun take(requester: String): ErrorReport? {
        val waiting = pending.remove(requester) ?: return null
        return if (clock() > waiting.expires) null else waiting.report
    }

    /** Remembers the newest SEVERE record, or WARNING with an exception, as text. */
    private class LastError : Handler() {

        @Volatile
        var text: String = ""
            private set

        override fun publish(record: LogRecord?) {
            if (record == null) return
            val level = record.level.intValue()
            val severe = level >= Level.SEVERE.intValue()
            val warningWithException = record.thrown != null && level >= Level.WARNING.intValue()
            if (!severe && !warningWithException) return
            val out = StringWriter()
            out.append(Instant.ofEpochMilli(record.millis).toString()).append(' ')
                .append(record.level.name).append(": ")
                .append(record.message ?: "").append('\n')
            record.thrown?.printStackTrace(PrintWriter(out))
            text = out.toString()
        }

        override fun flush() {}

        override fun close() {}
    }

    companion object {
        /** The prepared report as plain text, in the data folder. */
        const val PREVIEW_FILE = "report-preview.txt"

        /** How long a prepared report waits for its confirm. */
        const val CONFIRM_MS = 5 * 60 * 1000L
    }
}
