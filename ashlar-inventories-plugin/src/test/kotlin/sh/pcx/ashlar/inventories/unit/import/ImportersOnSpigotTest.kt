package sh.pcx.ashlar.inventories.unit.import

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.import.MviImportSource
import sh.pcx.ashlar.inventories.internal.import.MyWorldsImportSource
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.util.logging.Logger

/** The importers that need Paper's byte item format say so up front on Spigot. */
class ImportersOnSpigotTest {

    @TempDir
    lateinit var plugins: File

    private lateinit var plugin: PluginContext

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("ImportersOnSpigotTest"))
        ServerPlatform.override(SpigotBridge)
        val dataFolder = File(plugins, "Ashlar Inventories").apply { mkdirs() }
        plugin = mockk(relaxed = true) { every { this@mockk.plugin.dataFolder } returns dataFolder }
    }

    @AfterEach
    fun tearDown() {
        ServerPlatform.override(null)
        MockBukkit.unmock()
    }

    @Test
    fun `MyWorlds import is refused with the reason`() {
        File(plugins, "My_Worlds").mkdirs()
        val result = MyWorldsImportSource(plugin).validate()
        assertFalse(result.isValid)
        assertTrue(result.issues.any { "Paper" in it }, result.issues.toString())
    }

    @Test
    fun `MVI import warns that byte-format items are skipped`() {
        File(plugins, "Multiverse-Inventories").mkdirs()
        val result = MviImportSource(plugin).validate()
        assertTrue(result.warnings.any { "byte format" in it }, result.warnings.toString())
    }
}
