package sh.pcx.ashlar.inventories.unit.economy

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import net.milkbowl.vault.economy.EconomyResponse
import org.bukkit.Bukkit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.integration.XInventoriesEconomyProvider
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService

/** Vault's name-based methods never act on a player the server does not know. */
class EconomyProviderNameLookupTest {

    private val economy = mockk<EconomyService>(relaxed = true)
    private val bridge = mockk<PlatformBridge>(relaxed = true)
    private lateinit var provider: XInventoriesEconomyProvider

    @BeforeEach
    fun setUp() {
        mockkStatic(Bukkit::class)
        every { Bukkit.getPlayerExact(any()) } returns null
        every { bridge.cachedOfflinePlayer(any()) } returns null
        ServerPlatform.override(bridge)
        provider = XInventoriesEconomyProvider(mockk<PluginContext>(relaxed = true), economy, mockk<GroupService>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        ServerPlatform.override(null)
        unmockkStatic(Bukkit::class)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `an unknown name has no account and its balance is not changed`() {
        assertFalse(provider.hasAccount("Nobody"))
        assertEquals(0.0, provider.getBalance("Nobody"))
        assertEquals(EconomyResponse.ResponseType.FAILURE, provider.depositPlayer("Nobody", 10.0).type)
        assertEquals(EconomyResponse.ResponseType.FAILURE, provider.withdrawPlayer("Nobody", "world", 10.0).type)

        verify(exactly = 0) { economy.deposit(any<java.util.UUID>(), any<String>(), any<Double>()) }
        verify(exactly = 0) { economy.withdraw(any<java.util.UUID>(), any<String>(), any<Double>()) }
        verify(exactly = 0) { Bukkit.getOfflinePlayer(any<String>()) }
    }
}
