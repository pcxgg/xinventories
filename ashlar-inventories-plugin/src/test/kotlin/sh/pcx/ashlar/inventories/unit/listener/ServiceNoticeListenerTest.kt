package sh.pcx.ashlar.inventories.unit.listener

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerJoinEvent
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.listener.ServiceNoticeListener
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceNotices
import sh.pcx.ashlar.inventories.internal.service.MessageService
import java.util.UUID

@DisplayName("PCX service notices on join")
class ServiceNoticeListenerTest {

    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val messages = mockk<MessageService>(relaxed = true)
    private val notices = mockk<ServiceNotices>()
    private val player = mockk<Player>(relaxed = true)
    private val event = mockk<PlayerJoinEvent>()

    init {
        every { plugin.serviceManager.messageService } returns messages
        every { plugin.serviceManager.pcxService.notices } returns notices
        every { player.uniqueId } returns UUID(0, 1)
        every { event.player } returns player
        every { notices.forJoin(UUID(0, 1)) } returns listOf(
            ServiceNotices.Notice("update-available", mapOf("latest" to "1.4.0", "version" to "1.3.0", "url" to "u"))
        )
    }

    @Test
    fun `a player with xinventories_notify is told what the last answer said`() {
        every { player.hasPermission("ashlar.inventories.notify") } returns true
        ServiceNoticeListener(plugin).onJoin(event)
        verify { messages.send(player, "update-available", "latest" to "1.4.0", "version" to "1.3.0", "url" to "u") }
    }

    @Test
    fun `a player without it is told nothing and the answer is not even read`() {
        every { player.hasPermission("ashlar.inventories.notify") } returns false
        ServiceNoticeListener(plugin).onJoin(event)
        verify(exactly = 0) { notices.forJoin(any()) }
        verify(exactly = 0) { messages.send(any(), any(), *anyVararg()) }
    }
}
