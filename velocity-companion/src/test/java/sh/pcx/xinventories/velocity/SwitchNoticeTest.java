package sh.pcx.xinventories.velocity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SwitchNoticeTest {

    /** The same bytes the backend's SwitchNoticeTest decodes; change both together. */
    static final String GOLDEN =
            "0101" + "00000000000000010000000000000002" + "0005" + "6c6f626279" + "0008" + "737572766976616c";

    @Test
    void encodesTheSharedLayout() {
        byte[] bytes = SwitchNotice.encode(SwitchNotice.LEAVING, new UUID(1, 2), "lobby", "survival");
        assertArrayEquals(HexFormat.of().parseHex(GOLDEN), bytes);
    }

    @Test
    void writesNoServerAsEmpty() {
        byte[] bytes = SwitchNotice.encode(SwitchNotice.ARRIVED, new UUID(1, 2), null, "survival");
        assertEquals(2, bytes[1]);
        assertEquals(0, bytes[18]);
        assertEquals(0, bytes[19]);
    }
}
