package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.GameMode
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.InventorySerializer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Players who joined while storage could not be reached, and what they arrived with.
 *
 * Such a player is not loaded: they keep what they carry (the server's own copy of their
 * inventory), and nothing is saved for them. Once storage is back, the record of the group they
 * arrived in is read. If it is still what they arrived with, what they carry now is that
 * inventory, with whatever they did since: it is kept and saved. If it changed meanwhile (another
 * server or an admin saved it), the stored record wins, as it would have on a normal join.
 * Loading it over them unchecked would hand back items they had put away during the outage
 * (duplication) and take the ones they had picked up (loss).
 *
 * A player who leaves before storage is back is checked the same way at their next join, also
 * after a restart: the arrivals are kept in [file] (`outage-arrivals.yml`) until they are settled.
 * The first arrival is kept when a player joins again during the same outage.
 *
 * A loaded player who leaves during an outage is recorded too (a [Departure]): they take away the
 * inventory of the group they held, which is not the group of the world they left from when their
 * switch was held. At their next join what they carry is that group's inventory, wherever they
 * arrive: it is checked against that group's record (during an outage), or not carried into
 * another group (once storage is back), so one inventory never ends up saved in two groups.
 */
class OutageArrivals(private val file: File?) {

    /**
     * [player] arrived in [group]'s [gameMode] slot (null: the group's combined slot) carrying an
     * inventory with [fingerprint] (see [fingerprint]), at [since] (epoch millis).
     */
    data class Arrival(val group: String, val gameMode: GameMode?, val fingerprint: String, val since: Long)

    /**
     * [player] left during an outage carrying the inventory of [group]'s [gameMode] slot (null: the
     * combined slot), saved there (pending until storage took it), at [since] (epoch millis).
     */
    data class Departure(val group: String, val gameMode: GameMode?, val since: Long)

    private val arrivals = ConcurrentHashMap<UUID, Arrival>()
    private val departures = ConcurrentHashMap<UUID, Departure>()
    private val fileLock = Any()

    /** Reads [file]; a file that cannot be read is reported and left in place. */
    fun load() {
        val source = file ?: return
        if (!source.exists()) return
        try {
            val yaml = YamlConfiguration()
            yaml.load(source)
            yaml.getConfigurationSection(DEPARTURES)?.let { section ->
                for (key in section.getKeys(false)) {
                    val entry = section.getConfigurationSection(key) ?: continue
                    val uuid = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                    val group = entry.getString("group") ?: continue
                    departures[uuid] = Departure(group, gameModeOf(entry.getString("gamemode")), entry.getLong("since"))
                }
            }
            for (key in yaml.getKeys(false)) {
                if (key == DEPARTURES) continue
                val section = yaml.getConfigurationSection(key) ?: continue
                val uuid = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                val group = section.getString("group") ?: continue
                val fingerprint = section.getString("fingerprint") ?: continue
                val gameMode = gameModeOf(section.getString("gamemode"))
                arrivals[uuid] = Arrival(group, gameMode, fingerprint, section.getLong("since"))
            }
            if (arrivals.isNotEmpty()) {
                Logging.info(
                    "${arrivals.size} player(s) joined during an earlier storage outage and have not been checked " +
                        "against their stored inventory yet; that happens at their next join (${source.name})"
                )
            }
        } catch (e: Exception) {
            Logging.severe(
                "${source.name} could not be read (${e.message}). Players who joined during an earlier storage " +
                    "outage are loaded as usual at their next join."
            )
        }
    }

    private fun gameModeOf(name: String?): GameMode? = name?.let { GameMode.values().firstOrNull { it.name == name } }

    operator fun get(uuid: UUID): Arrival? = arrivals[uuid]

    /** The group whose inventory [uuid] took away when they left during an outage, if they did. */
    fun departure(uuid: UUID): Departure? = departures[uuid]

    /** Records that [uuid] left during an outage with [departure]'s inventory (replacing an older one). */
    fun recordDeparture(uuid: UUID, departure: Departure) {
        departures[uuid] = departure
    }

    /** Forgets [uuid]'s departure. @return whether there was one */
    fun removeDeparture(uuid: UUID): Boolean = departures.remove(uuid) != null

    /** Records [arrival] unless [uuid] already has one. @return whether it was recorded */
    fun recordIfAbsent(uuid: UUID, arrival: Arrival): Boolean = arrivals.putIfAbsent(uuid, arrival) == null

    /** Forgets [uuid]'s arrival. @return whether there was one */
    fun remove(uuid: UUID): Boolean = arrivals.remove(uuid) != null

    /** How many arrivals are waiting to be checked. */
    val size: Int
        get() = arrivals.size

    /** How many departures are waiting for the player's next join. */
    val departureCount: Int
        get() = departures.size

    /**
     * Writes [file] (a temporary file moved into place), or deletes it when nothing is waiting.
     * Does file I/O: call it off the server thread.
     */
    fun persist() {
        val target = file ?: return
        synchronized(fileLock) {
            try {
                if (arrivals.isEmpty() && departures.isEmpty()) {
                    Files.deleteIfExists(target.toPath())
                    return
                }
                val yaml = YamlConfiguration()
                arrivals.forEach { (uuid, arrival) ->
                    val section = yaml.createSection(uuid.toString())
                    section.set("group", arrival.group)
                    section.set("gamemode", arrival.gameMode?.name)
                    section.set("fingerprint", arrival.fingerprint)
                    section.set("since", arrival.since)
                }
                departures.forEach { (uuid, departure) ->
                    val section = yaml.createSection("$DEPARTURES.$uuid")
                    section.set("group", departure.group)
                    section.set("gamemode", departure.gameMode?.name)
                    section.set("since", departure.since)
                }
                target.parentFile?.mkdirs()
                val temp = File(target.parentFile, "${target.name}.tmp")
                yaml.save(temp)
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: Exception) {
                Logging.error("Could not write ${target.name}; the arrivals of this outage are only in memory", e)
            }
        }
    }

    companion object {
        const val FILE_NAME = "outage-arrivals.yml"

        /** The section of [FILE_NAME] that holds the departures (the arrivals are keyed by UUID). */
        private const val DEPARTURES = "departures"

        /**
         * A fingerprint of the items in [data] (inventory, armor, off hand, ender chest): equal
         * for equal items in equal slots. Items that cannot be serialized count by type and amount.
         */
        fun fingerprint(data: PlayerData): String {
            val digest = MessageDigest.getInstance("SHA-256")
            fun section(name: String, items: Map<Int, ItemStack>) {
                items.entries
                    .filter { !it.value.type.isAir && it.value.amount > 0 }
                    .sortedBy { it.key }
                    .forEach { (slot, item) ->
                        val encoded = InventorySerializer.serializeItemStack(item).ifEmpty { "${item.type}x${item.amount}" }
                        digest.update("$name:$slot=$encoded;".toByteArray())
                    }
            }
            section("main", data.mainInventory)
            section("armor", data.armorInventory)
            section("offhand", listOfNotNull(data.offhand).associateBy { 0 })
            section("ender", data.enderChest)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
