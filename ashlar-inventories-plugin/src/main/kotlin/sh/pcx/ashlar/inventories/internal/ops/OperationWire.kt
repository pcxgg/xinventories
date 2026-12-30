package sh.pcx.ashlar.inventories.internal.ops

import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.function.BiFunction
import java.util.function.Consumer
import java.util.function.Function

/**
 * The operations as the broker carries them: JDK types only, a value that is absent is a key that is
 * absent, never null. The one place that knows the wire shapes; registering [verbs] with Mortar's broker
 * is all that is left once its own-operation support is in the Mortar this plugin builds against
 * (ops/ashinv.yml is the catalogue for it: trust, timeouts, what callers do without an answer).
 */
internal object OperationWire {

    const val PLAYER_GROUP = "ashinv.playergroup.v1"
    const val LAST_LOCATION = "ashinv.lastlocation.v1"
    const val GROUP_BALANCE = "ashinv.groupbalance.v1"
    const val HANDOFF = "ashinv.handoff.v1"

    /** Operation to verb to its [Function] or [BiFunction]; `balance` takes one map for its three values. */
    fun verbs(ops: InventoryOperationsImpl): Map<String, Map<String, Any>> = buildMap {
        put(PLAYER_GROUP, playerGroup(ops.playerGroup))
        put(LAST_LOCATION, lastLocation(ops.lastLocation))
        if (ops.groupBalance.offered) put(GROUP_BALANCE, groupBalance(ops.groupBalance))
        put(HANDOFF, handoff(ops.handoff))
    }

    fun playerGroup(op: PlayerGroupOperation): Map<String, Any> = mapOf(
        "of" to Function<UUID, Map<String, Any>> { player ->
            op.of(player).let { present("inventoryGroup" to it.group, "held" to it.held) }
        },
        "wouldHold" to BiFunction<UUID, String, Map<String, Any>> { player, world ->
            present("inventoryGroup" to op.wouldHold(player, world))
        },
        "listen" to Function<Consumer<Map<String, Any>>, Runnable> { listener ->
            op.listen { listener.accept(present("player" to it.player, "from" to it.from, "to" to it.to)) }
        }
    )

    fun lastLocation(op: LastLocationOperation): Map<String, Any> = mapOf(
        "of" to BiFunction<UUID, String, CompletionStage<Map<String, Any>>> { player, group ->
            op.of(player, group).thenApply { place ->
                if (place == null) java.util.Map.of() else present(
                    "world" to place.world, "x" to place.x, "y" to place.y, "z" to place.z, "yaw" to place.yaw.toDouble(), "pitch" to place.pitch.toDouble()
                )
            }
        }
    )

    fun groupBalance(op: GroupBalanceOperation): Map<String, Any> = mapOf(
        "balance" to Function<Map<String, Any>, CompletionStage<java.math.BigDecimal>> { request ->
            op.balance(request.value("player"), request.value("inventoryGroup"), request["currency"] as? String ?: "")
        }
    )

    fun handoff(op: HandoffOperation): Map<String, Any> = mapOf(
        "prepare" to Function<Map<String, Any>, CompletionStage<Map<String, Any>>> { move ->
            op.prepare(
                HandoffOperation.Move(
                    move.value("player"), move.value("from"), move.value("to"), move["explicit"] as? Boolean ?: false, move["cause"] as? String
                )
            ).thenApply { present("ok" to it.ok, "reason" to it.reason, "text" to it.text) }
        }
    )

    private inline fun <reified T> Map<String, Any>.value(key: String): T =
        this[key] as? T ?: throw IllegalArgumentException("'$key' must be a ${T::class.simpleName}, not ${this[key]?.javaClass?.simpleName ?: "missing"}")

    /** Without the entries that are null. */
    private fun present(vararg entries: Pair<String, Any?>): Map<String, Any> {
        val map = LinkedHashMap<String, Any>()
        entries.forEach { (key, value) -> if (value != null) map[key] = value }
        return java.util.Collections.unmodifiableMap(map)
    }
}
