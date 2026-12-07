package sh.pcx.xinventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.util.PlayerDataSerializer
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32

/**
 * The on-disk copy of the saves storage has not taken yet (`pending-writes.bin` in the plugin
 * folder), so they survive a failed final flush or a crash during a storage outage. The file
 * exists only while saves are waiting.
 *
 * Layout: magic, format version, record count, then per record its combined-slot flag, the
 * length and CRC-32 of its bytes, and the bytes: the record as YAML, the same layout YAML storage
 * writes. The file is written to a temporary file and moved into place.
 */
class PendingJournal(val file: File) {

    /**
     * What [load] found.
     *
     * @property records the saves that were read completely
     * @property damage why the file (or some records in it) could not be read; null when it was fine
     * @property setAside where a damaged file was moved; it is never deleted
     */
    class Loaded(val records: List<PlayerData>, val damage: String? = null, val setAside: File? = null)

    /** Writes [records] atomically; an empty list deletes the file. */
    @Synchronized
    fun save(records: List<PlayerData>) {
        if (records.isEmpty()) {
            delete()
            return
        }
        file.absoluteFile.parentFile?.mkdirs()
        val temp = File(file.absoluteFile.parentFile, "${file.name}.tmp")
        DataOutputStream(BufferedOutputStream(Files.newOutputStream(temp.toPath()))).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(FORMAT)
            out.writeInt(records.size)
            for (data in records) {
                val yaml = YamlConfiguration()
                PlayerDataSerializer.toYaml(data, yaml)
                val bytes = yaml.saveToString().toByteArray(Charsets.UTF_8)
                out.writeBoolean(data.combined)
                out.writeInt(bytes.size)
                out.writeLong(crc(bytes))
                out.write(bytes)
            }
        }
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Synchronized
    fun delete() {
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
        if (!file.isFile) return Loaded(emptyList())
        val records = mutableListOf<PlayerData>()
        val problems = mutableListOf<String>()
        try {
            DataInputStream(BufferedInputStream(Files.newInputStream(file.toPath()))).use { input ->
                if (input.readInt() != MAGIC) throw IOException("not an xInventories journal")
                val format = input.readInt()
                if (format < 1 || format > FORMAT) throw IOException("journal format $format is newer than this version reads")
                val count = input.readInt()
                if (count < 0) throw IOException("bad record count $count")
                for (index in 1..count) {
                    val combined = input.readBoolean()
                    val length = input.readInt()
                    if (length < 0 || length > MAX_RECORD_BYTES) throw IOException("record $index has a bad length ($length)")
                    val checksum = input.readLong()
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    if (crc(bytes) != checksum) {
                        problems += "record $index fails its checksum"
                        continue
                    }
                    try {
                        val yaml = YamlConfiguration().apply { loadFromString(String(bytes, Charsets.UTF_8)) }
                        val data = PlayerDataSerializer.fromYamlStrict(yaml)
                        if (data.unreadableItems > 0) {
                            // Replaying it would save the record without those items.
                            problems += "record $index (${data.uuid}, ${data.group}) has ${data.unreadableItems} unreadable item(s)"
                            continue
                        }
                        data.combined = combined
                        records += data
                    } catch (e: Exception) {
                        problems += "record $index cannot be read (${e.message})"
                    }
                }
                if (input.read() != -1) problems += "data after the last record"
            }
        } catch (e: EOFException) {
            problems += "the file ends early (truncated)"
        } catch (e: IOException) {
            problems += e.message ?: e.javaClass.simpleName
        }
        if (problems.isEmpty()) return Loaded(records)
        return Loaded(records, problems.joinToString("; "), setAside())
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

    companion object {
        const val FILE_NAME = "pending-writes.bin"

        private const val MAGIC = 0x58494A4E // "XIJN"
        private const val FORMAT = 1

        /** No player record comes near this; a larger length means the file is damaged. */
        private const val MAX_RECORD_BYTES = 64 * 1024 * 1024
    }
}
