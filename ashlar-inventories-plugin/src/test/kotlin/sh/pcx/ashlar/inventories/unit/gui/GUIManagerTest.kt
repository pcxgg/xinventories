package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bukkit.Material
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIItemBuilder
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.Words
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import sh.pcx.mortar.bukkit.menus.BukkitMenus
import sh.pcx.mortar.menus.CloseReason
import sh.pcx.mortar.menus.SlotClick
import sh.pcx.mortar.menus.plan.ChestPlan
import sh.pcx.mortar.menus.plan.PlanEvent
import sh.pcx.mortar.menus.plan.RenderPlan
import sh.pcx.mortar.menus.runtime.SessionCore
import sh.pcx.mortar.menus.plan.PlanListener

/** One Mortar session per player, from menu to menu, and which of its clicks press a button. */
@DisplayName("GUIManager")
class GUIManagerTest {

    private lateinit var server: ServerMock
    private lateinit var player: PlayerMock
    private lateinit var manager: GUIManager
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val menus = mockk<BukkitMenus>(relaxed = true)
    private val shown = mutableListOf<Pair<RenderPlan, PlanListener>>()
    private var sessionOpen = true
    private val session = mockk<SessionCore>(relaxed = true) {
        every { open() } answers { sessionOpen }
        every { show(any(), any()) } answers { shown += firstArg<RenderPlan>() to secondArg<PlanListener>() }
    }

    private class TestGUI(plugin: MockedPlugin, name: String) : AbstractGUI(plugin, Words.plain(name), 27) {
        val pressed = mutableListOf<SlotClick>()
        var closed = 0

        init {
            setItem(13, GUIItemBuilder(Material.DIAMOND).onClick { pressed += it.click }.build())
            setItem(14, GUIItemBuilder(Material.PAPER).build())
        }

        override fun onClose(player: Player) {
            closed++
        }
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        player = server.addPlayer()
        plugin.useRealMessages()
        every { plugin.scheduler.isOwnedByCurrentThread(any<org.bukkit.entity.Entity>()) } returns true
        every { menus.sessions().begin(player.uniqueId) } returns session
        manager = GUIManager(plugin) { menus }
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    @Test
    fun `a menu is drawn whole, and only its buttons can be pressed`() {
        manager.open(player, TestGUI(plugin, "First"))
        val plan = shown.single().first as ChestPlan
        assertEquals(3, plan.rows())
        assertEquals((0 until 27).toSet(), plan.icons().keys)
        assertEquals(setOf(13), plan.clickable())
    }

    @Test
    fun `the next menu takes the place of the one before in the same session`() {
        val first = TestGUI(plugin, "First")
        val second = TestGUI(plugin, "Second")
        manager.open(player, first)
        manager.open(player, second)
        assertEquals(2, shown.size)
        assertEquals(1, first.closed)
        assertEquals(0, second.closed)
        assertSame(second, manager.getOpenGUI(player))
        verify(exactly = 1) { menus.sessions().begin(player.uniqueId) }
        verify(exactly = 0) { session.close(any()) }
    }

    @Test
    fun `only the two mouse buttons press, with or without shift`() {
        val gui = TestGUI(plugin, "First")
        SlotClick.entries.forEach { gui.press(player, 13, it) }
        assertEquals(setOf(SlotClick.LEFT, SlotClick.RIGHT, SlotClick.SHIFT_LEFT, SlotClick.SHIFT_RIGHT), gui.pressed.toSet())
        assertEquals(4, gui.pressed.size)
    }

    @Test
    fun `a closed menu is told once and forgotten, and the next one gets a new session`() {
        val gui = TestGUI(plugin, "First")
        manager.open(player, gui)
        val closed = mockk<PlanEvent.Closed>(relaxed = true)
        shown.single().second.on(closed)
        shown.single().second.on(closed)
        assertEquals(1, gui.closed)
        assertNull(manager.getOpenGUI(player))
        sessionOpen = false
        manager.open(player, gui)
        verify(exactly = 2) { menus.sessions().begin(player.uniqueId) }
    }

    @Test
    fun `close asks Mortar to close the menu`() {
        manager.open(player, TestGUI(plugin, "First"))
        manager.close(player)
        verify { session.close(CloseReason.PLUGIN) }
    }
}
