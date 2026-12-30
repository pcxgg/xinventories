package sh.pcx.ashlar.inventories.unit.economy

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.PluginManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.integration.XInventoriesEconomyProvider
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.EconomyService.WithdrawResult
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.UUID
import java.util.logging.Logger

/**
 * The synchronous balance calls (Vault's, on the server thread) never wait for storage.
 *
 * Background reads are queued here and run when the test says, so the test sees the state while a
 * read is still outstanding. The stored balance of the player in "survival" is 100.
 */
@DisplayName("Balances are read without blocking the caller")
class EconomyNonBlockingTest {

    private val uuid = UUID.fromString("00000000-0000-0000-0000-0000000000e2")
    private val group = "survival"
    private val queued = mutableListOf<suspend () -> Unit>()
    private lateinit var storage: StorageService
    private lateinit var economy: EconomyService
    private lateinit var vault: XInventoriesEconomyProvider
    private lateinit var offline: OfflinePlayer

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("EconomyNonBlockingTest"), false)
        val pluginManager = mockk<PluginManager>(relaxed = true) { every { getPlugin(any()) } returns null }
        mockkStatic(Bukkit::class)
        every { Bukkit.getPluginManager() } returns pluginManager
        every { Bukkit.getOfflinePlayer(any<UUID>()) } answers { mockk { every { name } returns "Someone" } }

        storage = mockk(relaxed = true)
        coEvery { storage.loadPlayerDataForUpdate(uuid, group, null) } answers {
            PlayerData(uuid, "Someone", group, GameMode.SURVIVAL).apply { balances[group] = 100.0 }
        }
        coEvery { storage.loadPlayerDataForUpdate(uuid, "other", null) } returns null
        coEvery { storage.savePlayerDataImmediate(any()) } returns true

        val survival = mockk<Group> { every { name } returns group }
        val groupService = mockk<GroupService> {
            every { membership } returns sh.pcx.ashlar.inventories.internal.service.WorldMembership(null)
            every { getDefaultGroup() } returns survival
            every { getAllGroups() } returns listOf(survival)
            every { getGroup(any()) } returns null
        }
        val configManager = mockk<ConfigManager> { every { mainConfig } returns MainConfig() }
        val plugin = mockk<MockedPlugin> { every { this@mockk.configManager } returns configManager }

        economy = EconomyService(plugin, storage, groupService, { null }) { block -> queued += block }
        economy.initialize()
        vault = XInventoriesEconomyProvider(plugin, economy, groupService)
        offline = mockk { every { uniqueId } returns uuid; every { player } returns null }
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun runQueued() = runBlocking {
        while (queued.isNotEmpty()) queued.removeAt(0).invoke()
    }

    @Test
    @DisplayName("an unread balance answers 0 at once, starts one read, and is exact after it")
    fun uncachedReadsInBackground() {
        assertEquals(0.0, economy.getBalance(uuid, group))
        assertEquals(0.0, vault.getBalance(offline))
        assertEquals(1, queued.size, "one background read, however often it was asked for")
        coVerify(exactly = 0) { storage.loadPlayerDataForUpdate(any(), any(), any()) }

        runQueued()

        assertTrue(economy.isLoaded(uuid, group))
        assertEquals(100.0, economy.getBalance(uuid, group))
        assertEquals(100.0, vault.getBalance(offline))
    }

    @Test
    @DisplayName("a deposit to an unread balance is added to the stored balance, not written over it")
    fun depositWhileUnread() = runBlocking {
        assertTrue(vault.depositPlayer(offline, 25.0).transactionSuccess())
        assertEquals(25.0, economy.getBalance(uuid, group), "last known (none) plus the deposit meanwhile")

        runQueued()
        assertEquals(125.0, economy.getBalance(uuid, group))

        economy.savePendingChanges()
        coVerify { storage.savePlayerDataImmediate(match { it.balances[group] == 125.0 }) }
    }

    @Test
    @DisplayName("a withdrawal from an unread balance fails with 'try again' and succeeds after the read")
    fun withdrawWhileUnread() {
        val response = vault.withdrawPlayer(offline, 30.0)
        assertFalse(response.transactionSuccess())
        assertTrue(response.errorMessage.contains("loading"), response.errorMessage)
        assertEquals(WithdrawResult.NOT_LOADED, economy.withdraw(uuid, group, 30.0))

        runQueued()
        assertTrue(vault.withdrawPlayer(offline, 30.0).transactionSuccess())
        assertEquals(70.0, economy.getBalance(uuid, group))
        assertEquals(WithdrawResult.INSUFFICIENT_FUNDS, economy.withdraw(uuid, group, 1000.0))
    }

    @Test
    @DisplayName("a transfer needs the source balance read; the destination gets the amount once read")
    fun transferWhileUnread() {
        assertFalse(economy.transfer(uuid, group, "other", 10.0))
        runQueued()
        assertTrue(economy.transfer(uuid, group, "other", 10.0))
        assertEquals(90.0, economy.getBalance(uuid, group))
        assertEquals(10.0, economy.getBalance(uuid, "other"))
        runQueued()
        assertEquals(10.0, economy.getBalance(uuid, "other"))
    }

    @Test
    @DisplayName("a balance set while the read is outstanding wins over the stored one")
    fun setWinsOverRead() {
        economy.getBalance(uuid, group)
        economy.setBalance(uuid, group, 7.0)
        runQueued()
        assertEquals(7.0, economy.getBalance(uuid, group))
    }

    @Test
    @DisplayName("after the cache is cleared the last known balance answers while it is read again")
    fun lastKnownAfterClear() = runBlocking {
        economy.setBalance(uuid, group, 55.0)
        economy.savePendingChanges()
        economy.clearCache()

        assertEquals(55.0, economy.getBalance(uuid, group))
        assertEquals(1, queued.size)
    }

    @Test
    @DisplayName("saving applies deposits still waiting for their balance")
    fun saveAppliesWaitingDeposits() = runBlocking {
        economy.deposit(uuid, group, 5.0)
        queued.clear() // the background read never ran (say, the server is stopping)

        economy.savePendingChanges()
        coVerify { storage.savePlayerDataImmediate(match { it.balances[group] == 105.0 }) }
    }
}
