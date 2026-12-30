package sh.pcx.ashlar.inventories.internal.platform

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.IllegalPluginAccessException
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask
import sh.pcx.ashlar.inventories.internal.util.Logging

/** A scheduled task that can be cancelled. */
interface TaskHandle {
    fun cancel()

    /** True once [cancel] was called, and for [NONE]. */
    fun isCancelled(): Boolean

    companion object {
        /** Nothing was scheduled (the plugin is disabled); cancelling it does nothing. */
        val NONE: TaskHandle = object : TaskHandle {
            override fun cancel() {}
            override fun isCancelled() = true
            override fun toString() = "TaskHandle.NONE"
        }

        /** A handle that runs [onCancel] on its first [cancel]. */
        operator fun invoke(onCancel: () -> Unit): TaskHandle = object : TaskHandle {
            @Volatile
            private var cancelled = false

            override fun cancel() {
                if (cancelled) return
                cancelled = true
                onCancel()
            }

            override fun isCancelled() = cancelled
        }
    }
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
     *
     * The other methods return [TaskHandle.NONE] and run nothing once the plugin is disabled.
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

    /**
     * Runs now, on the calling thread, the tasks for the main thread that were scheduled to run as
     * soon as possible and have not run yet (each still runs only once); returns how many. For the
     * plugin's disable, which waits on the main thread for work that may itself be waiting for a
     * task queued there (a switch or save in flight when the server stops): the server would never
     * run that task again. Only what the calling thread may run: everything on the main thread, and
     * on Folia what it owns, which is everything once the server is stopping.
     */
    fun runPendingNow(): Int = 0

    companion object {
        const val REGION_SCHEDULER_CLASS = "sh.pcx.ashlar.inventories.internal.platform.paper.RegionPlatformScheduler"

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

    private fun BukkitTask.handle(): TaskHandle = object : TaskHandle {
        override fun cancel() = this@handle.cancel()
        override fun isCancelled() = this@handle.isCancelled
    }

    /**
     * Schedules through [submit]; [TaskHandle.NONE] once the plugin is disabled, where the Bukkit
     * scheduler would throw IllegalPluginAccessException at the caller.
     */
    private inline fun schedule(submit: () -> BukkitTask): TaskHandle {
        if (!plugin.isEnabled) return TaskHandle.NONE
        return try {
            submit().handle()
        } catch (e: IllegalPluginAccessException) {
            TaskHandle.NONE
        }
    }

    // The tasks scheduled for the next tick that have not run yet (see runPendingNow).
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<Once>()

    /** [task], run at most once: by the server's scheduler or by [runPendingNow], whichever comes first. */
    private inner class Once(private val task: Runnable) : Runnable {
        private val claimed = java.util.concurrent.atomic.AtomicBoolean(false)
        override fun run() {
            pending.remove(this)
            if (claimed.compareAndSet(false, true)) task.run()
        }
        fun runIfNotYet(): Boolean = claimed.compareAndSet(false, true).also { if (it) task.run() }
    }

    private fun once(task: Runnable): Once = Once(task).also { pending += it }

    override fun runPendingNow(): Int {
        if (!plugin.server.isPrimaryThread) return 0
        var ran = 0
        while (true) {
            val next = pending.poll() ?: break
            if (next.runIfNotYet()) ran++
        }
        return ran
    }

    override fun runGlobal(task: Runnable): TaskHandle = schedule { scheduler.runTask(plugin, once(task)) }

    override fun runGlobalLater(delayTicks: Long, task: Runnable): TaskHandle =
        schedule { scheduler.runTaskLater(plugin, task, delayTicks) }

    override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        schedule { scheduler.runTaskTimer(plugin, task, delayTicks, periodTicks) }

    override fun runAt(location: Location, task: Runnable): TaskHandle = runGlobal(task)

    override fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable): TaskHandle? =
        runForEntityLater(entity, 0L, retired, task)

    override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle? {
        if (!plugin.isEnabled) {
            retired?.run()
            return null
        }
        val body = Runnable { if (isPresent(entity)) task.run() else retired?.run() }
        return try {
            (if (delayTicks <= 0) scheduler.runTask(plugin, once(body)) else scheduler.runTaskLater(plugin, body, delayTicks))
                .handle()
        } catch (e: Exception) {
            // IllegalPluginAccessException while the plugin is disabling
            Logging.debug { "Could not schedule a task for ${entity.name}: ${e.message}" }
            retired?.run()
            null
        }
    }

    override fun runAsync(task: Runnable): TaskHandle = schedule { scheduler.runTaskAsynchronously(plugin, task) }

    override fun runAsyncLater(delayTicks: Long, task: Runnable): TaskHandle =
        schedule { scheduler.runTaskLaterAsynchronously(plugin, task, delayTicks) }

    override fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        schedule { scheduler.runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks) }

    override fun isGlobalThread(): Boolean = plugin.server.isPrimaryThread

    override fun isOwnedByCurrentThread(entity: Entity): Boolean = plugin.server.isPrimaryThread

    override fun isOwnedByCurrentThread(location: Location): Boolean = plugin.server.isPrimaryThread

    override fun cancelAll() = scheduler.cancelTasks(plugin)

    /** A player counts while online (a dead player is still there), other entities while valid. */
    private fun isPresent(entity: Entity): Boolean = if (entity is Player) entity.isOnline else entity.isValid
}
