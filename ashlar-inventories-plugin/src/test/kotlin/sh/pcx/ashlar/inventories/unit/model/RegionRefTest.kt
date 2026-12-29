package sh.pcx.ashlar.inventories.unit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.RegionRef

@DisplayName("Region entries of groups.yml")
class RegionRefTest {

    @Test
    fun `an entry without a world matches the region in any world, ignoring case`() {
        val ref = RegionRef.parse(" Arena ")!!
        assertEquals(RegionRef(null, "arena"), ref)
        assertTrue(ref.matches("world", setOf("arena", "spawn")))
        assertTrue(ref.matches("world_nether", setOf("arena")))
        assertFalse(ref.matches("world", setOf("spawn")))
    }

    @Test
    fun `a world prefix limits the entry to that world`() {
        val ref = RegionRef.parse("pvp_world:Arena")!!
        assertEquals(RegionRef("pvp_world", "arena"), ref)
        assertTrue(ref.matches("pvp_world", setOf("arena")))
        assertFalse(ref.matches("world", setOf("arena")))
        assertEquals("pvp_world:arena", ref.toString())
    }

    @Test
    fun `blank entries are rejected`() {
        assertNull(RegionRef.parse(""))
        assertNull(RegionRef.parse("world:"))
        assertEquals(RegionRef(null, "x"), RegionRef.parse(":x"))
    }

    @Test
    fun `a group matches when one of its regions is among the regions at the location`() {
        val group = Group("arena", regions = listOf(RegionRef(null, "arena"), RegionRef("w2", "pit")))
        assertTrue(group.matchesRegion("w1", setOf("spawn", "arena")))
        assertTrue(group.matchesRegion("w2", setOf("pit")))
        assertFalse(group.matchesRegion("w1", setOf("pit")))
        assertFalse(group.matchesRegion("w1", emptySet()))
        assertFalse(Group("plain").matchesRegion("w1", setOf("arena")))
    }
}
