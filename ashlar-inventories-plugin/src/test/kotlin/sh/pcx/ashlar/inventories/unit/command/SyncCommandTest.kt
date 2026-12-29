package sh.pcx.ashlar.inventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.SyncCommand
import sh.pcx.ashlar.inventories.internal.service.SyncService
import sh.pcx.ashlar.inventories.internal.service.SyncStats
import sh.pcx.ashlar.inventories.testsupport.recordingSender
import sh.pcx.ashlar.inventories.testsupport.useRealMessages

@DisplayName("/ashinv sync: its text comes from the message files")
class SyncCommandTest {

    private val plugin = mockk<PluginContext>(relaxed = true).also { it.useRealMessages() }
    private val lines = mutableListOf<String>()
    private val sender = recordingSender(lines)
    private val sync = mockk<SyncService>(relaxed = true)

    private fun run(vararg args: String) = runBlocking { SyncCommand().execute(plugin, sender, arrayOf(*args)) }

    @Test
    fun `sync switched off says how to switch it on`() {
        every { plugin.serviceManager.syncService } returns null
        run()
        assertEquals(listOf(
            "Network sync is not enabled or not connected.",
            "Enable sync in config.yml under the 'sync' section."
        ), lines)
    }

    @Test
    fun `stats list every count`() {
        every { plugin.serviceManager.syncService } returns sync
        every { sync.isEnabled } returns true
        every { sync.getStats() } returns SyncStats(1, 2, 3, 4, 5, 6, 0)
        run("stats")
        assertEquals(listOf(
            "=== Sync Statistics ===", "",
            "Messages Published: 1", "Messages Received: 2", "Locks Acquired: 3",
            "Locks Released: 4", "Lock Conflicts: 5", "Connected Servers: 6"
        ), lines)
    }

    @Test
    fun `an unknown action shows the usage`() {
        every { plugin.serviceManager.syncService } returns sync
        every { sync.isEnabled } returns true
        run("nope")
        assertEquals(listOf("Unknown action: nope", "Usage: /ashinv sync <status|servers|locks|lock|unlock|invalidate|stats>"), lines)
    }
}
