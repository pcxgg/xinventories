package sh.pcx.ashlar.inventories.unit.storage

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import sh.pcx.ashlar.inventories.internal.storage.AuditStorage
import java.io.File
import java.util.UUID

@DisplayName("AuditStorage")
class AuditStorageTest {

    @TempDir
    lateinit var folder: File

    private val player = UUID.randomUUID()

    private fun entry(number: Int) = AuditEntry.system(player, "Alex", AuditAction.INVENTORY_SAVE, "survival", details = "entry $number")

    private fun storage(scope: CoroutineScope): AuditStorage {
        val plugin = mockk<PluginContext>(relaxed = true)
        every { plugin.plugin.dataFolder } returns folder
        every { plugin.scope } returns scope
        return AuditStorage(plugin)
    }

    @Test
    @DisplayName("an entry is there for whoever asks next, and after a restart")
    fun entriesAreReadBackAtOnce(): Unit = runBlocking {
        val first = storage(this)
        first.initialize()
        first.record(entry(1))
        assertEquals(listOf("entry 1"), first.getEntriesForPlayer(player).map { it.details })
        first.record(entry(2))
        first.shutdown()

        val second = storage(this)
        second.initialize()
        assertEquals(2, second.getEntryCount())
        second.shutdown()
    }

    @Test
    @DisplayName("writers and readers at once lose and double nothing")
    fun concurrentUse(): Unit = runBlocking {
        val storage = storage(CoroutineScope(Dispatchers.Default))
        storage.initialize()
        (0 until 8).map { worker ->
            async(Dispatchers.Default) {
                repeat(250) {
                    storage.record(entry(worker * 250 + it))
                    if (it % 50 == 0) storage.getEntriesForPlayer(player)
                }
            }
        }.awaitAll()
        val all = storage.getEntriesForPlayer(player, 5000).map { it.details }
        assertEquals(2000, all.size)
        assertEquals(2000, all.toSet().size)
        storage.shutdown()
    }
}
