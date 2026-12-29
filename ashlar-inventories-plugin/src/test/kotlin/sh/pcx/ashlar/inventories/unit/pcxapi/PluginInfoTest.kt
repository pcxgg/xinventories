package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import sh.pcx.ashlar.inventories.internal.pcxapi.PluginInfo

/** Reading the answer of `GET /v1/plugins/<id>`, with the example from the service's API.md. */
@DisplayName("PCX service plugin record")
class PluginInfoTest {

    companion object {
        val EXAMPLE = """
            {
              "name": "xInventories",
              "latest": "1.2.0",
              "latest_url": "https://github.com/pcxgg/xinventories/releases/tag/v1.2.0",
              "latest_notes": "Folia support.",
              "announcements": [
                {
                  "id": "storage-bug-2026-12",
                  "level": "warning",
                  "text": "1.1.0 to 1.1.2 can lose items on MySQL. Update to 1.1.3.",
                  "url": "https://example.com/xinventories/1.1.3",
                  "from": "2026-12-01T00:00:00Z",
                  "until": "2027-01-01T00:00:00Z",
                  "min_version": "1.1.0",
                  "max_version": "1.1.2"
                },
                { "id": "everyone", "level": "critical", "text": "Read this.", "future_field": 1 }
              ],
              "compatibility": {
                "minecraft": { "1.20.5-1.21.11": "1.0.0", "26.1": "1.1.0", "26.3": "1.2.0" },
                "notes": "Folia from 1.2.0."
              },
              "unsafe_versions": [
                { "range": ">=1.1.0 <1.1.3", "reason": "can lose items on MySQL", "fixed_in": "1.1.3" }
              ],
              "changelog": [
                { "version": "1.2.0", "date": "2026-12-05", "notes": ["Folia support.", "Faster saves."] },
                { "version": "1.1.3", "date": "2026-11-20", "notes": ["Fixed item loss on MySQL."] }
              ],
              "something_new": {"ignored": true}
            }
        """.trimIndent()
    }

    @Test
    fun `the documented example is read in full`() {
        val info = PluginInfo.parse(EXAMPLE)
        assertEquals("xInventories", info.name)
        assertEquals("1.2.0", info.latest)
        assertEquals("https://github.com/pcxgg/xinventories/releases/tag/v1.2.0", info.latestUrl)
        assertEquals(2, info.announcements.size)
        assertEquals(PluginInfo.Level.WARNING, info.announcements[0].level)
        assertEquals(PluginInfo.Level.CRITICAL, info.announcements[1].level)
        assertEquals("Folia from 1.2.0.", info.compatibilityNotes)
        assertEquals(listOf("Folia support.", "Faster saves."), info.changelog[0].notes)
        assertEquals("2026-11-20", info.changelog[1].date)
    }

    @Test
    fun `announcements are filtered by the running version`() {
        val info = PluginInfo.parse(EXAMPLE)
        assertEquals(listOf("storage-bug-2026-12", "everyone"), info.announcementsFor("1.1.1").map { it.id })
        assertEquals(listOf("everyone"), info.announcementsFor("1.2.0").map { it.id })
    }

    @Test
    fun `the minecraft version names the release it needs`() {
        val info = PluginInfo.parse(EXAMPLE)
        assertEquals("1.2.0", info.requiredFor("26.3"))
        assertEquals("1.2.0", info.requiredFor("26.3.1"))
        assertEquals("1.0.0", info.requiredFor("1.21.4"))
        assertNull(info.requiredFor("1.19.4"))
    }

    @Test
    fun `an unsafe version is found with its fix`() {
        val info = PluginInfo.parse(EXAMPLE)
        assertEquals("1.1.3", info.unsafeFor("1.1.2")!!.fixedIn)
        assertNull(info.unsafeFor("1.1.3"))
        assertTrue(info.newerThan("1.1.3"))
        assertFalse(info.newerThan("1.2.0"))
    }

    @Test
    fun `the old latest-only answer still reads with empty lists`() {
        val info = PluginInfo.parse("""{"name":"X","latest":"1.0.0","latest_url":"","latest_notes":""}""")
        assertNull(info.latestUrl)
        assertNull(info.latestNotes)
        assertTrue(info.announcements.isEmpty() && info.minecraft.isEmpty() && info.unsafe.isEmpty() && info.changelog.isEmpty())
    }

    @Test
    fun `wrongly typed fields are ignored, not fatal`() {
        val info = PluginInfo.parse(
            """{"latest":"1.0.0","name":5,"announcements":{"id":"x"},"changelog":[{"version":"1.0.0","notes":"one"},{"notes":["x"]}],
               "compatibility":{"minecraft":{"26.3":1.2}},"unsafe_versions":[{"reason":"no range"}, null]}"""
        )
        assertNull(info.name)
        assertTrue(info.announcements.isEmpty())
        assertEquals(listOf(PluginInfo.Release("1.0.0", null, emptyList())), info.changelog)
        assertTrue(info.minecraft.isEmpty())
        assertTrue(info.unsafe.isEmpty())
    }

    @Test
    fun `an answer without a latest version or not an object is refused`() {
        assertThrows<IllegalArgumentException> { PluginInfo.parse("""{"name":"X"}""") }
        assertThrows<IllegalArgumentException> { PluginInfo.parse("[]") }
        assertThrows<IllegalArgumentException> { PluginInfo.parse("""{"error":{"code":"not_found"}}""") }
        assertThrows<IllegalArgumentException> { PluginInfo.parse("<html>not json</html>") }
    }
}
