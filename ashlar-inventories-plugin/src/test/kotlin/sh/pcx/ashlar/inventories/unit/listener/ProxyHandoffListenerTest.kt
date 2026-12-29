package sh.pcx.ashlar.inventories.unit.listener

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.bukkit.entity.Player
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.listener.ProxyHandoffListener
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.sync.SwitchNotice
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID
import java.util.logging.Logger

@DisplayName("Velocity companion notices on the backend")
class ProxyHandoffListenerTest {

    private val uuid = UUID.randomUUID()
    private lateinit var plugin: MockedPlugin
    private lateinit var inventoryService: InventoryService
    private lateinit var player: Player

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ProxyHandoffListenerTest"))
        inventoryService = mockk(relaxed = true)
        coEvery { inventoryService.saveForHandoff(any()) } returns true
        player = mockk(relaxed = true)
        every { player.uniqueId } returns uuid
        every { player.name } returns "Traveller"
        plugin = mockk(relaxed = true)
        every { plugin.serviceManager.inventoryService } returns inventoryService
        every { plugin.serviceManager.syncService } returns null
        every { plugin.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.plugin.server.getPlayer(uuid) } returns player
    }

    private fun notice(type: Int, who: UUID = uuid, from: String = "lobby", to: String = "survival"): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(SwitchNotice.PROTOCOL_VERSION)
            out.writeByte(type)
            out.writeLong(who.mostSignificantBits)
            out.writeLong(who.leastSignificantBits)
            out.writeUTF(from)
            out.writeUTF(to)
        }
        return bytes.toByteArray()
    }

    @Test
    @DisplayName("LEAVING saves and writes the player once, however often it is repeated within a second")
    fun leavingSavesOnce() {
        val listener = ProxyHandoffListener(plugin)

        repeat(3) { listener.onPluginMessageReceived(SwitchNotice.CHANNEL, player, notice(1)) }

        coVerify(exactly = 1) { inventoryService.saveForHandoff(player) }
    }

    @Test
    @DisplayName("a notice about another player, or on another channel, is ignored")
    fun mismatchIgnored() {
        val listener = ProxyHandoffListener(plugin)

        listener.onPluginMessageReceived(SwitchNotice.CHANNEL, player, notice(1, who = UUID.randomUUID()))
        listener.onPluginMessageReceived("other:channel", player, notice(1))
        listener.onPluginMessageReceived(SwitchNotice.CHANNEL, player, byteArrayOf(1))

        coVerify(exactly = 0) { inventoryService.saveForHandoff(any()) }
    }

    @Test
    @DisplayName("ARRIVED loads nothing and saves nothing")
    fun arrivedChangesNothing() {
        val listener = ProxyHandoffListener(plugin)

        listener.onPluginMessageReceived(SwitchNotice.CHANNEL, player, notice(2))

        coVerify(exactly = 0) { inventoryService.saveForHandoff(any()) }
        coVerify(exactly = 0) { inventoryService.handlePlayerJoin(any()) }
    }
}
