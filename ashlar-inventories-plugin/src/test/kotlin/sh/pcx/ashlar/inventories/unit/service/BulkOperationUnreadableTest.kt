package sh.pcx.ashlar.inventories.unit.service

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.runsOfflineWrites
import sh.pcx.ashlar.inventories.internal.model.InventoryTemplate
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.BulkOperationService
import sh.pcx.ashlar.inventories.internal.service.BulkOperationProgress
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/** Bulk operations must not write over a stored record that could not be read. */
@DisplayName("Bulk operations and unreadable records")
class BulkOperationUnreadableTest {

    private val readable = UUID.randomUUID()
    private val unreadable = UUID.randomUUID()
    private lateinit var storageService: StorageService
    private lateinit var plugin: MockedPlugin
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("BulkOperationUnreadableTest"), debug = false)
        storageService = mockk(relaxed = true) {
            coEvery { getAllPlayerUUIDs() } returns setOf(readable, unreadable)
            coEvery { getPlayerGroups(any()) } returns setOf("survival")
            coEvery { loadPlayerDataForUpdate(readable, "survival", any()) } answers {
                PlayerData(readable, "Readable", "survival", thirdArg<GameMode?>() ?: GameMode.SURVIVAL)
            }
            coEvery { loadPlayerDataForUpdate(unreadable, "survival", any()) } throws UnreadableRecordException("corrupt")
            coEvery { savePlayerDataImmediate(any()) } returns true
        }
        plugin = mockk(relaxed = true) {
            every { serviceManager.storageService } returns storageService
            every { serviceManager.templateService.getTemplate("kit") } returns
                InventoryTemplate("kit", inventory = PlayerData(UUID.randomUUID(), "kit", "survival", GameMode.SURVIVAL))
            every { serviceManager.auditService } returns null
        }
        plugin.serviceManager.inventoryService.runsOfflineWrites()
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("apply-template skips and counts an unreadable record instead of replacing it")
    fun applyTemplateSkipsUnreadable(): Unit = runBlocking {
        val result = BulkOperationService(plugin, scope)
            .applyTemplateToGroup(mockk<CommandSender>(relaxed = true), "survival", "kit")

        assertEquals(1, result.successCount)
        assertEquals(1, result.failCount)
        coVerify(exactly = 0) { storageService.savePlayerDataImmediate(match { it.uuid == unreadable }) }
        coVerify(exactly = 1) { storageService.savePlayerDataImmediate(match { it.uuid == readable }) }
    }

    @Test
    @DisplayName("an operation that is over at once is not listed as running afterwards")
    fun quickOperationIsNotLeftActive(): Unit = runBlocking {
        val service = BulkOperationService(plugin, CoroutineScope(Dispatchers.Unconfined))
        var listed = 0

        service.applyTemplateToGroup(mockk<CommandSender>(relaxed = true), "survival", "kit") { listed = service.getActiveOperations().size }

        assertEquals(1, listed)
        assertEquals(emptyList<BulkOperationProgress>(), service.getActiveOperations())
    }
}
