package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.testsupport.pluginIn
import sh.pcx.ashlar.inventories.internal.service.ExpirationConfig
import sh.pcx.ashlar.inventories.internal.service.ExpirationService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.util.logging.Logger

/**
 * The `expiration` settings of a new config.yml are the built-in defaults.
 */
@DisplayName("Bundled config: expiration")
class BundledExpirationConfigTest {

    @TempDir
    lateinit var folder: File

    @Test
    fun `the bundled values are the built-in defaults`() {
        Logging.init(Logger.getLogger("BundledExpirationConfigTest"), false)
        val plugin = pluginIn(folder)
        val config = ConfigManager(plugin).also { it.loadAll() }
        every { plugin.configManager } returns config
        val service = ExpirationService(plugin, CoroutineScope(Dispatchers.Unconfined), mockk(relaxed = true), mockk(relaxed = true))
        service.reload()
        val status = service.getStatus()
        val defaults = ExpirationConfig()
        assertEquals(defaults.enabled, status.enabled)
        assertEquals(defaults.inactivityDays, status.inactivityDays)
        assertEquals(defaults.excludePermission, status.excludePermission)
        assertEquals(defaults.backupBeforeDelete, status.backupBeforeDelete)
        assertEquals(defaults.schedule, status.schedule)
        assertEquals(0, status.excludedPlayerCount)
    }
}
