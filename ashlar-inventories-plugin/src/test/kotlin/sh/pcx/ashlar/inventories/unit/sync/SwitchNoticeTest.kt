package sh.pcx.ashlar.inventories.unit.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.sync.SwitchNotice
import java.util.HexFormat
import java.util.UUID

@DisplayName("Velocity companion switch notices")
class SwitchNoticeTest {

    /** What the companion's SwitchNoticeTest encodes (velocity-companion module); change both together. */
    private val golden =
        "0101" + "00000000000000010000000000000002" + "0005" + "6c6f626279" + "0008" + "737572766976616c"

    @Test
    @DisplayName("decodes the bytes the companion sends")
    fun decodesCompanionBytes() {
        assertEquals(
            SwitchNotice(SwitchNotice.Type.LEAVING, UUID(1, 2), "lobby", "survival"),
            SwitchNotice.decode(HexFormat.of().parseHex(golden))
        )
    }

    @Test
    @DisplayName("an empty server name is none")
    fun emptyIsNone() {
        val bytes = HexFormat.of().parseHex("0102" + "00000000000000010000000000000002" + "0000" + "0001" + "61")
        assertEquals(SwitchNotice(SwitchNotice.Type.ARRIVED, UUID(1, 2), null, "a"), SwitchNotice.decode(bytes))
    }

    @Test
    @DisplayName("other protocol versions, unknown types and truncated messages are rejected")
    fun rejectsUnknown() {
        assertNull(SwitchNotice.decode(HexFormat.of().parseHex("02" + golden.substring(2))))
        assertNull(SwitchNotice.decode(HexFormat.of().parseHex("0109" + golden.substring(4))))
        assertNull(SwitchNotice.decode(HexFormat.of().parseHex(golden.substring(0, 20))))
        assertNull(SwitchNotice.decode(ByteArray(0)))
    }
}
