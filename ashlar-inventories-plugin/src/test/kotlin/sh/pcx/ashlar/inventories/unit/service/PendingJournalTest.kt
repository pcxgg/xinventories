package sh.pcx.ashlar.inventories.unit.service

import org.bukkit.GameMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.logging.Logger
import java.util.zip.CRC32

@DisplayName("Pending-writes journal file")
class PendingJournalTest {

    @TempDir
    lateinit var folder: File

    private val file get() = File(folder, PendingJournal.FILE_NAME)

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("PendingJournalTest"), false)
    }

    private fun record(uuid: UUID = UUID.randomUUID(), level: Int = 1, version: Long = 1) =
        PlayerData(uuid, "Player", "survival", GameMode.SURVIVAL).apply { this.level = level; this.version = version }

    private fun fileKey(): Any? = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()

    @Test
    fun `appended records are read back with the saved ones, without rewriting the file`() {
        val journal = PendingJournal(file)
        val first = record()
        journal.save(listOf(first))
        val key = fileKey()

        val second = record()
        val third = record()
        assertTrue(journal.append(second))
        assertTrue(journal.append(third))

        assertEquals(listOf(first.uuid, second.uuid, third.uuid), PendingJournal(file).load().records.map { it.uuid })
        assumeTrue(key != null, "the file system reports no file identity")
        assertEquals(key, fileKey(), "appending kept the same file")
    }

    @Test
    fun `a slot written more than once is read at its highest version`() {
        val journal = PendingJournal(file)
        val uuid = UUID.randomUUID()
        journal.save(listOf(record(uuid, level = 1, version = 10)))
        journal.append(record(uuid, level = 3, version = 30))
        journal.append(record(uuid, level = 2, version = 20))

        val loaded = PendingJournal(file).load()

        assertNull(loaded.damage)
        assertEquals(3, loaded.records.single().level)
    }

    @Test
    fun `nothing is appended to a file this instance did not write`() {
        val journal = PendingJournal(file)
        assertFalse(journal.append(record()), "no file yet")

        PendingJournal(file).save(listOf(record()))
        val size = file.length()
        assertFalse(journal.append(record()), "written by another instance (an earlier run)")
        assertEquals(size, file.length())

        journal.save(listOf(record()))
        journal.load()
        assertFalse(journal.append(record()), "after reading the file it must be written in full first")
    }

    @Test
    fun `an append torn by a crash loses only that record`() {
        val journal = PendingJournal(file)
        val kept = record()
        journal.save(listOf(kept))
        journal.append(record())
        file.writeBytes(file.readBytes().let { it.copyOf(it.size - 7) })

        val loaded = PendingJournal(file).load()

        assertEquals(listOf(kept.uuid), loaded.records.map { it.uuid })
        assertNotNull(loaded.damage)
        assertNotNull(loaded.setAside)
    }

    @Test
    fun `a journal in format 1, written by earlier versions, is still read`() {
        val data = record(level = 42)
        val yaml = YamlConfiguration().also { PlayerDataSerializer.toYaml(data, it) }
        val bytes = yaml.saveToString().toByteArray(Charsets.UTF_8)
        DataOutputStream(file.outputStream()).use { out ->
            out.writeInt(0x58494A4E)
            out.writeInt(1)
            out.writeInt(1)
            out.writeBoolean(false)
            out.writeInt(bytes.size)
            out.writeLong(CRC32().apply { update(bytes) }.value)
            out.write(bytes)
        }

        val loaded = PendingJournal(file).load()

        assertNull(loaded.damage)
        assertEquals(42, loaded.records.single().level)
    }

    @Test
    fun `a full save leaves no temporary file and an empty one deletes the journal`() {
        val journal = PendingJournal(file)
        journal.save(listOf(record(), record()))

        assertEquals(listOf(PendingJournal.FILE_NAME), folder.list()!!.toList())

        journal.save(emptyList())
        assertFalse(file.exists())
        assertFalse(journal.append(record()))
    }
}
