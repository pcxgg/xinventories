package sh.pcx.ashlar.inventories.unit.pcxapi

import io.mockk.every
import io.mockk.mockk
import org.bukkit.plugin.PluginDescriptionFile
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import sh.pcx.ashlar.inventories.internal.pcxapi.PcxService
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import java.io.File
import java.util.logging.Logger

/** /ashinv reload puts the service: switches in force at once: the check starts, stops, and asks. */
@DisplayName("PCX service switches on reload")
class PcxServiceSwitchesTest {

    @TempDir
    lateinit var folder: File

    private var settings = ServiceConfig()
    private var asks = 0
    private var timersStarted = 0
    private var timersCancelled = 0
    private lateinit var service: PcxService

    @BeforeEach
    fun setUp() {
        val scheduler = mockk<PlatformScheduler>(relaxed = true) {
            every { runAsync(any()) } answers { asks++; TaskHandle { } }
            every { runGlobalTimer(any(), any(), any()) } answers { timersStarted++; TaskHandle { timersCancelled++ } }
        }
        val context = mockk<PluginContext>(relaxed = true) {
            every { this@mockk.scheduler } returns scheduler
            every { configManager.mainConfig } answers { MainConfig(service = settings) }
            every { plugin.dataFolder } returns folder
            every { plugin.logger } returns Logger.getLogger("PcxServiceSwitchesTest")
            @Suppress("DEPRECATION")
            every { plugin.description } returns PluginDescriptionFile("xInventories", "1.3.0", "sh.pcx.Main")
            every { plugin.server.bukkitVersion } returns "26.3-R0.1-SNAPSHOT"
        }
        service = PcxService(context, "http://127.0.0.1:1")
    }

    @AfterEach
    fun tearDown() = service.stop()

    @Test
    fun `start asks once and starts the six-hourly check`() {
        service.start()
        assertEquals(1, asks)
        assertEquals(1, timersStarted)
    }

    @Test
    fun `switched off at start nothing runs, switched on by a reload it asks at once`() {
        settings = ServiceConfig(enabled = false)
        service.start()
        assertEquals(0, asks)
        assertEquals(0, timersStarted)

        settings = ServiceConfig()
        service.applySettings()

        assertEquals(1, asks, "a reload that switches the check on asks at once")
        assertEquals(1, timersStarted)
    }

    @Test
    fun `a reload that switches every part off stops the check`() {
        service.start()
        settings = ServiceConfig(updates = false, announcements = false, compatibility = false)
        service.applySettings()
        assertEquals(1, timersCancelled)
        assertEquals(1, asks)
    }

    @Test
    fun `a reload that switches one more part on asks again, an unchanged reload does not`() {
        settings = ServiceConfig(announcements = false)
        service.start()
        service.applySettings()
        assertEquals(1, asks, "nothing changed")

        settings = ServiceConfig()
        service.applySettings()
        assertEquals(2, asks, "announcements were switched on")
        assertEquals(1, timersStarted, "the running check is kept")
    }

    @Test
    fun `switching a part off asks nothing`() {
        service.start()
        settings = ServiceConfig(updates = false)
        service.applySettings()
        assertEquals(1, asks)
        assertEquals(0, timersCancelled)
    }
}
