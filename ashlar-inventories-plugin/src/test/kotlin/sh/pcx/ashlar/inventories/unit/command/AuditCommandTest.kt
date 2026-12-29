package sh.pcx.ashlar.inventories.unit.command

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.AuditCommand
import sh.pcx.ashlar.inventories.internal.service.AuditService
import sh.pcx.ashlar.inventories.testsupport.recordingSender
import sh.pcx.ashlar.inventories.testsupport.useRealMessages

@DisplayName("/ashinv audit: its text comes from the message files")
class AuditCommandTest {

    private val plugin = mockk<PluginContext>(relaxed = true).also { it.useRealMessages() }
    private val lines = mutableListOf<String>()
    private val sender = recordingSender(lines)
    private val audit = mockk<AuditService>(relaxed = true)

    private fun run(vararg args: String) = runBlocking { AuditCommand().execute(plugin, sender, arrayOf(*args)) }

    @Test
    fun `audit switched off says so`() {
        every { plugin.serviceManager.auditService } returns null
        run()
        assertEquals(listOf("Audit logging is not enabled."), lines)
    }

    @Test
    fun `stats name each setting`() {
        every { plugin.serviceManager.auditService } returns audit
        every { audit.isEnabled } returns true
        coEvery { audit.getEntryCount() } returns 12
        coEvery { audit.getStorageSize() } returns 2048
        run("stats")
        assertEquals("Audit Log Statistics:", lines.first())
        assertTrue("  Total entries: 12" in lines, lines.toString())
        assertTrue("  Storage size: 2 KB" in lines, lines.toString())
    }

    @Test
    fun `an unknown search action lists the valid ones`() {
        every { plugin.serviceManager.auditService } returns audit
        every { audit.isEnabled } returns true
        run("search", "nope")
        assertEquals("Unknown action: nope", lines[0])
        assertTrue(lines[1].startsWith("Valid actions: "), lines.toString())
    }
}
