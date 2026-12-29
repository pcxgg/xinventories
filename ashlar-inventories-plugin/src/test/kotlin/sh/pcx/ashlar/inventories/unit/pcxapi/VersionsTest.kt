package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.pcxapi.Versions

@DisplayName("PCX service version patterns")
class VersionsTest {

    @Test
    fun `versions compare by number not by text`() {
        assertEquals(0, Versions.compare("1.1.0", "1.1.0"))
        assertTrue(Versions.compare("1.9.0", "1.10.0") < 0)
        assertTrue(Versions.compare("2.0.0", "1.99.99") > 0)
        assertEquals(0, Versions.compare("1.0", "1.0.0"))
        assertTrue(Versions.compare("1.0", "1.0.1") < 0)
    }

    @Test
    fun `a pre-release sorts before its release`() {
        assertTrue(Versions.compare("1.1.0-beta", "1.1.0") < 0)
        assertTrue(Versions.compare("1.1.0-alpha", "1.1.0-beta") < 0)
        assertTrue(Versions.compare("1.1.0", "1.1.0-rc1") > 0)
    }

    @Test
    fun `null versions sort first`() {
        assertTrue(Versions.compare(null, "1.0.0") < 0)
        assertTrue(Versions.compare("1.0.0", null) > 0)
        assertEquals(0, Versions.compare(null, null))
    }

    @Test
    fun `ranges need every comparator to hold`() {
        assertTrue(Versions.inRange("1.1.2", ">=1.1.0 <1.1.3"))
        assertFalse(Versions.inRange("1.1.3", ">=1.1.0 <1.1.3"))
        assertFalse(Versions.inRange("1.0.9", ">=1.1.0 <1.1.3"))
        assertTrue(Versions.inRange("0.9", "<1.0.0"))
        assertTrue(Versions.inRange("1.2.0", "=1.2.0"))
        assertTrue(Versions.inRange("1.2.0", "1.2"))
        assertTrue(Versions.inRange("1.2.1", ">1.2.0"))
        assertTrue(Versions.inRange("1.2.0", "<=1.2.0"))
        assertFalse(Versions.inRange("1.2.0", ""))
        assertFalse(Versions.inRange("1.2.0", "~1.2"), "an unknown comparator matches nothing")
    }

    @Test
    fun `minecraft keys are a version with its patches or an inclusive range`() {
        assertTrue(Versions.minecraftMatches("26.3", "26.3"))
        assertTrue(Versions.minecraftMatches("26.3.1", "26.3"))
        assertFalse(Versions.minecraftMatches("26.30", "26.3"))
        assertTrue(Versions.minecraftMatches("1.20.5", "1.20.5-1.21.11"))
        assertTrue(Versions.minecraftMatches("1.21.4", "1.20.5-1.21.11"))
        assertTrue(Versions.minecraftMatches("1.21.11", "1.20.5-1.21.11"))
        assertFalse(Versions.minecraftMatches("1.20.4", "1.20.5-1.21.11"))
        assertFalse(Versions.minecraftMatches("26.1", "1.20.5-1.21.11"))
    }

    @Test
    fun `bukkit's version suffix is dropped`() {
        assertEquals("26.3", Versions.minecraftOf("26.3-R0.1-SNAPSHOT"))
        assertEquals("1.21.1", Versions.minecraftOf("1.21.1"))
        assertEquals("", Versions.minecraftOf(null))
    }
}
