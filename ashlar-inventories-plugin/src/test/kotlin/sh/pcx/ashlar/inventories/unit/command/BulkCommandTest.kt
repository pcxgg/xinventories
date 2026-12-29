package sh.pcx.ashlar.inventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.BulkCommand
import sh.pcx.ashlar.inventories.testsupport.recordingSender
import sh.pcx.ashlar.inventories.testsupport.useRealMessages

@DisplayName("/ashinv bulk: its text comes from the message files")
class BulkCommandTest {

    private val plugin = mockk<PluginContext>(relaxed = true).also { it.useRealMessages() }
    private val lines = mutableListOf<String>()
    private val sender = recordingSender(lines)

    private fun run(vararg args: String) = runBlocking { BulkCommand().execute(plugin, sender, arrayOf(*args)) }

    @Test
    fun `no arguments lists the operations`() {
        run()
        assertEquals("Bulk Operations:", lines.first())
        assertTrue("  /ashinv bulk clear <group> [--confirm]" in lines, lines.toString())
        assertTrue("  /ashinv bulk cancel <operation-id>" in lines, lines.toString())
    }

    @Test
    fun `an unknown group is named`() {
        every { plugin.serviceManager.groupService.getGroup("nope") } returns null
        run("clear", "nope")
        assertEquals(listOf("Group 'nope' not found."), lines)
    }

    @Test
    fun `clear without confirm warns and names the command to confirm`() {
        run("clear", "survival")
        assertTrue("WARNING: This will delete ALL inventory data for group 'survival'!" in lines, lines.toString())
        assertTrue("Run '/ashinv bulk clear survival --confirm' to proceed." in lines, lines.toString())
    }
}
