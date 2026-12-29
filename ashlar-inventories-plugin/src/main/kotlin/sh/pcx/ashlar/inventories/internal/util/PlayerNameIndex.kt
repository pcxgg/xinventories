package sh.pcx.ashlar.inventories.internal.util

import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The plugin's own index of player names, in memory, so a name can be turned into a UUID on any
 * thread without touching the disk or the network.
 *
 * It is filled from the player names stored with Ashlar Inventories' records when storage starts (read
 * in the background), from every save, and from every join. The records are where it is kept: a
 * player's name is stored with each of their saves. A name used by several players maps to the one
 * seen most recently.
 */
object PlayerNameIndex {

    private class Entry(val uuid: UUID, val name: String, val seenAt: Long)

    private val byName = ConcurrentHashMap<String, Entry>()

    /** Notes that [uuid] had [name] at [seenAt] (epoch milliseconds). Blank names are ignored. */
    fun record(uuid: UUID, name: String?, seenAt: Long = System.currentTimeMillis()) {
        if (name.isNullOrBlank()) return
        byName.merge(key(name), Entry(uuid, name.trim(), seenAt)) { held, new -> if (new.seenAt >= held.seenAt) new else held }
    }

    /** The UUID last seen with [name] (any case); null when it is not known. */
    fun find(name: String): UUID? = if (name.isBlank()) null else byName[key(name)]?.uuid

    /**
     * [name] as it was spelled when recorded (any case in, the stored case out); null when it is not
     * known. Lets a caller show the name without asking Spigot for an offline player's name, which
     * reads that player's file.
     */
    fun spelling(name: String): String? = if (name.isBlank()) null else byName[key(name)]?.name

    /** How many names are known. */
    val size: Int
        get() = byName.size

    /** Forgets every name (plugin shutdown, tests). */
    fun clear() = byName.clear()

    private fun key(name: String) = name.trim().lowercase(Locale.ROOT)
}
