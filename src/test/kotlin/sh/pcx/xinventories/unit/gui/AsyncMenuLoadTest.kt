package sh.pcx.xinventories.unit.gui

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.gui.GUIManager
import sh.pcx.xinventories.internal.gui.menu.PlayerListGUI
import sh.pcx.xinventories.internal.gui.menu.VersionBrowserGUI
import sh.pcx.xinventories.internal.model.InventoryVersion
import java.util.UUID

/**
 * Menus that read storage open once the read is done, without the caller (a click handler or a
 * command on the server thread) waiting for it.
 */
@DisplayName("Menus loading from storage")
class AsyncMenuLoadTest {

    private lateinit var server: ServerMock
    private val plugin = mockk<XInventories>(relaxed = true)
    private val guiManager = mockk<GUIManager>(relaxed = true)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        every { plugin.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.guiManager } returns guiManager
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("the all-players list opens after the stored players are read, not before")
    fun playerListWaitsForStorage() {
        val admin = server.addPlayer()
        val stored = CompletableDeferred<Set<UUID>>()
        coEvery { plugin.serviceManager.storageService.getAllPlayerUUIDs() } coAnswers { stored.await() }

        val gui = PlayerListGUI(plugin, 0, showOnlineOnly = false)
        gui.open(admin) // returns while the read is pending

        verify(exactly = 0) { guiManager.open(any(), any()) }
        stored.complete(setOf(admin.uniqueId))
        verify(exactly = 1) { guiManager.open(admin, gui) }
    }

    @Test
    @DisplayName("the version browser is not opened for a viewer who left during the read")
    fun versionBrowserSkipsGoneViewer() {
        val admin = server.addPlayer()
        val versions = CompletableDeferred<List<InventoryVersion>>()
        coEvery { plugin.serviceManager.versioningService.getVersions(any(), any(), any()) } coAnswers {
            versions.await()
        }

        VersionBrowserGUI(plugin, UUID.randomUUID(), "Target").open(admin)
        admin.disconnect()
        versions.complete(emptyList())

        verify(exactly = 0) { guiManager.open(any(), any()) }
    }
}
