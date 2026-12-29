package sh.pcx.ashlar.inventories.unit.service

import org.bukkit.GameMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.HeldMark
import sh.pcx.ashlar.inventories.internal.service.HeldMark.Carried
import sh.pcx.ashlar.inventories.internal.service.RunLog
import java.io.File
import java.nio.file.Path
import java.util.UUID

@DisplayName("Whose inventory a player file holds, and which is newer")
class HeldMarkTest {

    private fun mark(open: Boolean, version: Long = 100) = HeldMark(open, "run-1", "survival", GameMode.SURVIVAL, version)

    @Test
    fun `an open mark keeps what the player carries unless the record is newer`() {
        for (crashed in listOf(true, false)) {
            assertEquals(Carried.KEEP, mark(true).decide(99, crashed), "an older record")
            assertEquals(Carried.KEEP, mark(true).decide(100, crashed), "the record it includes")
            assertEquals(Carried.KEEP, mark(true).decide(null, crashed), "never stored")
            assertEquals(Carried.REPLACE, mark(true).decide(101, crashed), "saved after the player file")
        }
    }

    @Test
    fun `after a clean stop the record wins, whatever its version`() {
        for (stored in listOf(1L, 99L, 100L, 101L, null)) {
            assertEquals(Carried.REPLACE, mark(false).decide(stored, runCrashed = false), "record $stored")
        }
    }

    @Test
    fun `a quit whose save was lost in a crash keeps what they left with`() {
        assertEquals(Carried.KEEP, mark(false).decide(99, runCrashed = true))
        assertEquals(Carried.KEEP, mark(false).decide(null, runCrashed = true))
        assertEquals(Carried.REPLACE, mark(false).decide(100, runCrashed = true))
        assertEquals(Carried.REPLACE, mark(false).decide(101, runCrashed = true))
    }

    @Test
    fun `the text form keeps every part, also of a group name with a separator`() {
        for (group in listOf("survival", "a;b;c", "with space")) {
            val mark = HeldMark(true, "0f3a", group, GameMode.CREATIVE, 1_790_000_000_123)
            assertEquals(mark, HeldMark.decode(mark.encode()))
        }
    }

    @Test
    fun `anything else is no mark`() {
        val bad = listOf(
            "", "1", "2;open;r;SURVIVAL;1;g", "1;ajar;r;SURVIVAL;1;g", "1;open;r;FLYING;1;g", "1;open;r;SURVIVAL;x;g",
            "1;open;r;SURVIVAL;1;", "1;open;r;SURVIVAL;1"
        )
        bad.forEach { assertNull(HeldMark.decode(it), it) }
    }

    @Test
    fun `a balance saved alone does not make the items look newer`() {
        val data = PlayerData(UUID.randomUUID(), "Alex", "survival", GameMode.SURVIVAL)
        data.version = 50
        assertEquals(50, data.itemsVersion)
        data.version = 60
        data.extra[PlayerData.ITEMS_NOTE] = mapOf("items" to 50, "record" to 60L)
        assertEquals(50, data.itemsVersion)
        // A 1.3 server saved the whole record again and wrote the note back as it found it.
        data.version = 70
        assertEquals(70, data.itemsVersion)
    }

    @Test
    fun `a run without a clean stop is known as crashed from then on`(@TempDir folder: Path) {
        val file = File(folder.toFile(), RunLog.FILE_NAME)
        val first = RunLog(file)
        assertFalse(first.begin(), "there was no run before")
        val second = RunLog(file)
        assertTrue(second.begin(), "the first never finished")
        assertTrue(second.hasCrashed(first.id))
        assertFalse(second.hasCrashed(second.id))
        second.finish()
        val third = RunLog(file)
        assertFalse(third.begin())
        assertTrue(third.hasCrashed(first.id), "still known")
        assertFalse(third.hasCrashed(second.id))
    }

    @Test
    fun `an unreadable run file counts as a clean stop`(@TempDir folder: Path) {
        val file = File(folder.toFile(), RunLog.FILE_NAME)
        file.writeText("run: [broken")
        val log = RunLog(file)
        assertFalse(log.begin())
        assertFalse(log.hasCrashed("broken"))
        assertTrue(file.readText().contains(log.id))
    }
}
