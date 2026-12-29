package sh.pcx.ashlar.inventories.unit.model

import org.bukkit.NamespacedKey
import org.bukkit.attribute.AttributeModifier
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.compat.AttributeCompat
import sh.pcx.ashlar.inventories.internal.model.PlayerData

@DisplayName("Max health round trip")
class MaxHealthRoundTripTest {

    private lateinit var server: ServerMock

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    @Test
    @DisplayName("a max-health modifier is not folded into the base value on save and restore")
    fun modifierDoesNotDrift() {
        val player = server.addPlayer()
        val attribute = AttributeCompat.getMaxHealth(player)!!
        attribute.baseValue = 20.0
        attribute.addModifier(
            AttributeModifier(NamespacedKey("test", "boost"), 4.0, AttributeModifier.Operation.ADD_NUMBER)
        )
        assertEquals(24.0, attribute.value)

        repeat(3) {
            val data = PlayerData.fromPlayer(player, "survival")
            data.applyToPlayer(player, GroupSettings())
        }

        assertEquals(20.0, attribute.baseValue)
        assertEquals(24.0, attribute.value)
    }
}
