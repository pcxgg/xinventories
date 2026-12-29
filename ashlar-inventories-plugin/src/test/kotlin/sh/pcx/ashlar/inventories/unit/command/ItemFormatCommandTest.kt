package sh.pcx.ashlar.inventories.unit.command

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import net.kyori.adventure.text.Component
import sh.pcx.ashlar.inventories.testsupport.plain
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.command.subcommand.ItemFormatCommand
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.service.ItemFormatService
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

@DisplayName("/ashinv itemformat")
class ItemFormatCommandTest {

    private val command = ItemFormatCommand()
    private val service = mockk<ItemFormatService>(relaxed = true)
    private val sender = mockk<CommandSender>(relaxed = true)
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val shown = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ItemFormatCommandTest"), false)
        every { plugin.serviceManager.itemFormatService } returns service
        every { plugin.configManager.mainConfig.storage } returns StorageConfig(itemFormat = ItemFormat.PAPER_BYTES)
        plugin.useRealMessages()
        ServerPlatform.override(mockk(relaxed = true) {
            every { supportsItemBytes } returns true
            every { sendMessage(any(), any()) } answers { shown += plain(secondArg<Component>()) }
        })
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
        assertTrue(shown.any { it.startsWith("Converted 3") }, shown.toString())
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
        assertTrue(shown.any { it.startsWith("Unknown format 'json'") }, shown.toString())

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

        assertTrue("Records: 5" in shown, shown.toString())
        assertTrue("  paper-bytes: 2" in shown, shown.toString())
        assertTrue(shown.any { it.startsWith("  not readable on this server: 1") }, shown.toString())
    }

    @Test
    @DisplayName("tab completion")
    fun tabComplete() {
        assertEquals(listOf("migrate"), command.tabComplete(plugin, sender, arrayOf("mi")))
        assertEquals(listOf("paper-bytes"), command.tabComplete(plugin, sender, arrayOf("migrate", "p")))
        assertEquals(emptyList<String>(), command.tabComplete(plugin, sender, arrayOf("verify", "p")))
    }
}
