package sh.pcx.ashlar.inventories.unit.upgrade

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.upgrade.FolderTakeover
import sh.pcx.ashlar.inventories.internal.upgrade.FolderTakeover.Outcome
import java.io.File
import java.nio.file.Path

/** plugins/xInventories copied into plugins/Ashlar-Inventories, complete or not at all. */
@DisplayName("Taking over the xInventories folder")
class FolderTakeoverTest {

    @TempDir
    lateinit var plugins: Path

    private val old get() = plugins.resolve("xInventories").toFile()
    private val new get() = plugins.resolve("Ashlar-Inventories").toFile()
    private val log = mutableListOf<String>()

    @BeforeEach
    fun oldFolder() {
        write("config.yml", "storage:\n  type: sqlite\n")
        write("groups.yml", "groups: {}\n")
        write("data/players/a.yml", "x: 1\n")
        File(old, "data/inventories.db").writeBytes(ByteArray(300_000) { (it * 31).toByte() })
        write("libraries/driver.jar", "a driver")
    }

    private fun write(name: String, text: String) = File(old, name).run { parentFile.mkdirs(); writeText(text) }

    private fun state(folder: File) = folder.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(folder).invariantSeparatorsPath to (it.lastModified() to it.readBytes().contentHashCode()) }

    private fun run(space: Long = Long.MAX_VALUE) =
        FolderTakeover(new.toPath(), old.toPath(), { log += it }, { space }).run()

    @Test
    fun `everything but the downloaded drivers is copied and the old folder stays as it was`() {
        val before = state(old)
        assertEquals(Outcome.TAKEN_OVER, run())
        assertEquals(before, state(old))
        assertEquals(before.filterKeys { !it.startsWith("libraries") }, state(new) - FolderTakeover.MARKER_DONE)
        assertArrayEquals(File(old, "data/inventories.db").readBytes(), File(new, "data/inventories.db").readBytes())
        assertFalse(File(new, FolderTakeover.MARKER_RUNNING).exists())
    }

    @Test
    fun `it happens once, also when the new folder is changed and the old one goes away`() {
        run()
        File(new, "config.yml").writeText("mine: true\n")
        assertEquals(Outcome.NOTHING_TO_DO, run())
        File(new, "config.yml").delete()
        assertEquals(Outcome.NOTHING_TO_DO, run())
        old.deleteRecursively()
        assertEquals(Outcome.NOTHING_TO_DO, run())
        assertFalse(File(new, "config.yml").exists())
    }

    @Test
    fun `a new folder with settings or data of its own is never written over`() {
        new.mkdirs()
        File(new, "config.yml").writeText("mine: true\n")
        assertEquals(Outcome.NOTHING_TO_DO, run())
        assertEquals(setOf("config.yml"), state(new).keys)
        assertTrue(log.any { "nothing is taken over" in it }, "the console says why: $log")
        File(new, "config.yml").delete()
        File(new, "data").mkdirs()
        assertEquals(Outcome.NOTHING_TO_DO, run())
    }

    @Test
    fun `without an old folder nothing happens`() {
        old.deleteRecursively()
        assertEquals(Outcome.NOTHING_TO_DO, run())
        assertFalse(new.exists())
    }

    @Test
    fun `an interrupted copy is made again from the start`() {
        new.mkdirs()
        File(new, FolderTakeover.MARKER_RUNNING).writeText("")
        File(new, "data").mkdirs()
        File(new, "data/inventories.db").writeText("half")
        assertEquals(Outcome.TAKEN_OVER, run())
        assertArrayEquals(File(old, "data/inventories.db").readBytes(), File(new, "data/inventories.db").readBytes())
    }

    @Test
    fun `an interrupted copy whose original is gone stops the start`() {
        new.mkdirs()
        File(new, FolderTakeover.MARKER_RUNNING).writeText("")
        old.deleteRecursively()
        assertThrows<FolderTakeover.TakeoverException> { run() }
    }

    @Test
    fun `too little space stops the start before a file is written`() {
        val error = assertThrows<FolderTakeover.TakeoverException> { run(space = 1000) }
        assertTrue("make room" in error.message!!, error.message)
        assertEquals(emptyMap<String, Any>(), state(new))
        assertEquals(Outcome.TAKEN_OVER, run(), "the next start with room does it")
    }

    @Test
    fun `a file that cannot be copied stops the start, and the next one starts over`() {
        // A folder where a file must go: it fails for root too, unlike a permission.
        File(new, "groups.yml/in-the-way").run { parentFile.mkdirs(); writeText("") }
        assertThrows<FolderTakeover.TakeoverException> { run() }
        assertTrue(File(new, FolderTakeover.MARKER_RUNNING).exists())
        File(new, "groups.yml").deleteRecursively()
        assertEquals(Outcome.TAKEN_OVER, run())
    }

    @Test
    fun `a comment that names the old folder is not worth a word`() {
        write("config.yml", "  # The drivers are in plugins/xInventories/libraries\ndebug: false\n")
        run()
        assertTrue(log.none { "change that path" in it }, log.toString())
    }

    @Test
    fun `a config that names a file in the old folder is pointed out`() {
        write("config.yml", "storage:\n  sqlite:\n    file: plugins/xInventories/data/x.db\n")
        run()
        assertTrue(log.any { "change that path" in it }, log.toString())
    }
}
