package sh.pcx.ashlar.inventories.unit.service

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.bukkit.command.CommandSender
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.PerformanceConfig
import sh.pcx.ashlar.inventories.internal.service.BulkOperationService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/** `performance.batch-size`: how many players a bulk operation processes before it pauses. */
@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("performance.batch-size")
class BulkOperationBatchSizeTest {

    private fun service(batchSize: Int, players: Int, scope: TestScope): BulkOperationService {
        Logging.init(Logger.getLogger("BulkOperationBatchSizeTest"), debug = false)
        val uuids = (1..players).map { UUID(0, it.toLong()) }.toSet()
        val storage = mockk<StorageService>(relaxed = true) {
            coEvery { getAllPlayerUUIDs() } returns uuids
            coEvery { getPlayerGroups(any()) } returns setOf("survival")
        }
        val plugin = mockk<MockedPlugin>(relaxed = true) {
            every { serviceManager.storageService } returns storage
            every { serviceManager.auditService } returns null
            every { configManager.mainConfig } returns MainConfig(performance = PerformanceConfig(batchSize = batchSize))
        }
        return BulkOperationService(plugin, scope)
    }

    @Test
    fun `a bulk clear pauses once per batch`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            // Each pause is delay(1): one millisecond of virtual time.
            service(batchSize = 4, players = 12, scope = this).clearGroup(mockk<CommandSender>(relaxed = true), "survival")
            assertEquals(3, testScheduler.currentTime)
        }
        runTest(StandardTestDispatcher()) {
            service(batchSize = 100, players = 12, scope = this).clearGroup(mockk<CommandSender>(relaxed = true), "survival")
            assertEquals(0, testScheduler.currentTime)
        }
    }

    @Test
    fun `a batch size below 1 counts as 1`() = runTest {
        assertEquals(1, service(batchSize = 0, players = 0, scope = this).pauseEvery())
    }
}
