package sh.pcx.ashlar.inventories.integration

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.mortar.bukkit.BukkitBody
import sh.pcx.mortar.testkit.PluginContract

/** The kit's whole-plugin contract: Ashlar Inventories on MockBukkit, with its default config.yml (YAML storage). */
@DisplayName("Plugin contract (the whole plugin on MockBukkit)")
class PluginContractTest : PluginContract() {

    override fun bodyClass(): Class<out BukkitBody> = AshlarInventoriesBody::class.java

    private fun storage() = (body() as AshlarInventoriesBody).serviceManager.storageService

    override fun loaded(): Boolean = runCatching { storage().cache }.isSuccess

    override fun pendingWrites(): Int = storage().cache.getDirtyCount()

    override fun playerCommands(): List<String> = listOf(
        "ashinv", "ashinv help", "ashinv save", "ashinv whoami", "ashinv group list", "ashinv cache stats", "ashinv stats",
        "ashinv changelog", "ashinv history KitPlayer", "ashinv deaths KitPlayer", "xinv whoami"
    )

    override fun consoleCommands(): List<String> = listOf(
        "ashinv", "ashinv save KitPlayer", "ashinv group list", "ashinv cache stats", "ashinv stats", "ashinv backup list",
        "ashinv sync status", "ashinv itemformat status", "ashinv status", "ashinv mortar status", "ashinv reload"
    )

    override fun reloadCommand(): String = "ashinv reload"

    /**
     * `/ashinv reload` reads its files on the command's thread, as the template's reload does.
     * Settings change on the server thread anyway, and a reload is an admin's rare action, not a
     * flow players trigger.
     */
    override fun allowedCalls(): Set<String> = setOf(
        "sh.pcx.ashlar.inventories.internal.config.ConfigManager.readStrict",
        "sh.pcx.ashlar.inventories.internal.config.ConfigManager.writeAtomically",
        "sh.pcx.ashlar.inventories.AshlarInventoriesBody.reload"
    )

    @Test
    fun commandsStillRunAfterThePluginIsDisabledAndEnabledAgain() {
        restartWithConfig { it }
        consoleLines()
        console("ashinv status")
        awaitConsole("connected")
    }

    @Test
    fun theNamesOfOneDotXStillRunTheCommand() {
        for (name in listOf("xinventories", "xinv", "xi")) {
            consoleLines()
            console("$name status")
            awaitConsole("connected")
        }
    }
}
