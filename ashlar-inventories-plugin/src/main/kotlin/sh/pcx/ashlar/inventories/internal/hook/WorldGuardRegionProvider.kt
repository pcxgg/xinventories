package sh.pcx.ashlar.inventories.internal.hook

import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldguard.WorldGuard
import org.bukkit.Location

/**
 * WorldGuard's regions. Loaded only by [RegionProvider.detect] once WorldGuard is known to be
 * installed, so the plugin still loads without it. A region query reads WorldGuard's region index,
 * not the world; it runs on the thread that owns the location (see [RegionProvider]).
 */
internal class WorldGuardRegionProvider : RegionProvider {

    private val container = WorldGuard.getInstance().platform.regionContainer

    override fun regionsAt(location: Location): Set<String> {
        if (location.world == null) return emptySet()
        val regions = container.createQuery().getApplicableRegions(BukkitAdapter.adapt(location)).regions
        if (regions.isEmpty()) return emptySet()
        return regions.mapTo(HashSet(regions.size)) { it.id }
    }
}
