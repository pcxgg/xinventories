package sh.pcx.ashlar.inventories.internal.hook

import org.bukkit.Location
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.integrations.regions.Regions

/**
 * Which protection regions a location is in, for groups bound to regions (groups.yml `regions`).
 * WorldGuard is optional: without it this is [NONE], region groups never match and everything else
 * works as before. Call [regionsAt] on the thread that owns the location (the player's thread).
 */
fun interface RegionProvider {

    /** Ids (lower case) of the regions at [location]; empty outside every region. */
    fun regionsAt(location: Location): Set<String>

    companion object {
        /** No region plugin: no location is in a region. */
        val NONE = RegionProvider { emptySet() }

        /**
         * WorldGuard's regions, through Mortar, when WorldGuard is enabled; [NONE] otherwise. A
         * WorldGuard Mortar cannot use is reported and treated as absent.
         */
        fun detect(regions: Regions = Regions.find { Logging.warning(it) }): RegionProvider {
            if (!regions.available()) return NONE
            Logging.info("WorldGuard found: groups can be bound to regions")
            return RegionProvider { location ->
                if (location.world == null) emptySet() else regions.at(location).mapTo(HashSet()) { it.id() }
            }
        }
    }
}
