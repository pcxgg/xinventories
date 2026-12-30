package sh.pcx.ashlar.inventories.unit.command

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.command.subcommand.StatusCommand
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.StorageService.Availability

@DisplayName("/ashinv status")
class StatusCommandTest {

    private val command = StatusCommand()
    private val sender = mockk<CommandSender>(relaxed = true)
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val sent = mutableListOf<Pair<String, Map<String, String>>>()

    @BeforeEach
    fun setUp() {
        val messages = mockk<MessageService>(relaxed = true) {
            every { sendRaw(any(), any(), *anyVararg()) } answers {
                @Suppress("UNCHECKED_CAST")
                val placeholders = (args[2] as Array<out Pair<String, String>>).toMap()
                sent += secondArg<String>() to placeholders
            }
        }
        every { plugin.serviceManager.messageService } returns messages
        every { plugin.serviceManager.groupService.membership } returns sh.pcx.ashlar.inventories.internal.service.WorldMembership(null)
        every { plugin.serviceManager.inventoryService.awaitingStorageCount() } returns 2
    }

    private fun status(availability: Availability, error: String? = null) = StorageService.ConnectionStatus(
        availability = availability,
        type = StorageType.MYSQL,
        unavailableSince = System.currentTimeMillis() - 90_000,
        attempts = 4,
        nextAttemptAt = System.currentTimeMillis() + 30_500,
        lastError = error,
        pendingSaves = 7
    )

    @Test
    fun `connected - says so, with what waits`() = runBlocking {
        every { plugin.serviceManager.storageService.connectionStatus() } returns status(Availability.CONNECTED)

        command.execute(plugin, sender, emptyArray())

        assertEquals(
            listOf("status-header", "status-storage-connected", "status-pending", "status-awaiting"),
            sent.map { it.first }
        )
        assertEquals("MYSQL", sent[1].second["type"])
        assertEquals("7", sent[2].second["count"])
    }

    @Test
    fun `never connected - shows protected mode, the attempts, the next one and the last error`() = runBlocking {
        every { plugin.serviceManager.storageService.connectionStatus() } returns
            status(Availability.CONNECTING, "Connection refused")

        command.execute(plugin, sender, emptyArray())

        assertEquals(
            listOf(
                "status-header", "status-storage-connecting", "status-storage-error", "status-protected",
                "status-pending", "status-awaiting"
            ),
            sent.map { it.first }
        )
        val line = sent[1].second
        assertEquals("4", line["attempts"])
        assertEquals("90", line["since"])
        assertEquals("30", line["next"])
        assertEquals("Connection refused", sent[2].second["error"])
        assertEquals("2", sent[5].second["count"])
    }

    @Test
    fun `lost - names the lost connection`() = runBlocking {
        every { plugin.serviceManager.storageService.connectionStatus() } returns status(Availability.LOST)

        command.execute(plugin, sender, emptyArray())

        assertEquals("status-storage-lost", sent[1].first)
        assertEquals("status-protected", sent[2].first, "no error line when none is known")
    }
}
