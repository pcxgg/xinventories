package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * Who decides which worlds belong together: groups.yml, or Ashlar Worlds once it has said so. What it
 * said last is kept in `data/world-groups.yml`. When it is gone (removed, disabled, or not started
 * yet), nobody may guess: every player keeps the inventory they hold until it is back or an admin
 * says which groups count now (`/ashinv group confirm`). Reads are for any thread, changes for the
 * global one.
 */
class WorldMembership(private val file: File?) {

    enum class State {
        /** groups.yml decides. */
        OWN,

        /** Ashlar Worlds decides. */
        FOLLOWING,

        /** Ashlar Worlds decided last and is not there: nobody's inventory is switched. */
        HOLDING
    }

    /**
     * @property worlds world (lower case) to group; empty text: in no group
     * @property owns the behaviours Ashlar Worlds runs itself, which this plugin leaves alone
     */
    private data class Now(val state: State, val worlds: Map<String, String> = emptyMap(), val owns: Set<String> = emptySet())

    @Volatile
    private var now = Now(State.OWN)

    val state: State get() = now.state
    val owns: Set<String> get() = now.owns

    /** World (lower case) to group as Ashlar Worlds said last; empty while groups.yml decides. */
    val worlds: Map<String, String> get() = now.worlds

    /** The groups Ashlar Worlds named. */
    val groups: Set<String> get() = now.worlds.values.filterTo(sortedSetOf()) { it.isNotEmpty() }

    /** What was said last, from the file: held until Ashlar Worlds says it again. */
    fun load() {
        val file = file?.takeIf { it.isFile } ?: return
        val yaml = YamlConfiguration()
        try {
            yaml.load(file)
        } catch (e: Exception) {
            // It exists only when Ashlar Worlds decided: held rather than guessed.
            Logging.warning("$file cannot be read (${e.message}): inventories are held as if Ashlar Worlds were missing")
            now = Now(State.HOLDING)
            return
        }
        if (yaml.getString("editor") != EDITOR) return
        val worlds = yaml.getMapList("worlds").mapNotNull { entry ->
            (entry["world"] as? String)?.let { it to (entry["group"] as? String).orEmpty() }
        }.toMap()
        now = Now(State.HOLDING, worlds, yaml.getStringList("owns").toSet())
    }

    /**
     * The group Ashlar Worlds put [world] in, empty for none; null when it did not say, or groups.yml
     * decides. While held, what it said last.
     */
    fun groupOf(world: String): String? = now.worlds[world.lowercase(Locale.ROOT)]

    /** Whether nobody can say now which group [world] is in: whoever is there keeps what they hold. */
    fun undecided(world: String): Boolean = now.let {
        it.state == State.HOLDING || it.state == State.FOLLOWING && world.lowercase(Locale.ROOT) !in it.worlds
    }

    /**
     * Ashlar Worlds decides: [said] is its answer for each loaded world, null where it gave none (what
     * it said before stays). [owns] empty keeps what was known, as no answer reads the same. True when
     * anything changed.
     */
    fun follow(said: Map<String, String?>, owns: Set<String>): Boolean {
        val before = now
        val worlds = before.worlds + said.entries.mapNotNull { (world, group) -> group?.let { world.lowercase(Locale.ROOT) to it } }
        val after = Now(State.FOLLOWING, worlds, owns.ifEmpty { before.owns })
        now = after
        if (after.worlds != before.worlds || after.owns != before.owns || before.state == State.OWN) save(after)
        return after != before
    }

    /** Ashlar Worlds no longer decides. True when that is news. */
    fun lost(): Boolean {
        if (now.state != State.FOLLOWING) return false
        now = now.copy(state = State.HOLDING)
        return true
    }

    /** An admin said that groups.yml decides from now on; what Ashlar Worlds ran itself is this plugin's again. */
    fun confirmed() {
        now = Now(State.OWN)
        val file = file ?: return
        try {
            Files.deleteIfExists(file.toPath())
        } catch (e: IOException) {
            Logging.warning("$file could not be deleted (${e.message}): after a restart the inventories are held again")
        }
    }

    private fun save(what: Now) {
        val file = file ?: return
        val yaml = YamlConfiguration()
        yaml.options().setHeader(listOf(
            "The world groups Ashlar Worlds set last. Not to be edited: change them in Ashlar Worlds,",
            "or use /ashinv group confirm when it is gone for good."
        ))
        yaml.set("editor", EDITOR)
        yaml.set("owns", what.owns.sorted())
        yaml.set("worlds", what.worlds.toSortedMap().map { (world, group) -> mapOf("world" to world, "group" to group) })
        try {
            file.parentFile?.mkdirs()
            val temp = file.resolveSibling(".${file.name}.tmp").toPath()
            Files.write(temp, yaml.saveToString().toByteArray(StandardCharsets.UTF_8))
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            Logging.error("$file could not be written: without Ashlar Worlds at the next start, groups.yml would decide at once", e)
        }
    }

    companion object {
        /** Ashlar Worlds' plugin id. */
        const val EDITOR = "ashworlds"
        const val FILE_NAME = "world-groups.yml"

        // What Ashlar Worlds may run itself, as it names it.
        const val GAME_MODE = "gamemode"
        const val FLIGHT = "flight"
        const val RESPAWN = "respawn"
    }
}
