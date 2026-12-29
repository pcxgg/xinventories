package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.service.DistributedLockManager
import sh.pcx.ashlar.inventories.internal.sync.RedisClient
import java.util.UUID

/**
 * A lock refresh that gets no answer because Redis is away keeps the lock: nobody can have taken
 * it. It used to be counted as taken by another server (a false SEVERE "saves from both servers
 * may now overwrite each other") and forgotten, so after the outage the server no longer held the
 * lock of a player still on it.
 */
@DisplayName("Lock refresh during a Redis outage")
class LockRefreshOutageTest {

    private val player = UUID(0x10C4, 1)

    @Test
    fun `a refresh without an answer keeps the lock, one that finds another holder gives it up`() {
        var reachable = true
        var holder: String? = null
        val client = mockk<RedisClient>(relaxed = true) {
            every { isReachable } answers { reachable }
            every { setNx(any(), any(), any()) } answers { reachable && holder == null }
            every { expire(any(), any()) } answers { reachable && holder == "lobby" }
        }
        every { client.get(any()) } answers { holder?.let { """{"serverId":"$it","timestamp":1,"playerUuid":"$player"}""" } }
        val locks = DistributedLockManager(client, "lobby", 10)
        assertTrue(locks.acquireLock(player))
        holder = "lobby"

        reachable = false
        holder = null // what a failed GET looks like
        assertEquals(emptyList<UUID>(), locks.refreshAllLocks(), "kept while Redis is away")

        reachable = true // back, and empty: the refresh takes it again
        assertEquals(emptyList<UUID>(), locks.refreshAllLocks())

        holder = "survival"
        assertEquals(listOf(player), locks.refreshAllLocks(), "taken by another server: reported")
    }
}
