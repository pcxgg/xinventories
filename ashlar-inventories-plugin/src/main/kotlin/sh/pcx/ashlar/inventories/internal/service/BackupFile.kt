package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The text of a backup: a `backup-info` head, then each player's records.
 *
 * ```
 * players:
 *   <uuid>:
 *     <group>_<slot>:
 *       <the record, as YAML storage writes it>
 * ```
 *
 * Up to 1.3.1 a record held a snapshot only: items, health, food, experience and effects, with
 * defaults for everything else. `records: full` in the head says that all of it is there.
 *
 * Reading is strict. A backup that is cut short, or holds one record or item that cannot be read,
 * is refused as a whole: a restore must not put half an inventory over a player.
 */
internal object BackupFile {

    const val FULL_RECORDS = "full"

    private const val RECORD_INDENT = "      "
    private val PLAYER_LINE = Regex("""^ {2}([0-9a-fA-F-]{36}):\s*$""")
    private val RECORD_LINE = Regex("""^ {4}(\S.*):\s*$""")
    private val HEAD_LINE = Regex("""^ {2}([a-z-]+): (.+)$""")

    class Unreadable(message: String, cause: Throwable? = null) : IOException(message, cause)

    /** @property full whether the records hold everything a stored record does */
    class Content(val full: Boolean, val players: Map<UUID, List<PlayerData>>)

    fun writeRecord(out: Appendable, key: String, data: PlayerData) {
        val yaml = YamlConfiguration()
        PlayerDataSerializer.toYaml(data, yaml)
        out.append("    ").append(key).append(":\n")
        yaml.saveToString().trimEnd('\n').lineSequence().forEach { out.append(RECORD_INDENT).append(it).append('\n') }
    }

    /** Writes [text] beside [file] first, so a backup that could not be written whole never looks like one. */
    fun write(file: File, text: String) {
        val part = File(file.parentFile, "${file.name}.part")
        try {
            val out = if (file.extension == "gz") GZIPOutputStream(part.outputStream()) else part.outputStream()
            out.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
            if (!part.renameTo(file)) throw IOException("could not name the finished backup ${file.name}")
        } finally {
            part.delete()
        }
    }

    fun open(file: File) = file.inputStream().let { if (file.extension == "gz") GZIPInputStream(it) else it }
        .bufferedReader(Charsets.UTF_8)

    /** @throws IOException when any of it cannot be read (see above) */
    fun read(file: File): Content {
        val lines = open(file).use { it.readLines() }
        val start = lines.indexOf("players:")
        if (start < 0) throw Unreadable("${file.name} is not a backup: it has no 'players:' section")
        val head = lines.take(start).mapNotNull { HEAD_LINE.find(it) }.associate { it.groupValues[1] to it.groupValues[2].trim() }

        val players = LinkedHashMap<UUID, MutableList<PlayerData>>()
        var uuid: UUID? = null
        var at = start + 1
        while (at < lines.size) {
            val line = lines[at++]
            val player = PLAYER_LINE.find(line)
            val record = RECORD_LINE.find(line)
            when {
                line.isBlank() || line.startsWith("#") -> Unit
                player != null -> {
                    uuid = UUID.fromString(player.groupValues[1])
                    if (players.put(uuid, mutableListOf()) != null) throw Unreadable("$uuid is in the backup twice")
                }
                record != null -> {
                    val owner = uuid ?: throw Unreadable("line $at: a record of no player")
                    val from = at
                    while (at < lines.size && (lines[at].isBlank() || lines[at].startsWith(RECORD_INDENT))) at++
                    val text = lines.subList(from, at).joinToString("\n") { it.removePrefix(RECORD_INDENT) }
                    players.getValue(owner) += record(owner, record.groupValues[1], text)
                }
                else -> throw Unreadable("line $at is not part of a backup")
            }
        }
        players.forEach { (id, records) -> if (records.isEmpty()) throw Unreadable("the backup ends before $id's records") }
        // Since 1.3.1 the head says how many players follow: a file that was cut short has fewer.
        head["player-count"]?.toIntOrNull()?.let { count ->
            if (count != players.size) throw Unreadable("the backup says it holds $count players and has ${players.size}")
        }
        head["record-count"]?.toIntOrNull()?.let { count ->
            val found = players.values.sumOf { it.size }
            if (count != found) throw Unreadable("the backup says it holds $count records and has $found")
        }
        return Content(head["records"] == FULL_RECORDS, players)
    }

    private fun record(owner: UUID, key: String, text: String): PlayerData {
        val data = try {
            PlayerDataSerializer.fromYamlStrict(YamlConfiguration().apply { loadFromString(text) })
        } catch (e: Exception) {
            throw Unreadable("$owner's record '$key' cannot be read: ${e.message}", e)
        }
        if (data.uuid != owner) throw Unreadable("$owner's record '$key' belongs to ${data.uuid}")
        if (data.unreadableItems > 0) throw Unreadable("${data.unreadableItems} item(s) of $owner's record '$key' cannot be read")
        data.combined = key.endsWith("_${PlayerDataSerializer.COMBINED_SLOT}")
        if (PlayerDataSerializer.slotKey(data) != key) {
            throw Unreadable("$owner's record '$key' says it is '${PlayerDataSerializer.slotKey(data)}'")
        }
        return data
    }
}
