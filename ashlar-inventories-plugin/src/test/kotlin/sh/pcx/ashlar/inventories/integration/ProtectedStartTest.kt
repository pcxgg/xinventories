package sh.pcx.ashlar.inventories.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.ashlar.inventories.internal.service.StorageService.Availability
import sh.pcx.mortar.bukkit.BukkitBody
import sh.pcx.mortar.testkit.PluginTestSupport
import java.net.ServerSocket
import java.nio.file.Files

/**
 * The whole plugin on MockBukkit with MySQL settings pointing at a closed port: it finishes
 * enabling in protected mode with every service started, /ashinv status says so, and a reload that
 * points it at a working storage (SQLite) connects without a restart.
 */
@DisplayName("Protected start (storage unreachable at start)")
class ProtectedStartTest : PluginTestSupport() {

    override fun bodyClass(): Class<out BukkitBody> = AshlarInventoriesBody::class.java

    private fun bootstrap() = body() as AshlarInventoriesBody

    private fun storage() = bootstrap().serviceManager.storageService

    override fun loaded(): Boolean = runCatching { storage().cache }.isSuccess

    override fun pendingWrites(): Int = storage().cache.getDirtyCount()

    /** A port nothing listens on. */
    private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun `an unreachable database at start leaves the plugin enabled and protected, and a reload connects it`() {
        val port = closedPort()
        restartWithConfig { config ->
            config.replaceFirst("  type: \"yaml\"\n", "  type: mysql\n").replaceFirst("    port: 3306\n", "    port: $port\n")
        }

        assertTrue(plugin.isEnabled)
        assertEquals(Availability.CONNECTING, storage().availability)
        assertTrue(bootstrap().serviceManager.isInitialized(), "every service started")

        consoleLines()
        console("ashinv status")
        awaitConsole("not connected since the start")
        awaitConsole("Protected mode")

        val config = plugin.dataFolder.toPath().resolve("config.yml")
        Files.writeString(config, Files.readString(config).replaceFirst("  type: mysql\n", "  type: sqlite\n"))
        console("ashinv reload")
        await("storage connected") { storage().isAvailable }

        consoleLines()
        console("ashinv status")
        awaitConsole("SQLITE, connected")
    }
}
