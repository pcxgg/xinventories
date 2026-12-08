package sh.pcx.xinventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.command.subcommand.BalanceCommand
import sh.pcx.xinventories.internal.command.subcommand.GUICommand
import sh.pcx.xinventories.internal.command.subcommand.ImportJsonCommand
import sh.pcx.xinventories.internal.command.subcommand.LockCommand
import sh.pcx.xinventories.internal.command.subcommand.StatsCommand
import sh.pcx.xinventories.internal.command.subcommand.Subcommand
import sh.pcx.xinventories.internal.service.EconomyService
import sh.pcx.xinventories.testsupport.recordingSender
import sh.pcx.xinventories.testsupport.useRealMessages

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
        assertEquals(listOf("Usage: /xinv balance set <player> <group> <amount>"), lines)
    }

    @Test
    fun `stats for a disabled cache say so`() {
        every { plugin.serviceManager.metricsService.getCacheMetrics().enabled } returns false
        run(StatsCommand(), "cache")
        assertEquals(listOf("", "Cache Statistics", "━━━━━━━━━━━━━━━━━━━━━━━━━━", "  Cache is disabled"), lines)
    }
}
