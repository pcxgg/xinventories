package sh.pcx.ashlar.inventories.unit.import

import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import org.junit.jupiter.api.assertThrows
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.runsOfflineWrites
import sh.pcx.ashlar.inventories.internal.import.ImportService
import sh.pcx.ashlar.inventories.internal.model.ImportGroup
import sh.pcx.ashlar.inventories.internal.model.ImportMapping
import sh.pcx.ashlar.inventories.internal.model.ImportOptions
import sh.pcx.ashlar.inventories.internal.model.ImportSource
import sh.pcx.ashlar.inventories.internal.model.ImportedPlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/** import-mapping.yml `importOfflinePlayers: false` imports only the players who are online. */
@DisplayName("importOfflinePlayers")
class ImportOfflinePlayersTest {

    private val online = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
    private val offline = UUID.fromString("00000000-0000-0000-0000-0000000000a2")
    private lateinit var source: ImportSource
    private lateinit var service: ImportService

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ImportOfflinePlayersTest"), false)
        source = mockk(relaxed = true) {
            every { id } returns "fake"
            every { name } returns "Fake"
            every { isAvailable } returns true
            every { hasApiAccess } returns false
            every { getGroups() } returns listOf(ImportGroup(name = "world", worlds = setOf("world")))
            every { getPlayers() } returns listOf(online, offline)
            every { getPlayerData(any(), any(), any()) } returns mockk<ImportedPlayerData>(relaxed = true)
        }
        val plugin = mockk<MockedPlugin>(relaxed = true)
        plugin.serviceManager.inventoryService.runsOfflineWrites()
        val storage = mockk<StorageService>(relaxed = true) { coEvery { savePlayerData(any(), any()) } returns true }
        service = ImportService(
            plugin, CoroutineScope(Dispatchers.Unconfined),
            storage, mockk(relaxed = true), mockk(relaxed = true)
        ) { it == online }
        service.registerSource(source)
    }

    private fun mapping(importOffline: Boolean) =
        ImportMapping("fake", mapOf("world" to "survival"), ImportOptions(importOfflinePlayers = importOffline))

    @Test
    fun `off - only online players are imported, the others count as skipped`() {
        val result = runBlocking { service.executeImport("fake", mapping(importOffline = false)) }
        assertEquals(1, result.playersImported)
        assertEquals(1, result.playersSkipped)
        verify(exactly = 0) { source.getPlayerData(offline, any(), any()) }

        val preview = runBlocking { service.previewImport("fake", mapping(importOffline = false)) }!!
        assertEquals(1, preview.playersToSkip)
    }

    @Test
    fun `while storage cannot be reached an import and its preview refuse to run, nothing is imported`() {
        val storage = mockk<StorageService>(relaxed = true) {
            every { requireAvailable() } throws StorageUnavailableException("MYSQL storage cannot be reached right now")
        }
        val down = ImportService(
            mockk<MockedPlugin>(relaxed = true), CoroutineScope(Dispatchers.Unconfined),
            storage, mockk(relaxed = true), mockk(relaxed = true)
        ) { true }
        down.registerSource(source)

        assertThrows<StorageUnavailableException> { runBlocking { down.executeImport("fake", mapping(importOffline = true)) } }
        assertThrows<StorageUnavailableException> { runBlocking { down.previewImport("fake", mapping(importOffline = true)) } }
        verify(exactly = 0) { source.getPlayerData(any(), any(), any()) }
    }

    @Test
    fun `on (the default) - every player is imported`() {
        val result = runBlocking { service.executeImport("fake", mapping(importOffline = true)) }
        assertEquals(2, result.playersImported)
        assertEquals(0, result.playersSkipped)
    }
}
