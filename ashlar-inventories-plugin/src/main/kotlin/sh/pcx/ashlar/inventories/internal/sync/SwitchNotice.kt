package sh.pcx.ashlar.inventories.internal.sync

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.UUID

/**
 * A server switch announced by the optional Velocity companion (velocity-companion module), on
 * plugin message channel [CHANNEL]. The companion encodes it in its own `SwitchNotice` class; both
 * sides are tested against the same bytes.
 *
 * Layout: protocol version (byte), type (byte), player UUID (two longs), the server left or come
 * from (modified UTF-8, empty for none), the server going to or arrived on (modified UTF-8).
 */
data class SwitchNotice(val type: Type, val player: UUID, val from: String?, val to: String?) {

    enum class Type(val id: Int) {
        /** Sent to the server the player is about to leave. */
        LEAVING(1),

        /** Sent to the server the player has just connected to. */
        ARRIVED(2)
    }

    companion object {
        const val CHANNEL = "xinventories:handoff"
        const val PROTOCOL_VERSION = 1

        /** Decodes a notice, or returns null for anything that is not one this version understands. */
        fun decode(bytes: ByteArray): SwitchNotice? = try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                if (input.readUnsignedByte() != PROTOCOL_VERSION) return null
                val typeId = input.readUnsignedByte()
                val type = Type.entries.firstOrNull { it.id == typeId } ?: return null
                val player = UUID(input.readLong(), input.readLong())
                val from = input.readUTF().ifEmpty { null }
                val to = input.readUTF().ifEmpty { null }
                SwitchNotice(type, player, from, to)
            }
        } catch (e: java.io.IOException) {
            null
        }
    }
}
