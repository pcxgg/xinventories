package sh.pcx.ashlar.inventories.internal.hook

import org.bukkit.Location
import org.bukkit.plugin.PluginManager
import sh.pcx.ashlar.inventories.internal.util.Logging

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
         * WorldGuard's regions when WorldGuard is installed and enabled, [NONE] otherwise. A
         * WorldGuard whose API does not match is reported once and treated as absent.
         */
        fun detect(plugins: PluginManager): RegionProvider {
            val worldGuard = plugins.getPlugin("WorldGuard")
            if (worldGuard == null || !worldGuard.isEnabled) return NONE
            return try {
                WorldGuardRegionProvider().also {
                    Logging.info("WorldGuard found: groups can be bound to regions")
                }
            } catch (e: LinkageError) {
                Logging.warning("WorldGuard ${worldGuard.description.version} is not supported (${e.message}); region groups are off")
                NONE
            } catch (e: RuntimeException) {
                Logging.warning("Could not hook into WorldGuard (${e.message}); region groups are off")
                NONE
            }
        }
    }
}
