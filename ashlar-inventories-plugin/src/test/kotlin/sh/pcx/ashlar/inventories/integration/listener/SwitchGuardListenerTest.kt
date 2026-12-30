package sh.pcx.ashlar.inventories.integration.listener

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Material
import org.bukkit.event.Cancellable
import org.bukkit.event.block.Action
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.listener.SwitchGuardListener
import sh.pcx.ashlar.inventories.internal.service.AntiDupeService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import java.util.UUID

@DisplayName("SwitchGuardListener")
class SwitchGuardListenerTest {

    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock
    private val switching = mutableSetOf<UUID>()
    private val frozen = mutableSetOf<UUID>()
    private val leaving = mutableSetOf<org.bukkit.entity.Player>()
    private lateinit var listener: SwitchGuardListener

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        player = server.addPlayer()
        val inventoryService = mockk<InventoryService> {
            every { isSwitching(any()) } answers { firstArg<UUID>() in switching }
            every { isLeaving(any()) } answers { firstArg<org.bukkit.entity.Player>() in leaving }
        }
        val antiDupe = mockk<AntiDupeService> {
            every { isFrozen(any()) } answers { firstArg<org.bukkit.entity.Player>().uniqueId in frozen }
        }
        val plugin = mockk<MockedPlugin> {
            every { serviceManager.inventoryService } returns inventoryService
            every { serviceManager.antiDupeService } returns antiDupe
        }
        listener = SwitchGuardListener(plugin)
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    private fun events(): List<Pair<Cancellable, () -> Unit>> {
        val item = player.world.dropItem(player.location, ItemStack(Material.DIAMOND))
        val drop = PlayerDropItemEvent(player, item)
        val pickup = EntityPickupItemEvent(player, item, 0)
        val interact = PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, ItemStack(Material.ENDER_PEARL), player.world.getBlockAt(0, 64, 0), org.bukkit.block.BlockFace.UP, EquipmentSlot.HAND)
        val swap = PlayerSwapHandItemsEvent(player, ItemStack(Material.DIAMOND), ItemStack(Material.AIR))
        return listOf(
            drop to { listener.onDrop(drop) },
            pickup to { listener.onPickup(pickup) },
            interact to { listener.onInteract(interact) },
            swap to { listener.onSwapHands(swap) }
        )
    }

    @Test
    @DisplayName("blocks drops, pickups, item use and hand swaps while the player's inventory is switching")
    fun blocksWhileSwitching() {
        switching += player.uniqueId

        val results = events().map { (event, fire) -> fire(); event.isCancelled }

        assertEquals(listOf(true, true, true, true), results)
    }

    @Test
    @DisplayName("blocks the same while anti-dupe has frozen the player")
    fun blocksWhileFrozen() {
        frozen += player.uniqueId

        val results = events().map { (event, fire) -> fire(); event.isCancelled }

        assertEquals(listOf(true, true, true, true), results)
    }

    @Test
    @DisplayName("leaves everything alone otherwise, and for other players")
    fun leavesOthersAlone() {
        switching += UUID.randomUUID()

        val results = events().map { (event, fire) -> fire(); event.isCancelled }

        assertEquals(listOf(false, false, false, false), results)
    }

    private fun death(): org.bukkit.event.entity.PlayerDeathEvent = org.bukkit.event.entity.PlayerDeathEvent(
        player,
        mockk<org.bukkit.damage.DamageSource>(relaxed = true),
        mutableListOf(ItemStack(Material.DIAMOND, 5)),
        10,
        "died"
    )

    @Test
    @DisplayName("a death while switching keeps the inventory and experience and drops nothing")
    fun deathWhileSwitchingKeepsInventory() {
        switching += player.uniqueId
        val event = death()

        listener.onDeath(event)

        assertEquals(true, event.keepInventory)
        assertEquals(true, event.keepLevel)
        assertEquals(emptyList<ItemStack>(), event.drops)
        assertEquals(0, event.droppedExp)
    }

    @Test
    @DisplayName("an ordinary death, or one while frozen only, drops as usual")
    fun ordinaryDeathUntouched() {
        frozen += player.uniqueId
        val event = death()

        listener.onDeath(event)

        assertEquals(false, event.keepInventory)
        assertEquals(1, event.drops.size)
        assertEquals(10, event.droppedExp)
    }

    private fun dropped(item: ItemStack) =
        PlayerDropItemEvent(player, player.world.dropItem(player.location, item)).also { listener.onDrop(it) }

    @Test
    @DisplayName("what the server drops of a leaving player (cursor, crafting grid) falls: it is in no save")
    fun leavingPlayersDrops() {
        switching += player.uniqueId
        frozen += player.uniqueId
        assertEquals(true, dropped(ItemStack(Material.DIAMOND)).isCancelled)

        leaving += player
        assertEquals(false, dropped(ItemStack(Material.DIAMOND)).isCancelled)
    }

    @Test
    @DisplayName("an item the inventory has no room for falls, also while switching")
    fun noRoom() {
        switching += player.uniqueId
        for (slot in 0 until 36) player.inventory.setItem(slot, ItemStack(Material.DIRT, 64))
        assertEquals(false, dropped(ItemStack(Material.DIAMOND)).isCancelled)
        assertEquals(false, dropped(ItemStack(Material.DIRT)).isCancelled)

        player.inventory.setItem(5, ItemStack(Material.DIRT, 60))
        assertEquals(true, dropped(ItemStack(Material.DIRT, 4)).isCancelled)
        assertEquals(false, dropped(ItemStack(Material.DIRT, 5)).isCancelled)
    }
}
