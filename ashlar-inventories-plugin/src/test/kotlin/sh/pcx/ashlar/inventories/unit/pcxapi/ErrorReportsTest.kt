package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.pcxapi.ErrorReports
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Level
import java.util.logging.Logger

/** Preparing an error report: the last error, the preview the admin reads, and the confirm window. */
@DisplayName("Error reports")
class ErrorReportsTest {

    @TempDir
    lateinit var folder: File

    private val now = AtomicLong(1_000_000)
    private val server = ErrorReports.Environment("xinventories", "1.3.0", "Paper 26.3", "26.3", "21.0.5")

    @Test
    fun `the last severe error or warning with an exception is remembered`() {
        val reports = ErrorReports(folder) { now.get() }
        val logger = Logger.getAnonymousLogger()
        logger.useParentHandlers = false
        logger.addHandler(reports.handler())

        logger.warning("just a warning")
        assertEquals("", reports.lastError())
        logger.log(Level.WARNING, "a warning with a cause", IllegalStateException("boom"))
        assertTrue(reports.lastError().contains("a warning with a cause"))
        assertTrue(reports.lastError().contains("java.lang.IllegalStateException: boom"))
        logger.severe("database gone")
        assertTrue(reports.lastError().contains("SEVERE: database gone"))
        logger.info("fine again")
        assertTrue(reports.lastError().contains("database gone"))
    }

    @Test
    fun `the preview file holds exactly what will be sent with secrets stripped`() {
        val reports = ErrorReports(folder) { now.get() }
        val report = reports.prepare(
            "console", server, "storage:\n  mysql:\n    password: \"hunter2\"\n    port: 3306\n", "after reload"
        )

        val preview = File(folder, ErrorReports.PREVIEW_FILE).readText()
        assertEquals(report.preview(), preview)
        assertFalse(preview.contains("hunter2"))
        assertFalse(report.toJson().contains("hunter2"))
        assertTrue(preview.contains("port: 3306"))
        assertTrue(preview.contains("after reload"))
    }

    @Test
    fun `a report is only for who prepared it and only for five minutes`() {
        val reports = ErrorReports(folder) { now.get() }
        reports.prepare("console", server, "", "")
        assertNull(reports.take("someone-else"))
        assertNotNull(reports.take("console"))
        assertNull(reports.take("console"), "taken once")

        reports.prepare("console", server, "", "")
        now.addAndGet(ErrorReports.CONFIRM_MS + 1)
        assertNull(reports.take("console"), "expired")
    }
}
