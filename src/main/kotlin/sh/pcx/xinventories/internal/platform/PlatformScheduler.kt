package sh.pcx.xinventories.internal.platform

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask
import sh.pcx.xinventories.internal.util.Logging

/** A scheduled task that can be cancelled. */
fun interface TaskHandle {
    fun cancel()
}

/**
 * Where code runs. On Folia every region ticks on its own thread: an entity (a player) may only be
 * touched on the thread that owns it, a block or location on its region's thread, and server-wide
 * state on the global region thread. On Paper and Spigot all three are the main thread.
 *
 * Rules for callers:
 * - Touch a player (inventory, location, gamemode, messages that depend on them) only from
 *   [runForEntity] / the player's coroutine dispatcher, or code already on their thread
 *   (their events, [isOwnedByCurrentThread] true).
 * - Never touch another player from a player's thread: on Folia they may be in another region.
 *   Hop to their thread with [runForEntity].
 * - Server-wide work with no entity or location (timers, reading config, the online-player list)
 *   goes on the global thread ([runGlobal]); slow or blocking work goes [runAsync].
 * - Delays are in ticks everywhere (async delays are converted at 50 ms per tick).
 */
interface PlatformScheduler {

    fun runGlobal(task: Runnable): TaskHandle
    fun runGlobalLater(delayTicks: Long, task: Runnable): TaskHandle
    fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle

    /** Runs [task] on the thread that owns [location] (its region on Folia). */
    fun runAt(location: Location, task: Runnable): TaskHandle

    /**
     * Runs [task] on the thread that owns [entity]. If the entity is gone before it runs (a player
     * quit), [retired] runs instead, so exactly one of the two runs. Returns null, after calling
     * [retired], when it cannot be scheduled at all (entity already removed, plugin disabled).
     */
    fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable): TaskHandle?

    /** [runForEntity] after [delayTicks]. */
    fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle?

    fun runAsync(task: Runnable): TaskHandle
    fun runAsyncLater(delayTicks: Long, task: Runnable): TaskHandle
    fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle

    /** True on the global region thread (Folia) or the main thread (elsewhere). */
    fun isGlobalThread(): Boolean

    /** True when the current thread may touch [entity]. */
    fun isOwnedByCurrentThread(entity: Entity): Boolean

    /** True when the current thread may touch [location]. */
    fun isOwnedByCurrentThread(location: Location): Boolean

    /** Cancels every task this plugin scheduled that can be cancelled in bulk (on disable). */
    fun cancelAll()

    companion object {
        const val REGION_SCHEDULER_CLASS = "sh.pcx.xinventories.internal.platform.paper.RegionPlatformScheduler"

        /**
         * The scheduler for [kind]: Folia's region schedulers on Folia (loaded by name from the
         * paper source set), the Bukkit scheduler on Paper and Spigot.
         */
        fun create(plugin: Plugin, kind: PlatformKind = ServerPlatform.kind): PlatformScheduler {
            if (kind != PlatformKind.FOLIA) return BukkitPlatformScheduler(plugin)
            return try {
                Class.forName(REGION_SCHEDULER_CLASS, true, PlatformScheduler::class.java.classLoader)
                    .getConstructor(Plugin::class.java)
                    .newInstance(plugin) as PlatformScheduler
            } catch (e: ReflectiveOperationException) {
                throw IllegalStateException("Folia detected but its scheduler could not be loaded", e)
            }
        }
    }
}

/**
 * The Bukkit scheduler (Spigot and Paper): one main thread owns everything.
 */
class BukkitPlatformScheduler(private val plugin: Plugin) : PlatformScheduler {

    private val scheduler get() = plugin.server.scheduler

    private fun BukkitTask.handle() = TaskHandle { cancel() }

    override fun runGlobal(task: Runnable): TaskHandle = scheduler.runTask(plugin, task).handle()

    override fun runGlobalLater(delayTicks: Long, task: Runnable): TaskHandle =
        scheduler.runTaskLater(plugin, task, delayTicks).handle()

    override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        scheduler.runTaskTimer(plugin, task, delayTicks, periodTicks).handle()

    override fun runAt(location: Location, task: Runnable): TaskHandle = runGlobal(task)

    override fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable): TaskHandle? =
        runForEntityLater(entity, 0L, retired, task)

    override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle? {
        val body = Runnable { if (isPresent(entity)) task.run() else retired?.run() }
        return try {
            (if (delayTicks <= 0) scheduler.runTask(plugin, body) else scheduler.runTaskLater(plugin, body, delayTicks))
                .handle()
        } catch (e: Exception) {
            // IllegalPluginAccessException while the plugin is disabling
            Logging.debug { "Could not schedule a task for ${entity.name}: ${e.message}" }
            retired?.run()
            null
        }
    }

    override fun runAsync(task: Runnable): TaskHandle = scheduler.runTaskAsynchronously(plugin, task).handle()

    override fun runAsyncLater(delayTicks: Long, task: Runnable): TaskHandle =
        scheduler.runTaskLaterAsynchronously(plugin, task, delayTicks).handle()

    override fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        scheduler.runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks).handle()

    override fun isGlobalThread(): Boolean = plugin.server.isPrimaryThread

    override fun isOwnedByCurrentThread(entity: Entity): Boolean = plugin.server.isPrimaryThread

    override fun isOwnedByCurrentThread(location: Location): Boolean = plugin.server.isPrimaryThread

    override fun cancelAll() = scheduler.cancelTasks(plugin)

    /** A player counts while online (a dead player is still there), other entities while valid. */
    private fun isPresent(entity: Entity): Boolean = if (entity is Player) entity.isOnline else entity.isValid
}
