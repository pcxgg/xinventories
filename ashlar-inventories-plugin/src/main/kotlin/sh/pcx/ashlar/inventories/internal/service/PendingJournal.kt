package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32

/**
 * The on-disk copy of the saves storage has not taken yet (`pending-writes.bin` in the plugin
 * folder), so they survive a failed final flush or a crash during a storage outage. The file
 * exists only while saves are waiting.
 *
 * Layout (format 2): magic and format version, then records until the end of the file, each its
 * combined-slot flag, the length and CRC-32 of its bytes, and the bytes: the record as YAML, the
 * same layout YAML storage writes. [save] writes the whole file to a temporary file, forces it to
 * disk and moves it into place (then forces the directory where the platform allows). [append]
 * adds one record at the end and forces it to disk, so a save made during an outage does not
 * rewrite the file. A slot can appear more than once; [load] keeps its highest version. Format 1
 * (a record count after the header, written by earlier versions) is still read.
 */
class PendingJournal(val file: File) {

    /**
     * What [load] found.
     *
     * @property records the saves that were read completely, one per slot
     * @property damage why the file (or some records in it) could not be read; null when it was fine
     * @property setAside where a damaged file was moved; it is never deleted
     */
    class Loaded(val records: List<PlayerData>, val damage: String? = null, val setAside: File? = null)

    // True while the file on disk was written by [save] of this instance, so records may be appended.
    private var appendable = false

    /** Writes [records] atomically and durably; an empty list deletes the file. */
    @Synchronized
    fun save(records: List<PlayerData>) {
        if (records.isEmpty()) {
            delete()
            return
        }
        appendable = false
        val dir = file.absoluteFile.parentFile
        dir?.mkdirs()
        val temp = File(dir, "${file.name}.tmp")
        FileChannel.open(
            temp.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING
        ).use { channel ->
            val out = DataOutputStream(BufferedOutputStream(Channels.newOutputStream(channel).unclosable()))
            out.writeInt(MAGIC)
            out.writeInt(FORMAT)
            records.forEach { writeRecord(out, it) }
            out.flush()
            channel.force(true)
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        dir?.let { forceDirectory(it.toPath()) }
        appendable = true
    }

    /**
     * Adds [record] at the end of the file and forces it to disk.
     *
     * @return false, writing nothing, when the file was not written by [save] of this instance
     *   (missing, or left by an earlier run): the caller must [save] everything instead
     */
    @Synchronized
    fun append(record: PlayerData): Boolean {
        if (!appendable || !file.isFile) {
            appendable = false
            return false
        }
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { writeRecord(it, record) }
        }.toByteArray()
        try {
            FileChannel.open(file.toPath(), StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
        } catch (e: IOException) {
            // The end of the file is unknown now; the next save rewrites it.
            appendable = false
            throw e
        }
        return true
    }

    @Synchronized
    fun delete() {
        appendable = false
        Files.deleteIfExists(file.toPath())
    }

    /**
     * Reads the journal. Never throws: a file that cannot be read completely (truncated, from a
     * newer version, not a journal, a record that fails its checksum or cannot be read as player
     * data) is moved aside as `pending-writes.bin.unreadable-<time>` and reported in
     * [Loaded.damage], with the records that could be read.
     */
    @Synchronized
    fun load(): Loaded {
        appendable = false
        if (!file.isFile) return Loaded(emptyList())
        val records = mutableListOf<PlayerData>()
        val problems = mutableListOf<String>()
        try {
            DataInputStream(BufferedInputStream(Files.newInputStream(file.toPath()))).use { input ->
                if (input.readInt() != MAGIC) throw IOException("not an Ashlar Inventories journal")
                val format = input.readInt()
                if (format < 1 || format > FORMAT) throw IOException("journal format $format is newer than this version reads")
                if (format == 1) {
                    val count = input.readInt()
                    if (count < 0) throw IOException("bad record count $count")
                    for (index in 1..count) readRecord(input, index, records, problems)
                    if (input.read() != -1) problems += "data after the last record"
                } else {
                    var index = 0
                    while (true) {
                        input.mark(1)
                        if (input.read() == -1) break
                        input.reset()
                        readRecord(input, ++index, records, problems)
                    }
                }
            }
        } catch (e: EOFException) {
            problems += "the file ends early (truncated)"
        } catch (e: IOException) {
            problems += e.message ?: e.javaClass.simpleName
        }
        val newest = newestPerSlot(records)
        if (problems.isEmpty()) return Loaded(newest)
        return Loaded(newest, problems.joinToString("; "), setAside())
    }

    private fun writeRecord(out: DataOutputStream, data: PlayerData) {
        val yaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(data, yaml)
        val bytes = yaml.saveToString().toByteArray(Charsets.UTF_8)
        out.writeBoolean(data.combined)
        out.writeInt(bytes.size)
        out.writeLong(crc(bytes))
        out.write(bytes)
    }

    private fun readRecord(input: DataInputStream, index: Int, records: MutableList<PlayerData>, problems: MutableList<String>) {
        val combined = input.readBoolean()
        val length = input.readInt()
        if (length < 0 || length > MAX_RECORD_BYTES) throw IOException("record $index has a bad length ($length)")
        val checksum = input.readLong()
        val bytes = ByteArray(length)
        input.readFully(bytes)
        if (crc(bytes) != checksum) {
            problems += "record $index fails its checksum"
            return
        }
        try {
            val yaml = YamlConfiguration().apply { loadFromString(String(bytes, Charsets.UTF_8)) }
            val data = PlayerDataSerializer.fromYamlStrict(yaml)
            if (data.unreadableItems > 0) {
                // Replaying it would save the record without those items.
                problems += "record $index (${data.uuid}, ${data.group}) has ${data.unreadableItems} unreadable item(s)"
                return
            }
            data.combined = combined
            records += data
        } catch (e: Exception) {
            problems += "record $index cannot be read (${e.message})"
        }
    }

    /** One record per slot: the highest version, the later record on a tie. */
    private fun newestPerSlot(records: List<PlayerData>): List<PlayerData> {
        val bySlot = LinkedHashMap<String, PlayerData>()
        records.forEach { data ->
            val key = PlayerDataSerializer.cacheKey(data.uuid, data.group, data.storageGameMode)
            val held = bySlot[key]
            if (held == null || data.version >= held.version) {
                bySlot.remove(key)
                bySlot[key] = data
            }
        }
        return bySlot.values.toList()
    }

    /** Moves the journal aside so it is kept for inspection and never read again. */
    private fun setAside(): File? {
        val aside = File(file.absoluteFile.parentFile, "${file.name}.unreadable-${System.currentTimeMillis()}")
        return try {
            Files.move(file.toPath(), aside.toPath())
            aside
        } catch (e: IOException) {
            null
        }
    }

    private fun crc(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

    /** The stream without its close, so closing a wrapper leaves the channel to its owner. */
    private fun OutputStream.unclosable(): OutputStream = object : java.io.FilterOutputStream(this) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    companion object {
        const val FILE_NAME = "pending-writes.bin"

        private const val MAGIC = 0x58494A4E // "XIJN"
        private const val FORMAT = 2

        /** No player record comes near this; a larger length means the file is damaged. */
        private const val MAX_RECORD_BYTES = 64 * 1024 * 1024

        /**
         * Forces a directory's entries (a file moved into it) to disk. Not every platform can open
         * a directory (Windows cannot); the move itself is then all there is.
         */
        internal fun forceDirectory(dir: Path) {
            try {
                FileChannel.open(dir, StandardOpenOption.READ).use { it.force(true) }
            } catch (e: IOException) {
                // Not supported here.
            } catch (e: UnsupportedOperationException) {
                // Not supported here.
            }
        }
    }
}
