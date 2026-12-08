package sh.pcx.xinventories.unit.import

import sh.pcx.xinventories.internal.service.StorageService
import sh.pcx.xinventories.internal.storage.StorageUnavailableException
import org.junit.jupiter.api.assertThrows
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.import.ImportService
import sh.pcx.xinventories.internal.model.ImportGroup
import sh.pcx.xinventories.internal.model.ImportMapping
import sh.pcx.xinventories.internal.model.ImportOptions
import sh.pcx.xinventories.internal.model.ImportSource
import sh.pcx.xinventories.internal.model.ImportedPlayerData
import sh.pcx.xinventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/** import-mapping.yml `importOfflinePlayers: false` imports only the players who are online. */
@DisplayName("importOfflinePlayers")
class ImportOfflinePlayersTest {

    private val online = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
    private val offline = UUID.fromString("00000000-0000-0000-0000-0000000000a2")
    private lateinit var source: ImportSource
    private lateinit var service: ImportService

    @BeforeEach
    fun setUp() {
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
        service = ImportService(
            mockk<XInventories>(relaxed = true), CoroutineScope(Dispatchers.Unconfined),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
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
            mockk<XInventories>(relaxed = true), CoroutineScope(Dispatchers.Unconfined),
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
