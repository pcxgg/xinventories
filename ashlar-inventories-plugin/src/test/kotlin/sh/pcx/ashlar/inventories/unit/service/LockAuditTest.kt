package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryUnlockEvent
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.AuditService
import sh.pcx.ashlar.inventories.internal.service.LockingService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.nio.file.Path
import java.util.logging.Logger

/**
 * Locks and unlocks are written to the audit log, as the docs say: before 1.3.1 AuditService had
 * logLock and logUnlock, but nothing called them.
 */
@DisplayName("Locks in the audit log")
class LockAuditTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var target: PlayerMock
    private lateinit var staff: PlayerMock
    private lateinit var audit: AuditService
    private lateinit var service: LockingService
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("LockAuditTest"), false)
        target = server.addPlayer("Steve")
        staff = server.addPlayer("Mira")
        audit = mockk(relaxed = true)
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { this@mockk.plugin.dataFolder } returns tempDir.toFile()
            every { configManager.mainConfig } returns MainConfig()
            every { serviceManager.auditService } returns audit
            every { scheduler.isOwnedByCurrentThread(any<org.bukkit.entity.Entity>()) } returns true
        }
        service = LockingService(plugin, scope)
    }

    @AfterEach
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.children.toList().joinAll() }
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("a lock is logged with who locked, whom and why")
    fun lockIsLogged() {
        assertNotNull(service.lockInventory(target.uniqueId, staff.uniqueId, reason = "dupe report"))

        verify { audit.logLockBy(staff.uniqueId, target.uniqueId, "Steve", "dupe report") }
    }

    @Test
    @DisplayName("a lock from the console is logged without a player as actor")
    fun consoleLockIsLogged() {
        assertNotNull(service.lockInventory(target.uniqueId, null))

        verify { audit.logLockBy(null, target.uniqueId, "Steve", null) }
    }

    @Test
    @DisplayName("an unlock is logged with who unlocked")
    fun unlockIsLogged() {
        service.lockInventory(target.uniqueId, null)

        service.unlockInventory(target.uniqueId, InventoryUnlockEvent.UnlockReason.MANUAL, by = staff)

        verify { audit.logUnlock(staff, target.uniqueId, "Steve") }
    }

    @Test
    @DisplayName("a lock that ran out is logged as the server's")
    fun expiryIsLogged() {
        service.lockInventory(target.uniqueId, null)

        service.unlockInventory(target.uniqueId, InventoryUnlockEvent.UnlockReason.EXPIRED)

        verify { audit.logLockExpired(target.uniqueId, "Steve") }
    }
}
