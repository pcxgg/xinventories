package sh.pcx.ashlar.inventories.internal.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext

/**
 * Custom coroutine dispatcher for async storage operations.
 */
class AsyncStorageDispatcher(poolSize: Int) : CoroutineDispatcher() {
    private val executor = Executors.newFixedThreadPool(poolSize) { runnable ->
        Thread(runnable, "xInventories-Storage").apply {
            isDaemon = true
        }
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        executor.execute(block)
    }

    fun shutdown() {
        executor.shutdown()
    }
}
