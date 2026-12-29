package sh.pcx.ashlar.inventories.unit.economy

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.PluginManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.integration.XInventoriesEconomyProvider
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/**
 * Per-group balances follow the group whose inventory the player holds, not the world's group, so
 * region groups (WorldGuard) and conditional groups have their own balance.
 *
 * The player stands in "world", whose world group is "survival", but holds the inventory of the
 * region group "arena".
 */
@DisplayName("Per-group economy uses the group the player holds")
class EconomyGroupResolutionTest {

    private val uuid = UUID.fromString("00000000-0000-0000-0000-0000000000e1")
    private lateinit var groupService: GroupService
    private lateinit var economy: EconomyService
    private lateinit var vault: XInventoriesEconomyProvider
    private lateinit var player: Player
    private lateinit var offline: OfflinePlayer
    private var held: String? = "arena"

    private fun group(name: String) = mockk<Group> { every { this@mockk.name } returns name }

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("EconomyGroupResolutionTest"), false)
        val pluginManager = mockk<PluginManager>(relaxed = true) { every { getPlugin(any()) } returns null }
        mockkStatic(Bukkit::class)
        every { Bukkit.getPluginManager() } returns pluginManager

        val world = mockk<World> { every { name } returns "world" }
        player = mockk(relaxed = true) {
            every { uniqueId } returns uuid
            every { this@mockk.world } returns world
        }
        val online = player
        offline = mockk { every { uniqueId } returns uuid; every { this@mockk.player } returns online }

        groupService = mockk {
            every { getGroupForWorld(any<World>()) } returns group("survival")
            every { getGroupForWorld("world") } returns group("survival")
            every { getGroupForWorld("world_nether") } returns group("nether")
            every { getGroupForPlayer(player) } returns group("vip")
            every { getGroupForPlayer(player, "world_nether") } returns group("vip_nether")
            every { getDefaultGroup() } returns group("survival")
            every { getAllGroups() } returns listOf("survival", "arena", "vip", "nether", "vip_nether").map(::group)
            every { getGroup(any()) } returns null
        }
        val configManager = mockk<ConfigManager> { every { mainConfig } returns MainConfig() }
        val plugin = mockk<MockedPlugin> { every { this@mockk.configManager } returns configManager }
        val storage = mockk<StorageService>(relaxed = true)

        economy = EconomyService(plugin, storage, groupService, { held }) { block -> kotlinx.coroutines.runBlocking { block() } }
        economy.initialize()
        vault = XInventoriesEconomyProvider(plugin, economy, groupService)

        listOf("survival", "arena", "vip", "nether", "vip_nether").forEachIndexed { i, g ->
            economy.setBalance(uuid, g, 100.0 * (i + 1))
        }
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    @Test
    @DisplayName("the service reads and writes the held group's balance")
    fun serviceUsesHeldGroup() {
        assertEquals("arena", economy.currentGroupOf(player))
        assertEquals(200.0, economy.getBalance(player))
        assertTrue(economy.deposit(player, 5.0))
        assertEquals(205.0, economy.getBalance(uuid, "arena"))
        assertTrue(economy.withdraw(player, 5.0))
        assertTrue(economy.has(player, 200.0))
        assertEquals(100.0, economy.getBalance(uuid, "survival"), "the world's group is untouched")
    }

    @Test
    @DisplayName("before the join load assigned a group, the group resolved for the player (conditions included) is used")
    fun serviceFallsBackToPlayerGroup() {
        held = null
        assertEquals("vip", economy.currentGroupOf(player))
        assertEquals(300.0, economy.getBalance(player))
    }

    @Test
    @DisplayName("Vault reads and writes the held group's balance for an online player")
    fun vaultUsesHeldGroup() {
        assertEquals(200.0, vault.getBalance(offline))
        assertTrue(vault.depositPlayer(offline, 10.0).transactionSuccess())
        assertEquals(210.0, economy.getBalance(uuid, "arena"))
        assertTrue(vault.withdrawPlayer(offline, 10.0).transactionSuccess())
        assertEquals(200.0, economy.getBalance(uuid, "arena"))
        assertEquals(100.0, economy.getBalance(uuid, "survival"))
    }

    @Test
    @DisplayName("Vault's world variants: the held group in the player's own world, the player's group in another")
    fun vaultWorldVariants() {
        assertEquals(200.0, vault.getBalance(offline, "world"))
        assertEquals(500.0, vault.getBalance(offline, "world_nether"))
        assertTrue(vault.depositPlayer(offline, "world_nether", 1.0).transactionSuccess())
        assertEquals(501.0, economy.getBalance(uuid, "vip_nether"))

        val gone = mockk<OfflinePlayer> { every { uniqueId } returns uuid; every { this@mockk.player } returns null }
        assertEquals(400.0, vault.getBalance(gone, "world_nether"), "offline: the world's group")
        assertEquals(100.0, vault.getBalance(gone), "offline without a world: the default group")
    }
}
