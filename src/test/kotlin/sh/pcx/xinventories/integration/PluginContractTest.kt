package sh.pcx.xinventories.integration

import org.bukkit.plugin.java.JavaPlugin
import org.junit.jupiter.api.DisplayName
import sh.pcx.xinventories.XInventoriesBootstrap
import sh.pcx.xinventories.loader.XInventoriesLoader
import sh.pcx.xinventories.testkit.PluginContract

/** The kit's whole-plugin contract: xInventories on MockBukkit, with its default config.yml (YAML storage). */
@DisplayName("Plugin contract (the whole plugin on MockBukkit)")
class PluginContractTest : PluginContract() {

    override fun pluginClass(): Class<out JavaPlugin> = XInventoriesLoader::class.java

    /** The plugin behind the loader (XInventoriesBootstrap.getInstance is never set). */
    private fun bootstrap(): XInventoriesBootstrap =
        XInventoriesLoader::class.java.getDeclaredField("bootstrap").apply { isAccessible = true }.get(plugin)
            as XInventoriesBootstrap

    private fun storage() = bootstrap().serviceManager.storageService

    override fun loaded(): Boolean = runCatching { storage().cache }.isSuccess

    override fun pendingWrites(): Int = storage().cache.getDirtyCount()

    override fun playerCommands(): List<String> = listOf(
        "xinv", "xinv help", "xinv save", "xinv whoami", "xinv group list", "xinv cache stats", "xinv stats",
        "xinv changelog", "xinv history KitPlayer", "xinv deaths KitPlayer"
    )

    override fun consoleCommands(): List<String> = listOf(
        "xinv", "xinv save KitPlayer", "xinv group list", "xinv cache stats", "xinv stats", "xinv backup list",
        "xinv sync status", "xinv itemformat status", "xinv reload"
    )

    override fun reloadCommand(): String = "xinv reload"

    /**
     * `/xinv reload` reads its files on the command's thread, as the template's reload does: it
     * reads config.yml (also to migrate it), groups.yml and the message files, and writes the
     * last-good copy of each file that loaded. Settings change on the server thread anyway, and a
     * reload is an admin's rare action, not a flow players trigger.
     */
    override fun allowedCalls(): Set<String> = setOf(
        "sh.pcx.xinventories.internal.config.ConfigManager.readStrict",
        "sh.pcx.xinventories.internal.config.ConfigMigrator.migrate",
        "sh.pcx.xinventories.internal.config.ConfigManager.writeAtomically"
    )
}
