package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import sh.pcx.ashlar.inventories.internal.pcxapi.PluginInfo
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceNotices
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** What each answer of the PCX service turns into, in the console and on an admin's join. */
@DisplayName("PCX service notices")
class ServiceNoticesTest {

    @TempDir
    lateinit var folder: File

    private val console = CopyOnWriteArrayList<String>()

    @Volatile
    private var settings = ServiceConfig()

    private val log = ServiceNotices.Log({ console += "INFO $it" }, { console += "WARN $it" }, {})

    private fun notices(running: String) = ServiceNotices({ settings }, running, "26.3", folder, log)

    private fun info(announcements: String) = PluginInfo.parse(
        """{"latest": "1.2.0", "latest_url": "https://example.org/1.2.0", "announcements": [$announcements],
            "compatibility": {"minecraft": {"26.3": "1.2.0"}},
            "unsafe_versions": [{"range": ">=1.1.0 <1.1.3", "reason": "loses data"}]}"""
    )

    private val tip = """{"id": "tip", "level": "info", "text": "A tip."}"""
    private val critical = """{"id": "fire", "level": "critical", "text": "Update now."}"""

    @Test
    fun `an answer is logged once per start even when the check repeats`() {
        val notices = notices("1.1.1")
        notices.handle(info(tip))
        notices.handle(info(tip))

        assertEquals(
            listOf(
                "INFO Ashlar Inventories 1.2.0 is available (this server runs 1.1.1): https://example.org/1.2.0",
                "WARN Ashlar Inventories 1.1.1 does not support Minecraft 26.3; 1.2.0 or newer does. Update: https://example.org/1.2.0",
                "WARN Ashlar Inventories 1.1.1 has a known problem: loses data (no fix yet). https://docs.pcx.sh/xinventories/",
                "INFO [info] A tip."
            ),
            console
        )
    }

    @Test
    fun `a newer release in a later check is logged too`() {
        val notices = notices("1.1.1")
        notices.handle(PluginInfo.parse("""{"latest": "1.2.0", "latest_notes": "Faster."}"""))
        notices.handle(PluginInfo.parse("""{"latest": "1.2.1"}"""))
        assertEquals(
            listOf(
                "INFO Ashlar Inventories 1.2.0 is available (this server runs 1.1.1): https://get.pcx.sh/xinventories - Faster.",
                "INFO Ashlar Inventories 1.2.1 is available (this server runs 1.1.1): https://get.pcx.sh/xinventories"
            ),
            console
        )
    }

    @Test
    fun `an announcement is shown once ever but a critical one on every start`() {
        notices("1.2.0").handle(info("$tip,$critical"))
        assertEquals(listOf("INFO [info] A tip.", "WARN [critical] Update now."), console)
        assertEquals(listOf("tip"), File(folder, ServiceNotices.SHOWN_FILE).readLines())

        console.clear()
        notices("1.2.0").handle(info("$tip,$critical"))
        assertEquals(listOf("WARN [critical] Update now."), console, "after a restart")
    }

    @Test
    fun `an announcement for other versions is not shown`() {
        notices("1.2.0").handle(
            info("""{"id": "old", "level": "warning", "text": "Old.", "min_version": "1.0.0", "max_version": "1.1.2"}""")
        )
        assertEquals(emptyList<String>(), console)
    }

    @Test
    fun `each admin sees each announcement once and the warnings on every join`() {
        val notices = notices("1.1.1")
        notices.handle(info(critical))
        val admin = UUID.randomUUID()

        val first = notices.forJoin(admin).map { it.key }
        val second = notices.forJoin(admin).map { it.key }

        assertEquals(listOf("service-incompatible", "service-unsafe-unfixed", "update-available", "service-announcement-critical"), first)
        assertEquals(listOf("service-incompatible", "service-unsafe-unfixed", "update-available"), second)
        assertEquals(4, notices.forJoin(UUID.randomUUID()).size, "another admin is told too")
    }

    @Test
    fun `the join notices carry the placeholders their messages use`() {
        val notices = notices("1.1.1")
        notices.handle(info(tip))
        val byKey = notices.forJoin(UUID.randomUUID()).associate { it.key to it.placeholders }
        assertEquals(mapOf("latest" to "1.2.0", "version" to "1.1.1", "url" to "https://example.org/1.2.0"), byKey["update-available"])
        assertEquals("1.2.0", byKey.getValue("service-incompatible")["required"])
        assertEquals("loses data", byKey.getValue("service-unsafe-unfixed")["reason"])
        assertEquals(mapOf("text" to "A tip.", "url" to "https://docs.pcx.sh/xinventories/"), byKey["service-announcement"])
    }

    @Test
    fun `each part follows its switch`() {
        settings = ServiceConfig(updates = false, announcements = false)
        val notices = notices("1.1.1")
        notices.handle(info(tip))

        assertTrue(console.none { it.contains("available") || it.contains("A tip") }, console.toString())
        assertEquals(listOf("service-incompatible", "service-unsafe-unfixed"), notices.forJoin(UUID.randomUUID()).map { it.key })
    }

    @Test
    fun `the master switch silences everything, also after a reload turns it off`() {
        val notices = notices("1.1.1")
        notices.handle(info(tip))
        settings = ServiceConfig(enabled = false)
        assertEquals(emptyList<ServiceNotices.Notice>(), notices.forJoin(UUID.randomUUID()))
    }

    @Test
    fun `nothing is shown before an answer or when all is well`() {
        val notices = notices("1.2.0")
        assertEquals(emptyList<ServiceNotices.Notice>(), notices.forJoin(UUID.randomUUID()))
        notices.handle(PluginInfo.parse("""{"latest": "1.2.0"}"""))
        assertEquals(emptyList<ServiceNotices.Notice>(), notices.forJoin(UUID.randomUUID()))
        assertEquals(emptyList<String>(), console)
    }
}
