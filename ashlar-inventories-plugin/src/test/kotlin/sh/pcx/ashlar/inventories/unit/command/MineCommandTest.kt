package sh.pcx.ashlar.inventories.unit.command

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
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
import sh.pcx.ashlar.inventories.internal.command.subcommand.MineCommand
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SelfServiceConfig
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SelfViewGUI
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.DeathRestoreService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Logger

@DisplayName("/ashinv mine")
class MineCommandTest {

    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val messages = mockk<MessageService>(relaxed = true)
    private val storage = mockk<sh.pcx.ashlar.inventories.internal.service.StorageService>(relaxed = true)
    private val sent = mutableListOf<String>()
    private val opened = mutableListOf<AbstractGUI>()
    private var config = MainConfig(selfService = SelfServiceConfig(viewEnabled = true))

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("MineCommandTest"), false)
        player = server.addPlayer()
        player.gameMode = GameMode.SURVIVAL
        every { messages.send(any(), any(), *anyVararg()) } answers { sent += secondArg<String>() }
        every { plugin.serviceManager.messageService } returns messages
        every { plugin.serviceManager.storageService } returns storage
        every { plugin.configManager.mainConfig } answers { config }
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.serviceManager.groupService.getGroup("creative") } returns Group("creative")
        every { plugin.serviceManager.groupService.getGroup("nope") } returns null
        every { plugin.serviceManager.inventoryService.getCurrentGroup(any()) } returns "survival"
        every { plugin.guiManager.open(any(), any()) } answers { opened += secondArg<AbstractGUI>() }
        coEvery { storage.loadPlayerDataResult(any(), "creative", any()) } returns
            LoadResult.Found(PlayerData(player.uniqueId, player.name, "creative", GameMode.SURVIVAL).apply {
                mainInventory[0] = ItemStack(Material.DIAMOND)
            })
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    private fun run(vararg args: String) = runBlocking { MineCommand().execute(plugin, player, arrayOf(*args)) }

    @Test
    fun `view opens the read-only menu of another group`() {
        run("view", "creative")
        assertEquals(1, opened.size)
        assertEquals(SelfViewGUI::class, opened.single()::class)
    }

    @Test
    fun `view is refused when off, for the current group, unknown groups and in creative`() {
        config = MainConfig()
        run("view", "creative")
        assertEquals("self-service-disabled", sent.last())

        config = MainConfig(selfService = SelfServiceConfig(viewEnabled = true))
        every { plugin.serviceManager.inventoryService.getCurrentGroup(any()) } returns "creative"
        run("view", "creative")
        assertEquals("self-view-current", sent.last())

        every { plugin.serviceManager.inventoryService.getCurrentGroup(any()) } returns "survival"
        run("view", "nope")
        assertEquals("group-not-found", sent.last())

        player.gameMode = GameMode.CREATIVE
        run("view", "creative")
        assertEquals("self-view-creative", sent.last())
        assertEquals(0, opened.size)
        coVerify(exactly = 0) { storage.loadPlayerDataResult(any(), any(), any()) }
    }

    @Test
    fun `an unreadable or empty group is reported instead of opening`() {
        coEvery { storage.loadPlayerDataResult(any(), "creative", any()) } returns
            LoadResult.Failed(IllegalStateException("broken"))
        run("view", "creative")
        assertEquals("self-view-unreadable", sent.last())
        coEvery { storage.loadPlayerDataResult(any(), "creative", any()) } returns LoadResult.Missing
        run("view", "creative")
        assertEquals("self-view-empty", sent.last())
        assertEquals(0, opened.size)
    }

    @Test
    fun `death needs its own permission and reports the outcome`() {
        run("death")
        assertEquals("no-permission", sent.last())
        player.addAttachment(MockBukkit.createMockPlugin(), DeathRestoreService.PERMISSION, true)
        every { plugin.serviceManager.deathRestoreService.restore(player) } returns
            DeathRestoreService.Outcome(DeathRestoreService.Result.COOLDOWN, "12")
        run("death")
        assertEquals("self-death-cooldown", sent.last())
        verify { messages.send(player, "self-death-cooldown", "seconds" to "12") }
    }
}
