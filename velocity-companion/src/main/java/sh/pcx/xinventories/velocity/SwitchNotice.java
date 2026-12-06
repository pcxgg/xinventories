package sh.pcx.xinventories.velocity;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;

/**
 * The one message the companion sends, on channel {@value #CHANNEL}. The backend plugin decodes it
 * in {@code sh.pcx.xinventories.internal.sync.SwitchNotice}; both sides are tested against the same
 * bytes, so change them together and bump {@link #PROTOCOL_VERSION}.
 *
 * <p>Layout: protocol version (byte), type (byte), player UUID (two longs, most significant first),
 * the server the player is leaving or came from (modified UTF-8, empty for none), the server they
 * are going to or arrived on (modified UTF-8).
 */
public final class SwitchNotice {

    /** Plugin message channel, registered on the proxy and on the backends. */
    public static final String CHANNEL = "xinventories:handoff";

    /** Version of the layout above. */
    public static final int PROTOCOL_VERSION = 1;

    /** Sent to the server a player is about to leave for another one. */
    public static final int LEAVING = 1;

    /** Sent to the server a player has just connected to. */
    public static final int ARRIVED = 2;

    private SwitchNotice() {
    }

    /** Encodes a notice; a null server name is written as empty. */
    public static byte[] encode(int type, UUID player, String from, String to) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(PROTOCOL_VERSION);
            out.writeByte(type);
            out.writeLong(player.getMostSignificantBits());
            out.writeLong(player.getLeastSignificantBits());
            out.writeUTF(from == null ? "" : from);
            out.writeUTF(to == null ? "" : to);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }
}
