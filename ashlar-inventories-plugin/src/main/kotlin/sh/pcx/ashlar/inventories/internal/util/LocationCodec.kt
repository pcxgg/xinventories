package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.Location
import org.bukkit.Server

/**
 * A location as a plain map (world name, coordinates, rotation), for PlayerData.extra. The world is
 * kept by name, so a record still reads when that world is not loaded; [decode] then gives null.
 */
object LocationCodec {

    fun encode(location: Location): Map<String, Any>? {
        val world = location.world ?: return null
        return linkedMapOf(
            "world" to world.name,
            "x" to location.x,
            "y" to location.y,
            "z" to location.z,
            "yaw" to location.yaw.toDouble(),
            "pitch" to location.pitch.toDouble()
        )
    }

    /** The world name a stored location names, loaded or not. */
    fun worldName(stored: Any?): String? = (stored as? Map<*, *>)?.get("world")?.toString()

    /** The stored location, or null when it is malformed or its world is not loaded. */
    fun decode(stored: Any?, server: Server): Location? {
        val map = stored as? Map<*, *> ?: return null
        val world = server.getWorld(worldName(map) ?: return null) ?: return null
        fun number(key: String): Double? = (map[key] as? Number)?.toDouble()
        return Location(
            world,
            number("x") ?: return null,
            number("y") ?: return null,
            number("z") ?: return null,
            (number("yaw") ?: 0.0).toFloat(),
            (number("pitch") ?: 0.0).toFloat()
        )
    }
}
