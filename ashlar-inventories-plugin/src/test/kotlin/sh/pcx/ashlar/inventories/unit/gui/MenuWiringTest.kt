package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.Runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.menu.BackupManagerGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ConditionalGroupsGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.EconomyOverviewGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ExportToolGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.GroupEditorGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ImportWizardGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ItemRestrictionsGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.LockManagerGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.MainMenuGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SharedSlotsEditorGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.StatisticsDashboardGUI
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.testsupport.useRealMessages

/** The admin tool menus are reachable: a button in the main menu or the group editor opens each. */
@DisplayName("Menus opened from the main menu and the group editor")
class MenuWiringTest {

    private lateinit var server: ServerMock
    private lateinit var admin: PlayerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val guiManager = mockk<GUIManager>(relaxed = true)

    /** Verifies that one [T] was opened for a player. */
    private inline fun <reified T : AbstractGUI> openedFor(): (Player) -> Unit =
        { p -> verify(exactly = 1) { anyConstructed<T>().open(p) } }

    private inline fun <reified T : AbstractGUI> stub() {
        mockkConstructor(T::class)
        every { anyConstructed<T>().open(any()) } just Runs
    }

    private val opened: Map<String, (Player) -> Unit> = mapOf(
        "LockManagerGUI" to openedFor<LockManagerGUI>(),
        "EconomyOverviewGUI" to openedFor<EconomyOverviewGUI>(),
        "StatisticsDashboardGUI" to openedFor<StatisticsDashboardGUI>(),
        "BackupManagerGUI" to openedFor<BackupManagerGUI>(),
        "ImportWizardGUI" to openedFor<ImportWizardGUI>(),
        "ExportToolGUI" to openedFor<ExportToolGUI>(),
        "SharedSlotsEditorGUI" to openedFor<SharedSlotsEditorGUI>(),
        "ConditionalGroupsGUI" to openedFor<ConditionalGroupsGUI>(),
        "ItemRestrictionsGUI" to openedFor<ItemRestrictionsGUI>(),
    )

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        admin = server.addPlayer()
        admin.isOp = true
        every { plugin.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.guiManager } returns guiManager
        plugin.useRealMessages()
        val group = Group(name = "survival", worlds = setOf("world"))
        every { plugin.serviceManager.groupService.getGroup("survival") } returns group
        stub<LockManagerGUI>()
        stub<EconomyOverviewGUI>()
        stub<StatisticsDashboardGUI>()
        stub<BackupManagerGUI>()
        stub<ImportWizardGUI>()
        stub<ExportToolGUI>()
        stub<SharedSlotsEditorGUI>()
        stub<ConditionalGroupsGUI>()
        stub<ItemRestrictionsGUI>()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        MockBukkit.unmock()
    }

    private fun click(gui: AbstractGUI, name: String, player: Player = admin) {
        val inventory = gui.createInventory(player)
        val slot = (0 until gui.size).firstOrNull { slot ->
            val meta = inventory.getItem(slot)?.itemMeta ?: return@firstOrNull false
            meta.hasDisplayName() && PlainTextComponentSerializer.plainText().serialize(meta.displayName()!!) == name
        } ?: error("no '$name' button")
        val event = mockk<InventoryClickEvent>(relaxed = true) {
            every { rawSlot } returns slot
            every { whoClicked } returns player
        }
        gui.onClick(event)
    }

    @ParameterizedTest
    @CsvSource(
        "Lock Manager, LockManagerGUI",
        "Economy Overview, EconomyOverviewGUI",
        "Statistics, StatisticsDashboardGUI",
        "Backups, BackupManagerGUI",
        "Import, ImportWizardGUI",
        "Export, ExportToolGUI",
        "Shared Slots, SharedSlotsEditorGUI",
    )
    fun `a main menu button opens its menu`(button: String, menu: String) {
        click(MainMenuGUI(plugin), button)
        opened.getValue(menu)(admin)
    }

    @Test
    fun `a main menu button is refused without its permission`() {
        val member = server.addPlayer()
        click(MainMenuGUI(plugin), "Lock Manager", member)
        verify(exactly = 0) { anyConstructed<LockManagerGUI>().open(any()) }
        assertTrue(member.nextMessage().orEmpty().contains("permission"))
    }

    @ParameterizedTest
    @CsvSource("Conditions, ConditionalGroupsGUI", "Item Restrictions, ItemRestrictionsGUI")
    fun `a group editor button opens the group's menu`(button: String, menu: String) {
        click(GroupEditorGUI(plugin, "survival"), button)
        opened.getValue(menu)(admin)
    }
}
