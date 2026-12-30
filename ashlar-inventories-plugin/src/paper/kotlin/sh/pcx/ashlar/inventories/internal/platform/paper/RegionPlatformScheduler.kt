package sh.pcx.ashlar.inventories.internal.platform.paper

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.IllegalPluginAccessException
import org.bukkit.plugin.Plugin
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * Folia's schedulers: global region, region by location, per entity, async. Loaded by name from
 * PlatformScheduler.create on Folia only. Folia's delayed and repeating tasks need delays of at
 * least one tick, so shorter ones are raised to one.
 *
 * Folia cancels a plugin's global and async tasks in bulk but not its region and entity tasks, so
 * every task is tracked until it has run and [cancelAll] cancels the ones still outstanding. Each
 * task checks its own cancelled flag before it runs. Once the plugin is disabled nothing is
 * scheduled: [TaskHandle.NONE] (and, for an entity, the retired callback and null).
 */
class RegionPlatformScheduler(private val plugin: Plugin) : PlatformScheduler {

    private val outstanding: MutableSet<Tracked> = ConcurrentHashMap.newKeySet()

    /** One scheduled task: Folia's handle and this plugin's own cancelled flag. */
    private inner class Tracked(private val repeating: Boolean) : TaskHandle {
        @Volatile
        var task: ScheduledTask? = null

        @Volatile
        private var cancelled = false

        /** For a task due as soon as possible: runs it here if this thread may; see [runPendingNow]. */
        @Volatile
        var runHere: (() -> Boolean)? = null

        private val claimed = AtomicBoolean(false)

        /** Runs [body] unless cancelled; a one-shot task is then done, and runs or retires only once. */
        fun run(body: Runnable) {
            if (cancelled) return
            if (!repeating) {
                outstanding.remove(this)
                if (!claimed.compareAndSet(false, true)) return
            }
            body.run()
        }

        /** The server retired the task (its entity is gone): it will never run. */
        fun retire(retired: Runnable?) {
            outstanding.remove(this)
            if (!cancelled && claimed.compareAndSet(false, true)) retired?.run()
        }

        override fun cancel() {
            cancelled = true
            outstanding.remove(this)
            try {
                task?.cancel()
            } catch (e: RuntimeException) {
                // The flag keeps the task from running where the server cannot cancel it.
            }
        }

        override fun isCancelled() = cancelled
    }

    /** Schedules through [submit] and tracks the task; [TaskHandle.NONE] when that is not possible. */
    private fun schedule(
        repeating: Boolean,
        task: Runnable,
        mayRunHere: (() -> Boolean)? = null,
        submit: (Consumer<ScheduledTask>) -> ScheduledTask
    ): TaskHandle {
        if (!plugin.isEnabled) return TaskHandle.NONE
        val tracked = Tracked(repeating)
        if (mayRunHere != null) tracked.runHere = { mayRunHere().also { if (it) tracked.run(task) } }
        outstanding.add(tracked)
        return try {
            tracked.task = submit(Consumer { tracked.run(task) })
            tracked
        } catch (e: IllegalPluginAccessException) {
            outstanding.remove(tracked)
            TaskHandle.NONE
        }
    }

    // The thread that stops the server is not the global region's, but nothing else ticks by then.
    override fun runGlobal(task: Runnable): TaskHandle =
        schedule(false, task, { Bukkit.isStopping() || isGlobalThread() }) { Bukkit.getGlobalRegionScheduler().run(plugin, it) }

    override fun runGlobalLater(delayTicks: Long, task: Runnable): TaskHandle =
        schedule(false, task) { Bukkit.getGlobalRegionScheduler().runDelayed(plugin, it, ticks(delayTicks)) }

    override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        schedule(true, task) {
            Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, it, ticks(delayTicks), ticks(periodTicks))
        }

    override fun runAt(location: Location, task: Runnable): TaskHandle =
        schedule(false, task, { isOwnedByCurrentThread(location) }) { Bukkit.getRegionScheduler().run(plugin, location, it) }

    override fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable): TaskHandle? =
        scheduleForEntity(entity, retired, task, soon = true) { body, onRetired -> entity.scheduler.run(plugin, body, onRetired) }

    override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle? =
        scheduleForEntity(entity, retired, task) { body, onRetired ->
            entity.scheduler.runDelayed(plugin, body, onRetired, ticks(delayTicks))
        }

    /** Folia returns null, without calling retired, when the entity is already removed. */
    private fun scheduleForEntity(
        entity: Entity,
        retired: Runnable?,
        task: Runnable,
        soon: Boolean = false,
        submit: (Consumer<ScheduledTask>, Runnable) -> ScheduledTask?
    ): TaskHandle? {
        if (plugin.isEnabled) {
            val tracked = Tracked(false)
            outstanding.add(tracked)
            // A player who left counts as retired even where the entity is not removed yet, the
            // same rule as on Paper and Spigot.
            val body = Runnable { if (entity is Player && !entity.isOnline) retired?.run() else task.run() }
            if (soon) {
                tracked.runHere = {
                    // One who left is touched by nobody any more: only [retired] is told.
                    val may = (entity is Player && !entity.isOnline) || isOwnedByCurrentThread(entity)
                    if (may) tracked.run(body)
                    may
                }
            }
            // Always given, so a task the server retires instead of running leaves the outstanding
            // set and does not keep the entity reachable.
            val scheduled = try {
                submit(Consumer { tracked.run(body) }, Runnable { tracked.retire(retired) })
            } catch (e: Exception) {
                null // IllegalPluginAccessException while the plugin is disabling
            }
            if (scheduled != null) {
                tracked.task = scheduled
                return tracked
            }
            outstanding.remove(tracked)
        }
        retired?.run()
        return null
    }

    override fun runAsync(task: Runnable): TaskHandle =
        schedule(false, task) { Bukkit.getAsyncScheduler().runNow(plugin, it) }

    override fun runAsyncLater(delayTicks: Long, task: Runnable): TaskHandle =
        schedule(false, task) {
            Bukkit.getAsyncScheduler().runDelayed(plugin, it, millis(delayTicks), TimeUnit.MILLISECONDS)
        }

    override fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        schedule(true, task) {
            Bukkit.getAsyncScheduler().runAtFixedRate(
                plugin, it, millis(delayTicks), millis(ticks(periodTicks)), TimeUnit.MILLISECONDS
            )
        }

    override fun isGlobalThread(): Boolean = Bukkit.isGlobalTickThread()

    override fun isOwnedByCurrentThread(entity: Entity): Boolean = Bukkit.isOwnedByCurrentRegion(entity)

    override fun isOwnedByCurrentThread(location: Location): Boolean = Bukkit.isOwnedByCurrentRegion(location)

    /**
     * A stopping Folia halts its regions before it disables the plugins, and what was queued on them
     * then neither runs nor retires; the thread that stops the server owns everything from there on.
     * Where the regions still tick (only this plugin is disabled) the calling thread does not own
     * them, and their tasks are left to them.
     */
    override fun runPendingNow(): Int {
        if (plugin.isEnabled) return 0
        return outstanding.toTypedArray().count { it.runHere?.invoke() == true }
    }

    override fun cancelAll() {
        outstanding.toTypedArray().forEach { it.cancel() }
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin)
        Bukkit.getAsyncScheduler().cancelTasks(plugin)
    }

    /** Tasks scheduled and not yet run, retired or cancelled; for tests. */
    fun outstanding(): Int = outstanding.size

    private fun ticks(delay: Long) = delay.coerceAtLeast(1L)

    private fun millis(ticks: Long) = ticks.coerceAtLeast(0L) * MILLIS_PER_TICK

    private companion object {
        const val MILLIS_PER_TICK = 50L
    }
}
