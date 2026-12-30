package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.GameMode
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Whose inventory a player carries, kept in the player's own file.
 *
 * The server saves a player's items and their persistent data in one file, in one step, so this
 * mark always belongs to exactly the items beside it: "these are the items of [group]'s [gameMode]
 * slot, and they include everything up to version [version] of its stored record".
 *
 * That settles what a server that was killed leaves behind. Its players' files and the stored
 * records were written at different moments, and loading the record over a newer file handed back
 * items the player had put away (or given away) since it was saved. The mark says which of the two
 * is newer: a stored record above [version] was written after the file and wins, any other is older
 * than what they carry, which is kept (see [decide]).
 *
 * The mark is [open] while the player is played with. A clean quit closes it: the record saved then
 * is the same inventory, and it is loaded at the next join as ever, so an admin's change to the
 * record or a restored database counts. Only when that run of the server ([run], see [RunLog])
 * crashed, and storage never got the quit's save, are the items beside a closed mark kept.
 */
data class HeldMark(
    val open: Boolean,
    val run: String,
    val group: String,
    val gameMode: GameMode,
    val version: Long
) {

    /** What to do with the items the player carries. */
    enum class Carried {
        /** They are newer than the stored record: they are the player's inventory of [group]. */
        KEEP,

        /** The stored record is as new or newer: load it over them. */
        REPLACE
    }

    /**
     * @param storedItems the version of the items in the stored record ([PlayerData.itemsVersion]);
     *   null when there is no record
     * @param runCrashed whether the run that wrote this mark ended without a clean stop
     */
    fun decide(storedItems: Long?, runCrashed: Boolean): Carried = when {
        open -> if (storedItems == null || storedItems <= version) Carried.KEEP else Carried.REPLACE
        runCrashed -> if (storedItems == null || storedItems < version) Carried.KEEP else Carried.REPLACE
        else -> Carried.REPLACE
    }

    /** Whether the stored record has to be read before [decide] can say anything but REPLACE. */
    fun needsRecord(runCrashed: Boolean): Boolean = open || runCrashed

    fun encode(): String = listOf(FORMAT, if (open) OPEN else CLOSED, run, gameMode.name, version, group).joinToString(";")

    companion object {
        /** Never kept per group (ExtraPlayerState leaves the whole namespace alone). */
        const val NAMESPACE = "ashlar-inventories"

        @Suppress("DEPRECATION") // NamespacedKey(String, String): there is no plugin instance here
        val KEY = NamespacedKey(NAMESPACE, "held")

        private const val FORMAT = "1"
        private const val OPEN = "open"
        private const val CLOSED = "closed"
        private const val PARTS = 6

        /** Null for anything this version did not write: it then counts as no mark at all. */
        fun decode(text: String): HeldMark? {
            // The group comes last: it is the only part that could hold a separator.
            val parts = text.split(';', limit = PARTS)
            if (parts.size != PARTS || parts[0] != FORMAT || parts[5].isEmpty()) return null
            val open = when (parts[1]) {
                OPEN -> true
                CLOSED -> false
                else -> return null
            }
            val mode = GameMode.entries.firstOrNull { it.name == parts[3] } ?: return null
            val version = parts[4].toLongOrNull() ?: return null
            return HeldMark(open, parts[2], parts[5], mode, version)
        }

        // The player's thread, all three.

        fun read(player: Player): HeldMark? {
            val text = player.persistentDataContainer.get(KEY, PersistentDataType.STRING) ?: return null
            return decode(text) ?: null.also {
                Logging.warning("The mark in ${player.name}'s player file cannot be read ($text); their stored inventory is loaded")
            }
        }

        fun write(player: Player, mark: HeldMark) {
            player.persistentDataContainer.set(KEY, PersistentDataType.STRING, mark.encode())
        }

        fun clear(player: Player) {
            player.persistentDataContainer.remove(KEY)
        }
    }
}
