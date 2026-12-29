package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.Location
import org.bukkit.Material
import kotlin.math.floor

/**
 * Whether a player can be put at a location without suffocating, falling or burning: two blocks of
 * room that are not solid or harmful, on ground that is solid and not harmful. Reads blocks, so it
 * runs on the thread that owns the location (its region on Folia).
 */
object SafeLocation {

    /** Blocks that hurt to stand in or on. */
    private val HARMFUL: Set<Material> = setOf(
        Material.LAVA, Material.FIRE, Material.SOUL_FIRE, Material.MAGMA_BLOCK, Material.CACTUS,
        Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE,
        Material.POWDER_SNOW, Material.POINTED_DRIPSTONE
    )

    // Feet are read half a block up and the ground just below, so a player standing on a slab or a
    // carpet (y = n + 0.5) is on that block, not inside it.
    private const val FEET_OFFSET = 0.5
    private const val GROUND_OFFSET = 0.01

    fun isSafe(location: Location): Boolean {
        val world = location.world ?: return false
        val feetY = floor(location.y + FEET_OFFSET).toInt()
        val groundY = floor(location.y - GROUND_OFFSET).toInt()
        if (groundY < world.minHeight || feetY + 1 >= world.maxHeight) return false
        val x = location.blockX
        val z = location.blockZ
        val feet = world.getBlockAt(x, feetY, z).type
        val head = world.getBlockAt(x, feetY + 1, z).type
        val ground = world.getBlockAt(x, groundY, z).type
        return room(feet) && room(head) && ground.isSolid && ground !in HARMFUL
    }

    private fun room(type: Material): Boolean = !type.isSolid && type !in HARMFUL
}
