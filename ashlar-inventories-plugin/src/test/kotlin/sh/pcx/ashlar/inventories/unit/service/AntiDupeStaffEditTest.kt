package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.service.AntiDupeService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

/** The item-count notice compares only with what the player left a group with, not staff edits since. */
@DisplayName("Anti-dupe and staff edits")
class AntiDupeStaffEditTest {

    private lateinit var server: ServerMock
    private lateinit var service: AntiDupeService

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("AntiDupeStaffEditTest"), false)
        val plugin = mockk<MockedPlugin>(relaxed = true) { every { configManager.mainConfig } returns MainConfig() }
        service = AntiDupeService(plugin, CoroutineScope(Dispatchers.Unconfined)).also { it.initialize() }
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    @Test
    @DisplayName("stored items that grew while the player was away are reported, unless staff changed the record")
    fun staffEditForgetsCount() {
        val player = server.addPlayer()
        assertTrue(service.isEnabled, "on by default")

        service.recordGroupItemCount(player.uniqueId, "survival", 20)
        assertNotNull(service.checkGroupItemCount(player, "survival", 200), "grown by itself: reported")

        service.recordGroupItemCount(player.uniqueId, "survival", 20)
        service.forgetGroupItemCount(player.uniqueId, "survival")
        assertTrue(service.checkGroupItemCount(player, "survival", 200) == null, "after a staff edit: not reported")
    }
}
