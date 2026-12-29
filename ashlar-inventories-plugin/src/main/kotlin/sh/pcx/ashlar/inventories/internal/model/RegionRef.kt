package sh.pcx.ashlar.inventories.internal.model

import java.util.Locale

/**
 * One entry of a group's `regions` list in groups.yml: a WorldGuard region id, optionally limited
 * to one world (`world_name:region_id`). Without a world it matches a region of that id in any
 * world. WorldGuard keeps region ids in lower case, so the id is compared in lower case; world
 * names are compared as written, as everywhere else in groups.yml.
 */
data class RegionRef(val world: String?, val id: String) {

    /** True when one of [regionIds] (the regions at a location in [worldName]) is this region. */
    fun matches(worldName: String, regionIds: Set<String>): Boolean =
        (world == null || world == worldName) && id in regionIds

    override fun toString(): String = if (world == null) id else "$world:$id"

    companion object {
        /** Parses `id` or `world:id`; null for a blank entry or a blank id. */
        fun parse(text: String): RegionRef? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val colon = trimmed.lastIndexOf(':')
            val world = if (colon > 0) trimmed.substring(0, colon).trim() else null
            val id = (if (colon >= 0) trimmed.substring(colon + 1) else trimmed).trim().lowercase(Locale.ROOT)
            if (id.isEmpty()) return null
            return RegionRef(world?.takeIf { it.isNotEmpty() }, id)
        }
    }
}
