package sh.pcx.ashlar.inventories.unit.util

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex
import java.util.UUID

@DisplayName("PlayerNameIndex")
class PlayerNameIndexTest {

    @BeforeEach
    @AfterEach
    fun reset() = PlayerNameIndex.clear()

    @Test
    fun `a recorded name is found in any case`() {
        val uuid = UUID.randomUUID()
        PlayerNameIndex.record(uuid, "Steve")

        assertEquals(uuid, PlayerNameIndex.find("steve"))
        assertEquals(uuid, PlayerNameIndex.find("STEVE"))
        assertNull(PlayerNameIndex.find("Alex"))
    }

    @Test
    fun `a name two players used maps to the one seen last, whatever the order it was learned in`() {
        val before = UUID.randomUUID()
        val now = UUID.randomUUID()
        PlayerNameIndex.record(now, "Name", seenAt = 5_000)
        PlayerNameIndex.record(before, "Name", seenAt = 1_000)

        assertEquals(now, PlayerNameIndex.find("name"))
    }

    @Test
    fun `blank names are neither recorded nor looked up`() {
        PlayerNameIndex.record(UUID.randomUUID(), " ")
        PlayerNameIndex.record(UUID.randomUUID(), null)

        assertEquals(0, PlayerNameIndex.size)
        assertNull(PlayerNameIndex.find(""))
    }

    @Test
    fun `a name is given back as it was spelled when recorded`() {
        PlayerNameIndex.record(UUID.randomUUID(), "MixedCase")

        assertEquals("MixedCase", PlayerNameIndex.spelling("mixedcase"))
        assertNull(PlayerNameIndex.spelling("Other"))
    }
}
