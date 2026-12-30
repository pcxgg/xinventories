package sh.pcx.ashlar.inventories.integration

import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.mockbukkit.mockbukkit.MockBukkit
import sh.pcx.ashlar.inventories.testsupport.BodyAsAshinv
import sh.pcx.mortar.testkit.BodyHarness
import sh.pcx.mortar.testkit.BrokerOpContract
import java.util.UUID
import java.util.function.Function

/** The kit's contract for operations, on the running plugin: what is offered is what ops/ashinv.yml says. */
@DisplayName("Operations contract (ops/ashinv.yml on the running plugin)")
class OperationsContractTest : BrokerOpContract() {

    private lateinit var harness: BodyHarness<BodyAsAshinv>
    private lateinit var steve: Player

    @BeforeEach
    fun start() {
        harness = BodyHarness.load(BodyAsAshinv::class.java)
        steve = MockBukkit.getMock()!!.addPlayer("Steve")
    }

    @AfterEach
    fun stop() = harness.close()

    override fun provider(): Function<String, Any> = harness.body().real.broker.brokers().own()

    override fun sample(op: String, verb: String, index: Int, type: String): Any = when {
        type == "UUID" -> steve.uniqueId
        type == "String" && verb == "wouldHold" -> "minecraft:world"
        type.startsWith("Map{player: UUID, inventoryGroup") -> mapOf("player" to steve.uniqueId, "inventoryGroup" to "survival")
        type.startsWith("Map{player: UUID, from") -> mapOf("player" to steve.uniqueId, "from" to "minecraft:world", "to" to "minecraft:world", "explicit" to true)
        else -> super.sample(op, verb, index, type)
    }
}
