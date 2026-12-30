package sh.pcx.ashlar.inventories

import org.bukkit.Location
import org.bukkit.entity.Player
import sh.pcx.mortar.bukkit.teleport.TeleportResult
import sh.pcx.mortar.model.lang.Message
import java.util.concurrent.CompletableFuture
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
 * What the services, menus and commands of 1.x get of the plugin: its managers, threads and
 * coroutines. Given by [AshlarInventoriesBody]. A slice that moves its part onto Mortar's modules
 * takes what it needs from there and leaves this interface alone.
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
     * Moves [player] to [target] through Mortar's safe teleport: one at a time across the PCX plugins,
     * with Ashlar Worlds asked before they enter another world. With [nearestSafe] they land on the
     * safe spot nearest to it, or stay (NO_SAFE_SPOT); without it, exactly there. Any thread; the
     * result always comes, never as a failure.
     */
    fun teleport(player: Player, target: Location, nearestSafe: Boolean, cause: String): CompletableFuture<TeleportResult>

    /** Sends one of Mortar's own messages, such as [TeleportResult.message], in the player's language. */
    fun tell(player: Player, message: Message)

    /**
     * Reloads the plugin configuration.
     *
     * @return true if reload was successful
     */
    fun reload(): Boolean

    /**
     * The class loader with the JDBC driver of the feature set [feature] (`mariadb`, `postgresql`),
     * fetched first when it is not there yet. Blocking: never on a server thread.
     *
     * @throws java.io.IOException when it cannot be fetched
     */
    fun driverLoader(feature: String): ClassLoader
}
