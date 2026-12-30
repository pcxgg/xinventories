package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.stacks
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.menu.PlayerListGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.VersionBrowserGUI
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import java.util.UUID

/**
 * Menus that read storage open once the read is done, without the caller (a click handler or a
 * command on the server thread) waiting for it.
 */
@DisplayName("Menus loading from storage")
class AsyncMenuLoadTest {

    private lateinit var server: ServerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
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

    @Test
    @DisplayName("the audit log reads its database off the server thread and opens on the viewer's")
    fun auditLogReadsOffThread() {
        val admin = server.addPlayer()
        val storageThreads = sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher(1)
        every { plugin.storageDispatcher } returns storageThreads
        val readOn = java.util.concurrent.CompletableFuture<String>()
        coEvery { plugin.serviceManager.auditService!!.getEntriesInRange(any(), any(), any()) } coAnswers {
            readOn.complete(Thread.currentThread().name.substringBefore(" @"))
            emptyList()
        }
        val opened = java.util.concurrent.CountDownLatch(1)
        every { guiManager.open(admin, any()) } answers { opened.countDown() }

        try {
            sh.pcx.ashlar.inventories.internal.gui.menu.AuditLogGUI(plugin).open(admin)

            org.junit.jupiter.api.Assertions.assertTrue(opened.await(5, java.util.concurrent.TimeUnit.SECONDS))
            org.junit.jupiter.api.Assertions.assertEquals("xInventories-Storage", readOn.get())
        } finally {
            storageThreads.shutdown()
        }
    }

    @Test
    @DisplayName("the statistics dashboard opens only after its metrics were read")
    fun statisticsWaitForMetrics() {
        val admin = server.addPlayer()
        every { plugin.storageDispatcher } returns sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher(1)
        val metrics = CompletableDeferred<sh.pcx.ashlar.inventories.internal.service.PluginMetrics>()
        coEvery { plugin.serviceManager.metricsService.getMetrics() } coAnswers { metrics.await() }
        val opened = java.util.concurrent.CountDownLatch(1)
        every { guiManager.open(admin, any()) } answers { opened.countDown() }

        sh.pcx.ashlar.inventories.internal.gui.menu.StatisticsDashboardGUI(plugin).open(admin)

        org.junit.jupiter.api.Assertions.assertFalse(opened.await(200, java.util.concurrent.TimeUnit.MILLISECONDS))
        metrics.complete(mockk(relaxed = true))
        org.junit.jupiter.api.Assertions.assertTrue(opened.await(5, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("player details open after the data check, and Force Load reads the target on the target's thread")
    fun playerDetailForceLoadOnTargetThread() {
        val admin = server.addPlayer()
        val target = server.addPlayer()
        every { plugin.storageDispatcher } returns sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher(1)
        val group = sh.pcx.ashlar.inventories.internal.model.Group("survival")
        every { plugin.serviceManager.groupService.getAllGroups() } returns listOf(group)
        coEvery { plugin.serviceManager.storageService.hasData(target.uniqueId, "survival") } returns true
        val targetThread = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "target-region") }
        every { plugin.dispatcherFor(target) } returns targetThread.asCoroutineDispatcher()
        val worldReadOn = java.util.concurrent.CompletableFuture<String>()
        every { plugin.serviceManager.groupService.getGroupForWorld(any<org.bukkit.World>()) } answers {
            worldReadOn.complete(Thread.currentThread().name.substringBefore(" @"))
            group
        }
        val opened = java.util.concurrent.CountDownLatch(1)
        every { guiManager.open(admin, any()) } answers { opened.countDown() }

        try {
            val gui = sh.pcx.ashlar.inventories.internal.gui.menu.PlayerDetailGUI(plugin, target.uniqueId, target.name)
            gui.open(admin)
            org.junit.jupiter.api.Assertions.assertTrue(opened.await(5, java.util.concurrent.TimeUnit.SECONDS))

            gui.press(admin, 5 * 9 + 4, sh.pcx.mortar.menus.SlotClick.LEFT)

            org.junit.jupiter.api.Assertions.assertEquals("target-region", worldReadOn.get(5, java.util.concurrent.TimeUnit.SECONDS))
        } finally {
            targetThread.shutdownNow()
        }
    }

    @Test
    @DisplayName("the inventory editor reads the record before opening, and an unreadable one cannot be edited")
    fun editorUnreadableRecord() {
        val admin = server.addPlayer()
        every { plugin.storageDispatcher } returns sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher(1)
        val result = CompletableDeferred<sh.pcx.ashlar.inventories.internal.storage.LoadResult>()
        coEvery { plugin.serviceManager.storageService.loadPlayerDataResult(any(), "survival", any()) } coAnswers { result.await() }
        every { plugin.serviceManager.inventoryService.switchGuard } returns sh.pcx.ashlar.inventories.internal.service.PlayerSwitchGuard()
        every { plugin.plugin.server } returns server
        every { guiManager.editors } returns sh.pcx.ashlar.inventories.internal.gui.Editors(plugin)
        val shown = java.util.concurrent.CompletableFuture<sh.pcx.ashlar.inventories.internal.gui.AbstractGUI>()
        val opened = java.util.concurrent.CountDownLatch(1)
        every { guiManager.open(admin, any()) } answers { shown.complete(secondArg()); opened.countDown() }

        sh.pcx.ashlar.inventories.internal.gui.menu.InventoryEditorGUI(plugin, UUID.randomUUID(), "Target", "survival").open(admin)

        org.junit.jupiter.api.Assertions.assertFalse(opened.await(200, java.util.concurrent.TimeUnit.MILLISECONDS))
        result.complete(sh.pcx.ashlar.inventories.internal.storage.LoadResult.Failed(IllegalStateException("corrupt")))
        org.junit.jupiter.api.Assertions.assertTrue(opened.await(5, java.util.concurrent.TimeUnit.SECONDS))
        org.junit.jupiter.api.Assertions.assertNull(guiManager.editors.of(admin), "no editor is open")
        org.junit.jupiter.api.Assertions.assertEquals(org.bukkit.Material.BARRIER, shown.get().stacks(admin)[22]?.type)
    }
}
