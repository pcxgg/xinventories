package sh.pcx.ashlar.inventories.internal.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.bukkit.entity.Entity
import kotlin.coroutines.CoroutineContext

/**
 * Coroutines on the global thread: the global region on Folia, the main thread elsewhere.
 *
 * Runs in place when already there. When the plugin can no longer schedule tasks (it is being
 * disabled: the scheduler answers [TaskHandle.NONE] or throws), the work runs in place on whatever thread resumed it, so shutdown code waiting on a
 * coroutine is never left hanging.
 */
class GlobalDispatcher(private val scheduler: PlatformScheduler) : CoroutineDispatcher() {

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !scheduler.isGlobalThread()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        val scheduled = try {
            scheduler.runGlobal(block)
        } catch (_: Exception) {
            TaskHandle.NONE
        }
        if (scheduled === TaskHandle.NONE) block.run()
    }

    override fun toString(): String = "xInventories-global"
}

/**
 * Coroutines on the thread that owns [entity] (on Folia, the region the entity is in at the time,
 * so it follows the entity across regions; elsewhere the main thread). Runs in place when already
 * on that thread, so a coroutine started from the entity's own event starts within the event.
 *
 * When the entity is gone (a player who quit), work resumes on the global thread instead: code after
 * a suspension point must check `player.isOnline` before applying anything to the player. When the
 * plugin can no longer schedule tasks (disabling), it runs in place.
 *
 * Two dispatchers for the same entity are equal, so `withContext(dispatcherFor(player))` from
 * a coroutine already on it does not dispatch.
 */
class EntityDispatcher(
    private val scheduler: PlatformScheduler,
    val entity: Entity
) : CoroutineDispatcher() {

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !scheduler.isOwnedByCurrentThread(entity)

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        try {
            scheduler.runForEntity(entity, retired = { onGlobal(block) }, task = block)
        } catch (_: Exception) {
            onGlobal(block)
        }
    }

    private fun onGlobal(block: Runnable) {
        if (scheduler.isGlobalThread()) {
            block.run()
            return
        }
        val scheduled = try {
            scheduler.runGlobal(block)
        } catch (_: Exception) {
            TaskHandle.NONE
        }
        if (scheduled === TaskHandle.NONE) block.run()
    }

    override fun equals(other: Any?): Boolean =
        other is EntityDispatcher && other.scheduler === scheduler && other.entity.uniqueId == entity.uniqueId

    override fun hashCode(): Int = entity.uniqueId.hashCode()

    override fun toString(): String = "xInventories-entity(${entity.name})"
}
