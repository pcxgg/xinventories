package sh.pcx.ashlar.inventories.unit.util

import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.internal.util.SafeLocation

@DisplayName("SafeLocation")
class SafeLocationTest {

    private lateinit var world: World

    @BeforeEach
    fun setUp() {
        world = MockBukkit.mock().addSimpleWorld("safe")
        // A clear column at x=0, z=0 over a stone floor at y=99.
        for (y in 95..110) world.getBlockAt(0, y, 0).type = Material.AIR
        world.getBlockAt(0, 99, 0).type = Material.STONE
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun at(y: Double) = Location(world, 0.5, y, 0.5)

    @Test
    @DisplayName("standing on solid ground with two free blocks is safe")
    fun safe() = assertTrue(SafeLocation.isSafe(at(100.0)))

    @Test
    @DisplayName("no ground, a block in the way, or harmful ground is not")
    fun unsafe() {
        assertFalse(SafeLocation.isSafe(at(103.0)), "nothing underneath")
        world.getBlockAt(0, 101, 0).type = Material.STONE
        assertFalse(SafeLocation.isSafe(at(100.0)), "head inside a block")
        world.getBlockAt(0, 101, 0).type = Material.AIR
        world.getBlockAt(0, 99, 0).type = Material.MAGMA_BLOCK
        assertFalse(SafeLocation.isSafe(at(100.0)), "magma underfoot")
        world.getBlockAt(0, 99, 0).type = Material.STONE
        world.getBlockAt(0, 100, 0).type = Material.LAVA
        assertFalse(SafeLocation.isSafe(at(100.0)), "standing in lava")
    }

    @Test
    @DisplayName("standing on top of a slab counts the slab as the ground")
    fun slab() {
        world.getBlockAt(0, 100, 0).type = Material.STONE_SLAB
        assertTrue(SafeLocation.isSafe(at(100.5)))
    }

    @Test
    @DisplayName("below the world or at its top is not safe")
    fun bounds() {
        assertFalse(SafeLocation.isSafe(Location(world, 0.5, world.minHeight.toDouble(), 0.5)))
        assertFalse(SafeLocation.isSafe(Location(world, 0.5, world.maxHeight.toDouble() - 1, 0.5)))
        assertFalse(SafeLocation.isSafe(Location(null, 0.0, 100.0, 0.0)))
    }
}
