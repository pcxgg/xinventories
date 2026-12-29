package sh.pcx.ashlar.inventories.unit.util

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
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex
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
        PlayerNameIndex.clear()
    }

    @AfterEach
    fun tearDown() {
        PlayerNameIndex.clear()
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
    fun `then the plugin's name index, without waiting on storage`() = runBlocking {
        val uuid = UUID.randomUUID()
        val indexed = mockk<OfflinePlayer> { every { uniqueId } returns uuid }
        PlayerNameIndex.record(uuid, "Notch")
        every { Bukkit.getOfflinePlayer(uuid) } returns indexed

        assertSame(indexed, PlayerLookup.known("notch"))
        assertSame(indexed, PlayerLookup.find(plugin, "Notch"))
        assertEquals(uuid, PlayerLookup.knownUuid("NOTCH"))
        coVerify(exactly = 0) { storage.findPlayerUuid(any()) }
    }

    @Test
    fun `on Spigot a known player comes from the index and player files are never scanned`() {
        ServerPlatform.override(SpigotBridge)
        val uuid = UUID.randomUUID()
        val indexed = mockk<OfflinePlayer> { every { uniqueId } returns uuid }
        PlayerNameIndex.record(uuid, "Jeb")
        every { Bukkit.getOfflinePlayer(uuid) } returns indexed

        assertSame(indexed, PlayerLookup.known("Jeb"))
        assertNull(PlayerLookup.known("Dinnerbone"))
        verify(exactly = 0) { Bukkit.getOfflinePlayers() }
    }

    @Test
    fun `the name shown for an offline player comes from the index, not from the player`() {
        val uuid = UUID.randomUUID()
        val offline = mockk<OfflinePlayer>()
        PlayerNameIndex.record(uuid, "Notch")

        assertEquals("Notch", PlayerLookup.shownName(offline, "notch"))
        assertEquals("typed", PlayerLookup.shownName(offline, "typed"))
        verify(exactly = 0) { offline.name }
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
