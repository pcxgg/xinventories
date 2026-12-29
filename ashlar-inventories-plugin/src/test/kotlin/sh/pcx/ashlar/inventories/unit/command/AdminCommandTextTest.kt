package sh.pcx.ashlar.inventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.command.subcommand.BalanceCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.ConditionsCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.ConvertCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.UnlockCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.ExportCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.GUICommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.MergeCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.ImportJsonCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.LockCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.StatsCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.testsupport.recordingSender
import sh.pcx.ashlar.inventories.testsupport.useRealMessages

/** The admin commands' replies come from the message files (English here, the built-in text). */
@DisplayName("Admin command text from the message files")
class AdminCommandTextTest {

    private val plugin = mockk<PluginContext>(relaxed = true).also { it.useRealMessages() }
    private val lines = mutableListOf<String>()
    private val sender = recordingSender(lines)

    private fun run(command: Subcommand, vararg args: String) = runBlocking { command.execute(plugin, sender, arrayOf(*args)) }

    @Test
    fun `gui from the console is refused`() {
        run(GUICommand())
        assertEquals(listOf("This command can only be used by players."), lines)
    }

    @Test
    fun `importjson without arguments shows its help`() {
        run(ImportJsonCommand())
        assertEquals("Import inventory data from JSON:", lines.first())
        assertEquals("Or specify an absolute path", lines.last())
        assertEquals(14, lines.size, lines.toString())
    }

    @Test
    fun `lock while locking is off says so`() {
        every { plugin.configManager.mainConfig.locking.enabled } returns false
        run(LockCommand(), "list")
        assertEquals(listOf("Inventory locking is disabled in config."), lines)
    }

    @Test
    fun `balance set without its arguments shows the usage`() {
        val economy = mockk<EconomyService>(relaxed = true) { every { isEnabled() } returns true }
        run(BalanceCommand(economy, mockk(relaxed = true)), "set")
        assertEquals(listOf("Usage: /ashinv balance set <player> <group> <amount>"), lines)
    }

    @Test
    fun `stats for a disabled cache say so`() {
        every { plugin.serviceManager.metricsService.getCacheMetrics().enabled } returns false
        run(StatsCommand(), "cache")
        assertEquals(listOf("", "Cache Statistics", "━━━━━━━━━━━━━━━━━━━━━━━━━━", "  Cache is disabled"), lines)
    }

    @Test
    fun `export and merge without arguments show their help`() {
        run(ExportCommand())
        assertEquals("Export inventory data to JSON:", lines.first())
        assertEquals("Files are saved to: plugins/Ashlar-Inventories/exports/", lines.last())
        lines.clear()
        run(MergeCommand())
        assertEquals("Merge inventories between groups:", lines.first())
        assertEquals("    Open merge preview GUI for manual resolution", lines.last())
    }

    @Test
    fun `conditions of a group without any say how it matches`() {
        every { plugin.serviceManager.groupService.getGroup("survival") } returns Group(name = "survival")
        run(ConditionsCommand(), "survival")
        assertEquals(listOf(
            "Conditions for group survival",
            "  No conditions defined",
            "  Group uses world/pattern matching only"
        ), lines)
    }

    @Test
    fun `unlock while locking is off says so`() {
        every { plugin.configManager.mainConfig.locking.enabled } returns false
        run(UnlockCommand(), "Steve")
        assertEquals(listOf("Inventory locking is disabled in config."), lines)
    }

    @Test
    fun `convert to the same storage type is refused`() {
        run(ConvertCommand(), "yaml", "yaml")
        assertEquals(listOf("Source and target storage types cannot be the same."), lines)
    }
}
