package sh.pcx.ashlar.inventories.internal.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Values that are expensive to read (storage round trips) for callers that must answer at once,
 * such as placeholders resolved on the server thread. [get] returns the last value read (null
 * before the first read finished) and, when it is older than [maxAgeMillis], starts one read in
 * [scope] to replace it. The caller never waits for storage.
 */
class BackgroundRefreshCache<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val maxAgeMillis: Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val load: suspend (K) -> V
) {
    private class Entry<V>(@Volatile var value: V?, @Volatile var loadedAt: Long, @Volatile var loading: Boolean)

    private val entries = ConcurrentHashMap<K, Entry<V>>()

    fun get(key: K): V? {
        val entry = entries.computeIfAbsent(key) { Entry(null, Long.MIN_VALUE, false) }
        val stale = entry.loadedAt == Long.MIN_VALUE || clock() - entry.loadedAt >= maxAgeMillis
        if (stale) refresh(key, entry)
        return entry.value
    }

    private fun refresh(key: K, entry: Entry<V>) {
        synchronized(entry) {
            if (entry.loading) return
            entry.loading = true
        }
        scope.launch {
            try {
                entry.value = load(key)
                entry.loadedAt = clock()
            } catch (e: Exception) {
                Logging.debug { "Background refresh failed for $key: ${e.message}" }
                // Try again on a later get, not on every one.
                entry.loadedAt = clock()
            } finally {
                entry.loading = false
            }
        }
    }

    fun invalidateAll() = entries.clear()
}
