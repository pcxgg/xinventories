package sh.pcx.xinventories.unit.command

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.command.subcommand.ItemFormatCommand
import sh.pcx.xinventories.internal.config.StorageConfig
import sh.pcx.xinventories.internal.platform.ServerPlatform
import sh.pcx.xinventories.internal.platform.SpigotBridge
import sh.pcx.xinventories.internal.service.ItemFormatService
import sh.pcx.xinventories.internal.util.ItemFormat
import sh.pcx.xinventories.internal.util.Logging
import java.util.logging.Logger

@DisplayName("/xinv itemformat")
class ItemFormatCommandTest {

    private val command = ItemFormatCommand()
    private val service = mockk<ItemFormatService>(relaxed = true)
    private val sender = mockk<CommandSender>(relaxed = true)
    private val plugin = mockk<XInventories>(relaxed = true)

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ItemFormatCommandTest"), false)
        every { plugin.serviceManager.itemFormatService } returns service
        every { plugin.configManager.mainConfig.storage } returns StorageConfig(itemFormat = ItemFormat.PAPER_BYTES)
        ServerPlatform.override(mockk(relaxed = true) { every { supportsItemBytes } returns true })
    }

    @AfterEach
    fun tearDown() {
        ServerPlatform.override(null)
    }

    private fun report(target: ItemFormat) = ItemFormatService.MigrationReport(target, "backups/x", 3, 3, 0, 0, 0, 0, 0)

    @Test
    @DisplayName("migrate without a format converts to the configured one")
    fun migrateConfigured() = runBlocking {
        coEvery { service.migrate(ItemFormat.PAPER_BYTES) } returns report(ItemFormat.PAPER_BYTES)

        command.execute(plugin, sender, arrayOf("migrate"))

        coVerify { service.migrate(ItemFormat.PAPER_BYTES) }
        verify { sender.sendMessage(match<String> { it.startsWith("Converted 3") }) }
    }

    @Test
    @DisplayName("migrate with a format converts to that one")
    fun migrateNamed() = runBlocking {
        coEvery { service.migrate(ItemFormat.BUKKIT) } returns report(ItemFormat.BUKKIT)

        command.execute(plugin, sender, arrayOf("migrate", "bukkit"))

        coVerify { service.migrate(ItemFormat.BUKKIT) }
    }

    @Test
    @DisplayName("an unknown format or one the server cannot write is refused before anything runs")
    fun refused() = runBlocking {
        command.execute(plugin, sender, arrayOf("migrate", "json"))
        verify { sender.sendMessage(match<String> { it.startsWith("Unknown format 'json'") }) }

        ServerPlatform.override(SpigotBridge)
        command.execute(plugin, sender, arrayOf("migrate", "paper-bytes"))
        verify { sender.sendMessage("Spigot cannot write the paper-bytes format.") }

        coVerify(exactly = 0) { service.migrate(any(), any()) }
    }

    @Test
    @DisplayName("verify reports the counts by format")
    fun verifyCounts() = runBlocking {
        coEvery { service.verify() } returns ItemFormatService.VerifyReport(5, mapOf(ItemFormat.BUKKIT to 2, ItemFormat.PAPER_BYTES to 2), 0, 1)

        command.execute(plugin, sender, arrayOf("verify"))

        verify { sender.sendMessage("Records: 5") }
        verify { sender.sendMessage("  paper-bytes: 2") }
        verify { sender.sendMessage(match<String> { it.startsWith("  not readable on this server: 1") }) }
    }

    @Test
    @DisplayName("tab completion")
    fun tabComplete() {
        assertEquals(listOf("migrate"), command.tabComplete(plugin, sender, arrayOf("mi")))
        assertEquals(listOf("paper-bytes"), command.tabComplete(plugin, sender, arrayOf("migrate", "p")))
        assertEquals(emptyList<String>(), command.tabComplete(plugin, sender, arrayOf("verify", "p")))
    }
}
