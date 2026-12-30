package sh.pcx.ashlar.inventories.internal.ops

import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.function.Consumer

// What this plugin answers other PCX plugins on the server (ops/ashinv.yml says the same for the
// broker): plain interfaces in JDK types, no Mortar and no wire maps. [OperationWire] turns them into
// the broker's verbs. An empty answer is null here and an absent key or empty map on the wire.

/** `ashinv.playergroup.v1`: whose inventory a player carries. From memory, any thread. */
interface PlayerGroupOperation {
    /** [group]: null when unknown or with a bypass. [held]: do not trust or touch their items now. */
    data class Holding(val group: String?, val held: Boolean)

    data class Change(val player: UUID, val from: String?, val to: String)

    fun of(player: UUID): Holding

    /** The group they would hold in the world; null when it cannot be told from here. */
    fun wouldHold(player: UUID, worldKey: String): String?

    /** [listener] hears of every change until the returned handle runs. Called on a background thread. */
    fun listen(listener: Consumer<Change>): Runnable
}

/** `ashinv.lastlocation.v1`: where a player last was in a group. */
interface LastLocationOperation {
    /** [world] is the world's key. */
    data class Place(val world: String, val x: Double, val y: Double, val z: Double, val yaw: Float, val pitch: Float)

    /** Null when none is stored; fails when the record cannot be read. */
    fun of(player: UUID, group: String): CompletionStage<Place?>
}

/** `ashinv.groupbalance.v1`: a balance in a group. Reads only; money moves through Vault. */
interface GroupBalanceOperation {
    /** Whether the server keeps balances by group at all; the operation is offered only then. */
    val offered: Boolean

    /** Fails for a group without a balance of its own, another [currency] than "", or an unreadable record. */
    fun balance(player: UUID, group: String, currency: String): CompletionStage<BigDecimal>
}

/** `ashinv.handoff.v1`: before a teleport between worlds, the player's inventory is stored. */
interface HandoffOperation {
    /** [explicit]: the exact place matters (a home), so no last location is applied afterwards. */
    data class Move(val player: UUID, val from: String, val to: String, val explicit: Boolean, val cause: String?)

    /** [ok] false: do not move them. [reason] is one of [REASONS]; [text] tells staff why, in English. */
    data class Answer(val ok: Boolean, val reason: String? = null, val text: String? = null)

    /** Stores what they carry and checks that the other group's inventory can be read. */
    fun prepare(move: Move): CompletionStage<Answer>

    companion object {
        val REASONS = listOf("offline", "busy", "storage-down", "unknown-world", "unreadable", "not-saved")
    }
}
