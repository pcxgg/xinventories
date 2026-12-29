package sh.pcx.ashlar.inventories

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.plugin.java.JavaPlugin
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.command.CommandManager
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.hook.HookManager
import sh.pcx.ashlar.inventories.internal.listener.ListenerManager
import sh.pcx.ashlar.inventories.internal.service.ServiceManager
import sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher

/**
 * Interface providing access to plugin resources and services.
 *
 * This interface abstracts the plugin context, allowing components to work
 * with both the traditional [XInventories] plugin class and the new
 * [XInventoriesBootstrap] loaded through the dependency loader.
 *
 * All managers and services should depend on this interface rather than
 * concrete plugin classes for flexibility.
 *
 * Note: This interface deliberately avoids properties like `server`, `dataFolder`,
 * `logger`, `description`, `config`, and `isEnabled` to prevent conflicts with
 * JavaPlugin's final methods when implemented by classes that extend JavaPlugin.
 * Use `plugin.server`, `plugin.dataFolder`, etc. instead.
 */
interface PluginContext : CoroutineScope {

    /**
     * The underlying JavaPlugin instance.
     * Use this for Bukkit API calls that require a Plugin reference.
     * Access server, dataFolder, logger, etc. through this property.
     */
    val plugin: JavaPlugin

    /**
     * Schedules tasks on the right thread for the platform (Folia's regions, or the main thread).
     * See [PlatformScheduler] for which thread may touch what.
     */
    val scheduler: PlatformScheduler

    /**
     * Coroutines on the global thread (Folia's global region, the main thread elsewhere): for
     * server-wide work that touches no particular player. The plugin [scope] runs on it.
     */
    val globalDispatcher: CoroutineDispatcher

    /**
     * Coroutines on the thread that owns [entity] (its region on Folia, the main thread
     * elsewhere). Anything that reads or changes a player runs on that player's dispatcher. See
     * [sh.pcx.ashlar.inventories.internal.platform.EntityDispatcher] for what happens once they leave.
     */
    fun dispatcherFor(entity: Entity): CoroutineDispatcher

    /** The dispatcher for [sender]: theirs for a player (or other entity), the global one otherwise. */
    fun dispatcherForSender(sender: CommandSender): CoroutineDispatcher =
        if (sender is Entity) dispatcherFor(sender) else globalDispatcher

    /**
     * Dispatcher for async storage operations.
     */
    val storageDispatcher: AsyncStorageDispatcher

    /**
     * The configuration manager.
     */
    val configManager: ConfigManager

    /**
     * The service manager containing all plugin services.
     */
    val serviceManager: ServiceManager

    /**
     * The listener manager for event handling.
     */
    val listenerManager: ListenerManager

    /**
     * The command manager for command handling.
     */
    val commandManager: CommandManager

    /**
     * The GUI manager for inventory GUIs.
     */
    val guiManager: GUIManager

    /**
     * The hook manager for external plugin integrations.
     */
    val hookManager: HookManager

    /**
     * The coroutine scope for launching coroutines.
     */
    val scope: CoroutineScope
        get() = this

    /**
     * Reloads the plugin configuration.
     *
     * @return true if reload was successful
     */
    fun reload(): Boolean
}
