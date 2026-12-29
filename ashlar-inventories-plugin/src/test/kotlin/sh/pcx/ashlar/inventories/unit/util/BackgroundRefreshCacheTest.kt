package sh.pcx.ashlar.inventories.unit.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.util.BackgroundRefreshCache

@DisplayName("BackgroundRefreshCache")
class BackgroundRefreshCacheTest {

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var now = 0L

    @Test
    @DisplayName("the caller gets the last value at once and never waits for the read")
    fun doesNotWait() {
        val gate = CompletableDeferred<Int>()
        var reads = 0
        val cache = BackgroundRefreshCache<String, Int>(scope, 1000, { now }) { reads++; gate.await() }

        assertNull(cache.get("a"), "nothing read yet; the read is still waiting")
        assertNull(cache.get("a"))
        assertEquals(1, reads, "one read in flight at a time")

        gate.complete(7)
        assertEquals(7, cache.get("a"))
    }

    @Test
    @DisplayName("a value is read again only once it is older than the max age")
    fun refreshesWhenStale() {
        var reads = 0
        val cache = BackgroundRefreshCache<String, Int>(scope, 1000, { now }) { ++reads }

        assertEquals(1, cache.get("a"))
        now = 999
        assertEquals(1, cache.get("a"))
        now = 1000
        assertEquals(2, cache.get("a"))
        assertEquals(2, reads)
    }

    @Test
    @DisplayName("a failed read keeps the old value and is retried after the max age")
    fun failedReadKeepsValue() {
        var fail = false
        var reads = 0
        val cache = BackgroundRefreshCache<String, Int>(scope, 1000, { now }) {
            reads++
            if (fail) error("db down") else 5
        }
        assertEquals(5, cache.get("a"))

        fail = true
        now = 1000
        assertEquals(5, cache.get("a"))
        assertEquals(5, cache.get("a"))
        assertEquals(2, reads, "not retried on every get")
    }
}
