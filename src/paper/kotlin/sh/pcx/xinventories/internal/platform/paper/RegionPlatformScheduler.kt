package sh.pcx.xinventories.internal.platform.paper

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.plugin.Plugin
import sh.pcx.xinventories.internal.platform.PlatformScheduler
import sh.pcx.xinventories.internal.platform.TaskHandle
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * Folia's schedulers: global region, region by location, per entity, async. Loaded by name from
 * PlatformScheduler.create on Folia only. Folia's delayed and repeating tasks need delays of at
 * least one tick, so shorter ones are raised to one.
 */
class RegionPlatformScheduler(private val plugin: Plugin) : PlatformScheduler {

    private fun ScheduledTask.handle() = TaskHandle { cancel() }

    private fun consumer(task: Runnable) = Consumer<ScheduledTask> { task.run() }

    override fun runGlobal(task: Runnable): TaskHandle =
        Bukkit.getGlobalRegionScheduler().run(plugin, consumer(task)).handle()

    override fun runGlobalLater(delayTicks: Long, task: Runnable): TaskHandle =
        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, consumer(task), ticks(delayTicks)).handle()

    override fun runGlobalTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        Bukkit.getGlobalRegionScheduler()
            .runAtFixedRate(plugin, consumer(task), ticks(delayTicks), ticks(periodTicks)).handle()

    override fun runAt(location: Location, task: Runnable): TaskHandle =
        Bukkit.getRegionScheduler().run(plugin, location, consumer(task)).handle()

    override fun runForEntity(entity: Entity, retired: Runnable?, task: Runnable): TaskHandle? =
        schedule(retired) { entity.scheduler.run(plugin, consumer(task), retired) }

    override fun runForEntityLater(entity: Entity, delayTicks: Long, retired: Runnable?, task: Runnable): TaskHandle? =
        schedule(retired) { entity.scheduler.runDelayed(plugin, consumer(task), retired, ticks(delayTicks)) }

    /** Folia returns null, without calling retired, when the entity is already removed. */
    private fun schedule(retired: Runnable?, block: () -> ScheduledTask?): TaskHandle? {
        val task = try {
            block()
        } catch (e: Exception) {
            null // IllegalPluginAccessException while the plugin is disabling
        }
        if (task == null) retired?.run()
        return task?.handle()
    }

    override fun runAsync(task: Runnable): TaskHandle =
        Bukkit.getAsyncScheduler().runNow(plugin, consumer(task)).handle()

    override fun runAsyncLater(delayTicks: Long, task: Runnable): TaskHandle =
        Bukkit.getAsyncScheduler()
            .runDelayed(plugin, consumer(task), millis(delayTicks), TimeUnit.MILLISECONDS).handle()

    override fun runAsyncTimer(delayTicks: Long, periodTicks: Long, task: Runnable): TaskHandle =
        Bukkit.getAsyncScheduler().runAtFixedRate(
            plugin, consumer(task), millis(delayTicks), millis(ticks(periodTicks)), TimeUnit.MILLISECONDS
        ).handle()

    override fun isGlobalThread(): Boolean = Bukkit.isGlobalTickThread()

    override fun isOwnedByCurrentThread(entity: Entity): Boolean = Bukkit.isOwnedByCurrentRegion(entity)

    override fun isOwnedByCurrentThread(location: Location): Boolean = Bukkit.isOwnedByCurrentRegion(location)

    override fun cancelAll() {
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin)
        Bukkit.getAsyncScheduler().cancelTasks(plugin)
    }

    private fun ticks(delay: Long) = delay.coerceAtLeast(1L)

    private fun millis(ticks: Long) = ticks.coerceAtLeast(0L) * MILLIS_PER_TICK

    private companion object {
        const val MILLIS_PER_TICK = 50L
    }
}
