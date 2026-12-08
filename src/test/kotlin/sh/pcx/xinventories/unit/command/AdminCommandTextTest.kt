package sh.pcx.xinventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.command.subcommand.GUICommand
import sh.pcx.xinventories.internal.command.subcommand.Subcommand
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
}
