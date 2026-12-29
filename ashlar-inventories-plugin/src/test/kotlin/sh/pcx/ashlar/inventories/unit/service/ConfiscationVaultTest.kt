package sh.pcx.ashlar.inventories.unit.service

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.addSavingPlayer
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import sh.pcx.ashlar.inventories.internal.service.ConfiscationVault
import sh.pcx.ashlar.inventories.internal.service.ConfiscationVault.Claim
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.PlayerSwitchGuard
import sh.pcx.ashlar.inventories.internal.storage.ConfiscationStorage
import sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.sql.DriverManager
import java.util.logging.Logger

/** On a real vault file. A crash is what is left when the later steps never ran. */
@DisplayName("Confiscation vault")
class ConfiscationVaultTest {

    @TempDir
    lateinit var folder: File
    private lateinit var player: PlayerMock
    private lateinit var storage: ConfiscationStorage
    private lateinit var vault: ConfiscationVault
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val inventories = mockk<InventoryService>(relaxed = true)

    /** Runs nothing any more once [stopped]: the server that died before its background work ran. */
    private var stopped = false
    private val threads = AsyncStorageDispatcher(1)
    private val background = spyk(threads) {
        every { dispatch(any(), any()) } answers { if (!stopped) secondArg<Runnable>().run() }
    }

    @BeforeEach
    fun setUp() {
        val server = MockBukkit.mock()
        Logging.init(Logger.getLogger("ConfiscationVaultTest"), false)
        player = server.addSavingPlayer()
        every { plugin.plugin.dataFolder } returns folder
        every { plugin.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { plugin.storageDispatcher } returns background
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.serviceManager.inventoryService } returns inventories
        every { plugin.serviceManager.lockingService.isLocked(any()) } returns false
        every { plugin.serviceManager.antiDupeService.isFrozen(any()) } returns false
        every { inventories.switchGuard } returns PlayerSwitchGuard()
        every { inventories.hasBypass(any<org.bukkit.entity.Player>(), any()) } returns false
        coEvery { inventories.saveInventory(any(), any(), any()) } returns true
        storage = ConfiscationStorage(plugin)
        runBlocking { storage.initialize() }
        vault = ConfiscationVault(plugin, storage)
    }

    @AfterEach
    fun tearDown() {
        runBlocking { storage.shutdown() }
        threads.shutdown()
        MockBukkit.unmock()
    }

    private fun take(vararg items: ItemStack): Boolean = vault.confiscate(
        player, items.map { ConfiscatedItem.fromItemStack(player.uniqueId, it, "Restricted item: X", "nether", "world") }
    ) { items.forEach { player.inventory.removeItem(it) } }

    private fun has(material: Material) = player.inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }
    private fun inVault() = storage.getItemsForPlayer(player.uniqueId).sumOf { it.amount }
    private fun note(key: org.bukkit.NamespacedKey) = player.persistentDataContainer.get(key, PersistentDataType.STRING)
    private fun claim(id: Long? = null) = runBlocking { vault.claim(player, id) }

    @Test
    fun `an item goes in and comes out once`() {
        player.inventory.addItem(ItemStack(Material.DIAMOND, 20))
        assertTrue(take(ItemStack(Material.DIAMOND, 20)))
        assertEquals(0 to 20, has(Material.DIAMOND) to inVault())
        assertEquals(null, note(ConfiscationVault.TAKEN))
        assertEquals(1, (claim() as Claim.Given).items.size)
        assertEquals(20 to 0, has(Material.DIAMOND) to inVault())
        assertEquals(Claim.Given(emptyList(), 0), claim())
        assertEquals(20, has(Material.DIAMOND))
        assertEquals(null, note(ConfiscationVault.GIVEN))
    }

    @Test
    fun `what does not fit stays in the vault`() {
        for (slot in 0..34) player.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        take(ItemStack(Material.DIAMOND, 64), ItemStack(Material.EMERALD, 5), ItemStack(Material.DIAMOND, 1))
        val claim = claim() as Claim.Given
        assertEquals(1 to 2, claim.items.size to claim.left)
        assertEquals(70, inVault() + has(Material.DIAMOND) + has(Material.EMERALD))
        assertEquals(35 * 64, has(Material.STONE))
        player.inventory.clear()
        claim()
        assertEquals(0, inVault())
    }

    @Test
    fun `nothing is taken when the vault cannot store it`() {
        player.inventory.addItem(ItemStack(Material.DIAMOND, 20))
        runBlocking { storage.shutdown() }
        assertFalse(take(ItemStack(Material.DIAMOND, 20)))
        assertEquals(20, has(Material.DIAMOND))
    }

    @Test
    fun `killed after taking the item, the vault has it`() {
        player.inventory.addItem(ItemStack(Material.DIAMOND, 20))
        stopped = true
        take(ItemStack(Material.DIAMOND, 20))
        assertEquals(0 to 0, has(Material.DIAMOND) to inVault()) // not shown until it is certain
        stopped = false
        assertTrue(runBlocking { vault.settle(player) })
        assertEquals(0 to 20, has(Material.DIAMOND) to inVault())
    }

    @Test
    fun `killed before the player's file was written, the player still has it and the vault does not`() {
        player.inventory.addItem(ItemStack(Material.DIAMOND, 20))
        storage.storePending(listOf(ConfiscatedItem.fromItemStack(player.uniqueId, ItemStack(Material.DIAMOND, 20), "r", "nether", "world")))
        claim()
        assertEquals(20 to 0, has(Material.DIAMOND) to inVault())
    }

    @Test
    fun `killed between giving the items and deleting the row, they are not given again`() {
        take(ItemStack(Material.DIAMOND, 20))
        val id = storage.getItemsForPlayer(player.uniqueId).single().id
        player.inventory.addItem(ItemStack(Material.DIAMOND, 20))
        player.persistentDataContainer.set(ConfiscationVault.GIVEN, PersistentDataType.STRING, "$id")
        assertEquals(Claim.Given(emptyList(), 0), claim())
        assertEquals(20 to 0, has(Material.DIAMOND) to inVault())
    }

    @Test
    fun `nothing is given to the dead, the frozen or a player whose inventory is not loaded`() {
        take(ItemStack(Material.DIAMOND, 20))
        every { inventories.capturePlayerData(any(), any()) } returns null
        assertEquals(Claim.NotNow, claim())
        every { inventories.capturePlayerData(any(), any()) } returns mockk(relaxed = true)
        every { plugin.serviceManager.antiDupeService.isFrozen(any()) } returns true
        assertEquals(Claim.NotNow, claim())
        every { plugin.serviceManager.antiDupeService.isFrozen(any()) } returns false
        player.health = 0.0
        assertEquals(Claim.NotNow, claim())
        assertEquals(20, inVault())
    }

    @Test
    fun `another player's item cannot be claimed`() {
        take(ItemStack(Material.DIAMOND, 20))
        val id = storage.getItemsForPlayer(player.uniqueId).single().id
        val other = MockBukkit.getMock()!!.addSavingPlayer()
        assertEquals(Claim.Given(emptyList(), 0), runBlocking { vault.claim(other, id) })
        assertEquals(20, inVault())
    }

    @Test
    fun `a vault file of version 1 opens with its items`() {
        runBlocking { storage.shutdown() }
        val file = File(folder, "data/confiscations.db")
        file.delete()
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { old ->
            old.createStatement().use {
                it.execute("""CREATE TABLE xinv_confiscations (id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT NOT NULL,
                    item_data TEXT NOT NULL, item_type TEXT NOT NULL, item_name TEXT, amount INTEGER NOT NULL,
                    confiscated_at INTEGER NOT NULL, reason TEXT, group_name TEXT, world_name TEXT)""")
                it.execute("INSERT INTO xinv_confiscations (player_uuid, item_data, item_type, item_name, amount, confiscated_at, reason, group_name) " +
                    "VALUES ('${player.uniqueId}', 'x', 'DIAMOND', 'Diamond', 7, 1, 'r', 'nether')")
            }
        }
        storage = ConfiscationStorage(plugin)
        runBlocking { storage.initialize() }
        assertEquals(7, inVault())
    }
}
