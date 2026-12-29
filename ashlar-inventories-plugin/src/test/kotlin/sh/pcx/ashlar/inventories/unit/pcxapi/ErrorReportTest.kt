package sh.pcx.ashlar.inventories.unit.pcxapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.pcxapi.ErrorReport

@DisplayName("Error report body")
class ErrorReportTest {

    private fun body(report: ErrorReport): JsonObject = Json.parseToJsonElement(report.toJson()) as JsonObject

    private fun JsonObject.text(name: String) = this[name]!!.jsonPrimitive.content

    @Test
    fun `the body has the documented fields and reads back`() {
        val report = ErrorReport.of(
            "xinventories", "1.3.0", "Paper 26.3-41", "26.3", "21.0.5",
            "java.lang.IllegalStateException: closed\n\tat x.y(Z.java:1) \"q\" \\ \u0001",
            "storage:\n  type: sqlite\n", "after reload"
        )
        val body = body(report)
        assertEquals("xinventories", body.text("plugin"))
        assertEquals("1.3.0", body.text("plugin_version"))
        assertEquals("Paper 26.3-41", body.text("platform"))
        assertEquals("26.3", body.text("minecraft_version"))
        assertEquals("21.0.5", body.text("java_version"))
        assertEquals("java.lang.IllegalStateException: closed\n\tat x.y(Z.java:1) \"q\" \\ \u0001", body.text("error"))
        assertEquals("storage:\n  type: sqlite\n", body.text("config"))
        assertEquals("after reload", body.text("notes"))
    }

    @Test
    fun `optional fields are left out and a missing error is said plainly`() {
        val body = body(ErrorReport.of("xinventories", "1.0.0", "", "26.3", "21", "", "", ""))
        assertFalse("config" in body)
        assertFalse("notes" in body)
        assertEquals("unknown", body.text("platform"))
        assertEquals("No error was recorded since the server started.", body.text("error"))
    }

    @Test
    fun `fields are cut to the service's limits before the preview`() {
        val report = ErrorReport.of(
            "xinventories", "1.0.0", "p".repeat(100), "26.3", "21",
            "e".repeat(200_000), "c".repeat(100_000), "n".repeat(5_000)
        )
        assertEquals(ErrorReport.SHORT_LIMIT, report.platform.length)
        assertEquals(ErrorReport.ERROR_LIMIT, report.error.length)
        assertEquals(ErrorReport.CONFIG_LIMIT, report.config.length)
        assertEquals(ErrorReport.NOTES_LIMIT, report.notes.length)
        assertTrue(report.toJson().length < 256 * 1024, "under the service's body limit")
        assertTrue(report.preview().contains(report.error))
    }
}
