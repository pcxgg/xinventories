package sh.pcx.xinventories.unit.config

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.internal.service.ExpirationConfig
import sh.pcx.xinventories.internal.service.ExpirationService
import sh.pcx.xinventories.internal.util.Logging
import java.io.File
import java.util.logging.Logger

/** The bundled config.yml lists every `expiration` setting the code reads, at its default. */
@DisplayName("Bundled config: expiration")
class BundledExpirationConfigTest {

    private val bundled = YamlConfiguration.loadConfiguration(File("src/main/resources/config.yml"))

    @Test
    fun `every expiration key the service reads is in the bundled config`() {
        listOf("enabled", "inactivity-days", "exclude-permission", "backup-before-delete", "schedule", "excluded-players")
            .forEach { assertTrue(bundled.contains("expiration.$it"), "expiration.$it is missing from config.yml") }
    }

    @Test
    fun `the bundled values are the built-in defaults`() {
        Logging.init(Logger.getLogger("BundledExpirationConfigTest"), false)
        val plugin = mockk<XInventories>(relaxed = true) { every { this@mockk.plugin.config } returns bundled }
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
