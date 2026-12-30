package sh.pcx.ashlar.inventories.unit.hook

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Location
import org.bukkit.World
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.hook.RegionProvider
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.integrations.regions.Regions
import java.util.logging.Logger

/** WorldGuard's regions, as Mortar gives them. */
class RegionProviderTest {

    @BeforeEach
    fun setUp() = Logging.init(Logger.getLogger("RegionProviderTest"), false)

    @Test
    fun `without WorldGuard there are no regions`() {
        assertSame(RegionProvider.NONE, RegionProvider.detect(mockk { every { available() } returns false }))
    }

    @Test
    fun `the ids at a location, and none for one without a world`() {
        val here = Location(mockk<World>(), 1.0, 64.0, 1.0)
        val provider = RegionProvider.detect(mockk {
            every { available() } returns true
            every { at(here) } returns listOf(Regions.Region("arena", 5), Regions.Region("__global__", 0))
        })
        assertEquals(setOf("arena", "__global__"), provider.regionsAt(here))
        assertEquals(emptySet<String>(), provider.regionsAt(Location(null, 1.0, 64.0, 1.0)))
    }
}
