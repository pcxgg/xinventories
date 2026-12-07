package sh.pcx.xinventories.unit.util

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.platform.PlatformBridge
import sh.pcx.xinventories.internal.platform.ServerPlatform
import sh.pcx.xinventories.internal.service.StorageService
import sh.pcx.xinventories.internal.util.PlayerLookup
import java.util.UUID

@DisplayName("PlayerLookup")
class PlayerLookupTest {

    private val bridge = mockk<PlatformBridge>(relaxed = true)
    private val storage = mockk<StorageService>(relaxed = true)
    private val plugin = mockk<PluginContext>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkStatic(Bukkit::class)
        every { Bukkit.getPlayerExact(any()) } returns null
        every { bridge.cachedOfflinePlayer(any()) } returns null
        ServerPlatform.override(bridge)
        every { plugin.serviceManager.storageService } returns storage
        coEvery { storage.findPlayerUuid(any()) } returns null
    }

    @AfterEach
    fun tearDown() {
        ServerPlatform.override(null)
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `an online player comes first`() = runBlocking {
        val online = mockk<Player>()
        every { Bukkit.getPlayerExact("Steve") } returns online

        assertSame(online, PlayerLookup.find(plugin, "Steve"))
        verify(exactly = 0) { bridge.cachedOfflinePlayer(any()) }
        coVerify(exactly = 0) { storage.findPlayerUuid(any()) }
    }

    @Test
    fun `then a player the server knows`() = runBlocking {
        val known = mockk<OfflinePlayer>()
        every { bridge.cachedOfflinePlayer("Alex") } returns known

        assertSame(known, PlayerLookup.find(plugin, "Alex"))
        coVerify(exactly = 0) { storage.findPlayerUuid(any()) }
    }

    @Test
    fun `then the plugin's own records`() = runBlocking {
        val uuid = UUID.randomUUID()
        val stored = mockk<OfflinePlayer> { every { uniqueId } returns uuid }
        coEvery { storage.findPlayerUuid("Herobrine") } returns uuid
        every { Bukkit.getOfflinePlayer(uuid) } returns stored

        assertSame(stored, PlayerLookup.find(plugin, "Herobrine"))
        assertEquals(uuid, PlayerLookup.findUuid(plugin, "Herobrine"))
    }

    @Test
    fun `an unknown name is not found and no UUID is made up`() = runBlocking {
        assertNull(PlayerLookup.find(plugin, "Nobody"))
        assertNull(PlayerLookup.findUuid(plugin, "Nobody"))
        assertNull(PlayerLookup.known("Nobody"))
        verify(exactly = 0) { Bukkit.getOfflinePlayer(any<String>()) }
    }

    @Test
    fun `a UUID is taken as it is`() = runBlocking {
        val uuid = UUID.randomUUID()
        assertEquals(uuid, PlayerLookup.findUuid(plugin, uuid.toString()))
        assertEquals(uuid, PlayerLookup.knownUuid(uuid.toString()))
    }

    @Test
    fun `a blank name is not looked up`() = runBlocking {
        assertNull(PlayerLookup.find(plugin, " "))
        coVerify(exactly = 0) { storage.findPlayerUuid(any()) }
    }
}
