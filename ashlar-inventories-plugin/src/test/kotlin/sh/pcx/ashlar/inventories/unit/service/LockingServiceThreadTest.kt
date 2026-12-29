package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLockEvent
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.LockingService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.logging.Logger

/** InventoryLockEvent fires on the locked player's thread (their region on Folia), not the caller's. */
@DisplayName("Inventory lock event thread")
class LockingServiceThreadTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var target: PlayerMock
    private val playerThread = Executors.newSingleThreadExecutor { Thread(it, "player-region") }
    private val firedOn = mutableListOf<String>()
    private var cancel = false
    private lateinit var service: LockingService

    // LockingService writes data/locks.yml in the background; tearDown waits for those writes, so
    // the temporary folder is not deleted while one is under way.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("LockingServiceThreadTest"), false)
        target = server.addPlayer()
        val mockPlugin = MockBukkit.createMockPlugin()
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun onLock(event: InventoryLockEvent) {
                firedOn += Thread.currentThread().name.substringBefore(" @")
                event.isCancelled = cancel
            }
        }, mockPlugin)
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin.dataFolder } returns tempDir.toFile()
            every { configManager.mainConfig } returns MainConfig()
            every { dispatcherFor(target) } returns playerThread.asCoroutineDispatcher()
            every { scheduler.isOwnedByCurrentThread(target) } answers { Thread.currentThread().name.startsWith("player-region") }
        }
        service = LockingService(plugin, scope)
    }

    @AfterEach
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        playerThread.shutdownNow()
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("lockInventoryAsync fires the event on the player's thread")
    fun asyncFiresOnPlayerThread() = runBlocking {
        val lock = service.lockInventoryAsync(target.uniqueId, null)

        assertNotNull(lock)
        assertEquals(listOf("player-region"), firedOn)
        assertEquals(true, service.isLocked(target.uniqueId))
    }

    @Test
    @DisplayName("the blocking lockInventory from an async thread also fires there, and a cancel is honoured")
    fun blockingFiresOnPlayerThread() {
        cancel = true
        val asyncThread = Executors.newSingleThreadExecutor { Thread(it, "some-async-task") }

        val lock = try {
            asyncThread.submit<sh.pcx.ashlar.inventories.internal.model.InventoryLock?> {
                service.lockInventory(target.uniqueId, null)
            }.get(10, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            asyncThread.shutdownNow()
        }

        assertNull(lock)
        assertEquals(listOf("player-region"), firedOn)
        assertEquals(false, service.isLocked(target.uniqueId))
    }

    @Test
    @DisplayName("lockInventory on a server thread that does not own the player fails at once and names lockInventoryAsync")
    fun wrongServerThreadFailsFast() {
        // The test thread is MockBukkit's main thread: a server thread, but not the player's.
        assertTrue(org.bukkit.Bukkit.isPrimaryThread())

        val error = assertThrows(IllegalStateException::class.java) { service.lockInventory(target.uniqueId, null) }

        assertTrue("lockInventoryAsync" in error.message!!, error.message)
        assertTrue(firedOn.isEmpty(), "nothing waited for the player's thread")
        assertEquals(false, service.isLocked(target.uniqueId))
    }
}
