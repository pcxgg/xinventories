package sh.pcx.ashlar.inventories.unit.economy

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import net.milkbowl.vault.economy.Economy
import net.milkbowl.vault.economy.EconomyResponse
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginManager
import org.bukkit.plugin.RegisteredServiceProvider
import org.bukkit.plugin.ServicesManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/**
 * `separate-economy: false` in groups.yml: the group has no balance of its own and uses the
 * server's economy plugin balance, shared with every other group that sets it, while groups with
 * `separate-economy: true` keep their own.
 */
@DisplayName("separate-economy: false shares the economy plugin's balance")
class EconomySharedBalanceTest {

    private val uuid = UUID.fromString("00000000-0000-0000-0000-0000000000e2")
    private lateinit var economy: EconomyService
    private var serverBalance = 50.0

    private fun group(name: String, separate: Boolean) = mockk<Group> {
        every { this@mockk.name } returns name
        every { parent } returns null
        every { settings } returns GroupSettings(separateEconomy = separate)
    }

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("EconomySharedBalanceTest"), false)
        val wrapped = mockk<Economy> {
            every { name } returns "Wrapped"
            every { getBalance(any<OfflinePlayer>()) } answers { serverBalance }
            every { depositPlayer(any<OfflinePlayer>(), any<Double>()) } answers {
                serverBalance += secondArg<Double>()
                EconomyResponse(secondArg(), serverBalance, EconomyResponse.ResponseType.SUCCESS, null)
            }
            every { withdrawPlayer(any<OfflinePlayer>(), any<Double>()) } answers {
                serverBalance -= secondArg<Double>()
                EconomyResponse(secondArg(), serverBalance, EconomyResponse.ResponseType.SUCCESS, null)
            }
        }
        val registration = mockk<RegisteredServiceProvider<Economy>> { every { provider } returns wrapped }
        val servicesManager = mockk<ServicesManager> { every { getRegistration(Economy::class.java) } returns registration }
        val pluginManager = mockk<PluginManager>(relaxed = true) {
            every { getPlugin(any()) } returns null
            every { getPlugin("Vault") } returns mockk<Plugin>()
        }
        val offline = mockk<OfflinePlayer> { every { uniqueId } returns uuid }
        mockkStatic(Bukkit::class)
        every { Bukkit.getPluginManager() } returns pluginManager
        every { Bukkit.getServicesManager() } returns servicesManager
        every { Bukkit.getOfflinePlayer(uuid) } returns offline

        val groups = listOf(group("survival", true), group("creative", false), group("minigames", false))
        val groupService = mockk<GroupService> {
            every { membership } returns sh.pcx.ashlar.inventories.internal.service.WorldMembership(null)
            every { getAllGroups() } returns groups
            every { getGroup(any()) } answers { groups.firstOrNull { it.name == firstArg<String>() } }
        }
        val configManager = mockk<ConfigManager> { every { mainConfig } returns MainConfig() }
        val plugin = mockk<MockedPlugin> { every { this@mockk.configManager } returns configManager }
        val storage = mockk<StorageService>(relaxed = true)

        economy = EconomyService(plugin, storage, groupService, { null }) { block -> kotlinx.coroutines.runBlocking { block() } }
        economy.initialize()
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    @Test
    @DisplayName("groups with separate-economy: false read and write one shared balance")
    fun sharedGroupsUseOneBalance() {
        assertEquals(50.0, economy.getBalance(uuid, "creative"))
        assertTrue(economy.deposit(uuid, "creative", 25.0))
        assertEquals(75.0, economy.getBalance(uuid, "minigames"), "the other shared group sees the deposit")
        assertEquals(EconomyService.WithdrawResult.SUCCESS, economy.withdraw(uuid, "minigames", 5.0))
        assertEquals(70.0, serverBalance)
        assertFalse(economy.hasGroupEconomy("creative"))
    }

    @Test
    @DisplayName("a group with its own balance is not touched by the shared one")
    fun separateGroupKeepsItsOwn() {
        assertTrue(economy.setBalance(uuid, "survival", 10.0))
        assertTrue(economy.deposit(uuid, "creative", 5.0))
        assertEquals(10.0, economy.getBalance(uuid, "survival"))
        assertEquals(55.0, serverBalance)
        assertTrue(economy.hasGroupEconomy("survival"))
    }

    @Test
    @DisplayName("a transfer moves money between a group's own balance and the shared one")
    fun transferBetweenOwnAndShared() {
        economy.setBalance(uuid, "survival", 30.0)
        assertTrue(economy.transfer(uuid, "survival", "creative", 20.0))
        assertEquals(10.0, economy.getBalance(uuid, "survival"))
        assertEquals(70.0, serverBalance)
        assertTrue(economy.transfer(uuid, "creative", "minigames", 5.0), "same balance: nothing moves")
        assertEquals(70.0, serverBalance)
    }
}
