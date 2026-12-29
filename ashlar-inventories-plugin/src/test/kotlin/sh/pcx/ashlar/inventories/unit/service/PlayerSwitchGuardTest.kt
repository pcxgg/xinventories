package sh.pcx.ashlar.inventories.unit.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.service.PlayerSwitchGuard
import java.util.UUID

@DisplayName("PlayerSwitchGuard")
class PlayerSwitchGuardTest {

    private val alice = UUID.fromString("00000000-0000-0000-0000-00000000000a")
    private val bob = UUID.fromString("00000000-0000-0000-0000-00000000000b")

    @Test
    @DisplayName("operations of one player run one at a time, in the order they were started")
    fun ordersPerPlayer(): Unit = runBlocking {
        val guard = PlayerSwitchGuard()
        val log = mutableListOf<String>()
        val firstMayFinish = CompletableDeferred<Unit>()

        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            guard.withLock(alice) {
                log += "first start"
                firstMayFinish.await()
                log += "first end"
            }
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            guard.withLock(alice) { log += "second" }
        }

        assertEquals(listOf("first start"), log, "the second waits for the first")
        assertEquals(2, guard.inFlight(alice))
        firstMayFinish.complete(Unit)
        first.join()
        second.join()

        assertEquals(listOf("first start", "first end", "second"), log)
    }

    @Test
    @DisplayName("a player counts as busy from the call on, before it suspends, until the last operation ends")
    fun busyFromTheCall(): Unit = runBlocking {
        val guard = PlayerSwitchGuard()
        val release = CompletableDeferred<Unit>()
        assertFalse(guard.isBusy(alice))

        val job = launch(start = CoroutineStart.UNDISPATCHED) { guard.withLock(alice) { release.await() } }

        assertTrue(guard.isBusy(alice))
        assertFalse(guard.isBusy(bob), "other players are not affected")
        release.complete(Unit)
        job.join()
        assertFalse(guard.isBusy(alice))
        assertEquals(0, guard.inFlight(alice))
    }

    @Test
    @DisplayName("different players do not wait for each other")
    fun playersIndependent(): Unit = runBlocking {
        val guard = PlayerSwitchGuard()
        val release = CompletableDeferred<Unit>()
        val aliceJob = launch(start = CoroutineStart.UNDISPATCHED) { guard.withLock(alice) { release.await() } }

        var bobRan = false
        guard.withLock(bob) { bobRan = true }

        assertTrue(bobRan)
        release.complete(Unit)
        aliceJob.join()
    }

    @Test
    @DisplayName("a failing operation releases the player")
    fun failureReleases(): Unit = runBlocking {
        val guard = PlayerSwitchGuard()

        assertThrows(IllegalStateException::class.java) {
            runBlocking { guard.withLock(alice) { error("boom") } }
        }

        assertFalse(guard.isBusy(alice))
        assertEquals("next", guard.withLock(alice) { "next" })
    }
}
