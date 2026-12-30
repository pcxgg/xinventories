package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.addSavingPlayer
import sh.pcx.ashlar.inventories.internal.gui.EditorSession
import sh.pcx.ashlar.inventories.internal.gui.Editors
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.menu.InventoryEditorGUI
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.PlayerSwitchGuard
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import java.util.UUID
import java.util.logging.Logger

/** Diamonds and dirt are counted across the admin, the stored record, the target and the ground: never one more or less. */
@DisplayName("Inventory editor")
class InventoryEditorGUITest {

    private lateinit var server: ServerMock
    private lateinit var admin: PlayerMock
    private lateinit var editors: Editors
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val inventories = mockk<InventoryService>(relaxed = true)
    private val storage = mockk<StorageService>(relaxed = true)
    private val guard = PlayerSwitchGuard()
    private val targetId = UUID.randomUUID()
    private lateinit var record: PlayerData

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("InventoryEditorGUITest"), false)
        admin = server.addSavingPlayer()
        record = PlayerData(targetId, "Alex", "nether", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.DIAMOND, 16)
            armorInventory[3] = ItemStack(Material.DIAMOND_HELMET)
            level = 7
        }
        plugin.useRealMessages()
        every { plugin.plugin } returns MockBukkit.createMockPlugin()
        every { plugin.scope } returns CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.scheduler.runForEntity(any(), any(), any()) } answers { thirdArg<Runnable>().run(); mockk(relaxed = true) }
        every { plugin.serviceManager.inventoryService } returns inventories
        every { plugin.serviceManager.storageService } returns storage
        every { plugin.serviceManager.syncService } returns null
        every { inventories.switchGuard } returns guard
        every { inventories.hasBypass(any<org.bukkit.entity.Player>(), any()) } returns false
        every { inventories.getCurrentGroup(any()) } returns "survival"
        every { storage.storageGameMode(any(), any()) } returns null
        coEvery { storage.loadPlayerDataResult(targetId, "nether", any()) } answers { LoadResult.Found(record) }
        // As the real one: a copy to change, which counts once it is saved.
        coEvery { storage.loadPlayerDataForUpdate(targetId, "nether", any()) } answers { record.copy() }
        coEvery { storage.savePlayerDataImmediate(any()) } answers { record = firstArg(); true }
        every { plugin.storageDispatcher } returns sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher(1)
        editors = Editors(plugin)
        val manager = mockk<GUIManager>(relaxed = true) { every { editors } returns this@InventoryEditorGUITest.editors }
        every { plugin.guiManager } returns manager
        server.pluginManager.registerEvents(editors, MockBukkit.createMockPlugin())
    }

    @AfterEach
    fun tearDown() {
        (plugin.storageDispatcher as sh.pcx.ashlar.inventories.internal.util.AsyncStorageDispatcher).shutdown()
        MockBukkit.unmock()
    }

    private fun edit(by: PlayerMock = admin, id: UUID = targetId): EditorSession? {
        InventoryEditorGUI(plugin, id, "Alex", "nether").open(by)
        eventually { by.openInventory.topInventory?.holder is EditorSession || !guard.isBusy(id) }
        return editors.of(by)
    }

    private fun eventually(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!what()) {
            assertTrue(System.currentTimeMillis() < end, "did not happen")
            Thread.sleep(5)
        }
    }

    private fun close(session: EditorSession) {
        admin.closeInventory()
        eventually { session.done.isCompleted }
    }

    private fun PlayerMock.has(material: Material) =
        (inventory.contents.toList() + itemOnCursor).filterNotNull().filter { it.type == material }.sumOf { it.amount }

    private fun stored(material: Material) = record.mainInventory.values.filter { it.type == material }.sumOf { it.amount }
    private fun onGround(material: Material) =
        admin.world.entities.filterIsInstance<Item>().filter { it.itemStack.type == material }.sumOf { it.itemStack.amount }

    /** What a click that picks up all of [slot] and puts it into the admin's inventory leaves. */
    private fun take(session: EditorSession, slot: Int = 0) {
        val item = session.inventory.getItem(slot)!!
        session.inventory.setItem(slot, null)
        admin.inventory.addItem(item.clone())
    }

    @Test
    fun `taking and putting items is saved on close, and nothing else of the record changes`() {
        admin.inventory.setItem(3, ItemStack(Material.DIRT, 10))
        val session = edit()!!
        take(session)
        admin.inventory.setItem(3, null)
        session.inventory.setItem(20, ItemStack(Material.DIRT, 10))
        close(session)

        assertEquals(16, admin.has(Material.DIAMOND))
        assertEquals(mapOf(20 to ItemStack(Material.DIRT, 10)), record.mainInventory)
        assertEquals(Material.DIAMOND_HELMET, record.armorInventory[3]!!.type)
        assertEquals(7, record.level)
        coVerify(exactly = 1) { storage.savePlayerDataImmediate(record) }
        assertNull(editors.of(admin))
    }

    @Test
    fun `opening and closing writes nothing`() {
        close(edit()!!)
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }
    }

    @Test
    fun `a record that changed meanwhile is not overwritten, and the admin gives back what they took`() {
        admin.inventory.setItem(3, ItemStack(Material.DIRT, 10))
        val session = edit()!!
        take(session)
        admin.inventory.setItem(3, null)
        session.inventory.setItem(20, ItemStack(Material.DIRT, 10))
        record.mainInventory[0] = ItemStack(Material.DIAMOND, 5)
        close(session)

        assertEquals(5, stored(Material.DIAMOND))
        assertEquals(0, admin.has(Material.DIAMOND))
        assertEquals(10, admin.has(Material.DIRT))
        assertEquals(0, stored(Material.DIRT))
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }
    }

    @Test
    fun `a change of another slot meanwhile is kept`() {
        val session = edit()!!
        take(session)
        record.mainInventory[9] = ItemStack(Material.EMERALD, 2)
        close(session)
        assertEquals(mapOf(9 to ItemStack(Material.EMERALD, 2)), record.mainInventory)
        assertEquals(16, admin.has(Material.DIAMOND))
    }

    @Test
    fun `storage being away on close undoes the edit`() {
        val session = edit()!!
        take(session)
        every { storage.requireAvailable() } throws StorageUnavailableException("away")
        close(session)
        assertEquals(16, stored(Material.DIAMOND))
        assertEquals(0, admin.has(Material.DIAMOND))
    }

    @Test
    fun `a quit before the save undoes it, and the save that comes later writes nothing`() {
        val session = edit()!!
        take(session)
        val held = CompletableDeferred<Unit>()
        Thread { runBlocking { guard.withLock(targetId) { held.await() } } }.start()
        eventually { guard.isBusy(targetId) }
        admin.closeInventory()
        session.interrupt()
        assertEquals(0, admin.has(Material.DIAMOND))
        held.complete(Unit)
        eventually { !guard.isBusy(targetId) }
        assertEquals(16, stored(Material.DIAMOND))
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }
    }

    @Test
    fun `a death undoes the edit in the drops`() {
        admin.inventory.setItem(3, ItemStack(Material.DIRT, 10))
        val session = edit()!!
        session.inventory.setItem(20, admin.inventory.getItem(3)!!.clone())
        admin.inventory.setItem(3, null)
        val drops = mutableListOf(ItemStack(Material.DIAMOND, 10), ItemStack(Material.BREAD, 1), ItemStack(Material.DIAMOND, 6))
        session.inventory.setItem(0, null)
        session.interrupt(drops)
        assertEquals(listOf(ItemStack(Material.BREAD, 1), ItemStack(Material.DIRT, 10)), drops)
        assertEquals(16, stored(Material.DIAMOND))
    }

    @Test
    fun `the plugin's stop undoes what is not saved`() {
        val session = edit()!!
        take(session)
        editors.stop()
        assertEquals(0, admin.has(Material.DIAMOND))
        assertEquals(16, stored(Material.DIAMOND))
        assertTrue(session.done.isCompleted)
    }

    @Test
    fun `an item on the cursor when the editor closes goes to the admin`() {
        val session = edit()!!
        admin.setItemOnCursor(session.inventory.getItem(0)!!.clone())
        session.inventory.setItem(0, null)
        close(session)
        assertEquals(16, admin.has(Material.DIAMOND))
        assertEquals(0, stored(Material.DIAMOND))
        assertEquals(0, onGround(Material.DIAMOND))
    }

    @Test
    fun `an item on the cursor goes back into the editor when the admin has no room`() {
        val session = edit()!!
        for (slot in 0..35) admin.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        admin.setItemOnCursor(session.inventory.getItem(0)!!.clone())
        session.inventory.setItem(0, null)
        close(session)
        assertEquals(0, admin.has(Material.DIAMOND))
        assertEquals(16, stored(Material.DIAMOND))
    }

    @Test
    fun `with no room anywhere for the item on the cursor the edit is undone`() {
        for (slot in 1..35) record.mainInventory[slot] = ItemStack(Material.STONE, 64)
        val session = edit()!!
        // Swapped the diamonds for their own dirt, then a /give filled the slot the dirt came from.
        admin.setItemOnCursor(session.inventory.getItem(0)!!.clone())
        session.inventory.setItem(0, ItemStack(Material.DIRT, 10))
        for (slot in 0..35) admin.inventory.setItem(slot, ItemStack(Material.STONE, 64))
        close(session)
        assertNull(editors.of(admin))
        assertEquals(16, stored(Material.DIAMOND))
        assertEquals(0, admin.has(Material.DIAMOND) + onGround(Material.DIAMOND))
        assertEquals(10, admin.has(Material.DIRT) + onGround(Material.DIRT))
        assertEquals(0, stored(Material.DIRT))
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }
    }

    @Test
    fun `a target who carries the inventory gets the change at once, and only while the slot is as it was shown`() {
        val target = server.addSavingPlayer()
        target.inventory.setItem(0, ItemStack(Material.DIAMOND, 16))
        every { inventories.getCurrentGroup(target) } returns "nether"
        every { inventories.capturePlayerData(target, any()) } answers {
            PlayerData(target.uniqueId, target.name, "nether", GameMode.SURVIVAL).apply {
                target.inventory.getItem(0)?.let { mainInventory[0] = it.clone() }
            }
        }
        val first = edit(id = target.uniqueId)!!
        take(first)
        close(first)
        assertEquals(0, target.has(Material.DIAMOND))
        assertEquals(16, admin.has(Material.DIAMOND))
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }

        target.inventory.setItem(0, ItemStack(Material.DIAMOND, 4))
        admin.inventory.clear()
        val second = edit(id = target.uniqueId)!!
        take(second)
        target.inventory.setItem(0, ItemStack(Material.DIAMOND, 3)) // they used one
        close(second)
        assertEquals(3, target.has(Material.DIAMOND))
        assertEquals(0, admin.has(Material.DIAMOND))
    }

    @Test
    fun `one editor for each player, and nobody edits the inventory they carry`() {
        assertNotNull(edit())
        val other = server.addSavingPlayer()
        assertNull(edit(other))
        assertFalse(other.openInventory.topInventory?.holder is EditorSession)

        every { inventories.getCurrentGroup(other) } returns "nether"
        every { inventories.capturePlayerData(other, any()) } returns PlayerData(other.uniqueId, other.name, "nether", GameMode.SURVIVAL)
        assertNull(edit(other, other.uniqueId))
    }

    @Test
    fun `clearing needs a shift-click, and undone it gives the stored items back`() {
        val session = edit()!!
        fun click(type: ClickType) = InventoryClickEvent(
            admin.openInventory, InventoryType.SlotType.CONTAINER, 47, type, InventoryAction.PICKUP_ALL
        ).also { editors.onClick(it) }
        assertTrue(click(ClickType.LEFT).isCancelled)
        assertEquals(16, session.inventory.getItem(0)!!.amount)
        click(ClickType.SHIFT_LEFT)
        assertNull(session.inventory.getItem(0))
        editors.stop()
        assertEquals(0, admin.has(Material.DIAMOND))
        assertEquals(16, stored(Material.DIAMOND))
    }

    @Test
    fun `clicks move real items only, and nothing leaves by a drop, a double click or a copy`() {
        val session = edit()!!
        fun cancelled(slot: Int, action: InventoryAction, click: ClickType = ClickType.LEFT): Boolean {
            val event = InventoryClickEvent(admin.openInventory, InventoryType.SlotType.CONTAINER, slot, click, action)
            editors.onClick(event)
            return event.isCancelled
        }
        assertFalse(cancelled(0, InventoryAction.PICKUP_ALL))
        assertFalse(cancelled(0, InventoryAction.MOVE_TO_OTHER_INVENTORY, ClickType.SHIFT_LEFT))
        assertFalse(cancelled(60, InventoryAction.MOVE_TO_OTHER_INVENTORY, ClickType.SHIFT_LEFT))
        for (slot in listOf(0, 60)) {
            for (action in listOf(InventoryAction.COLLECT_TO_CURSOR, InventoryAction.CLONE_STACK, InventoryAction.DROP_ALL_SLOT, InventoryAction.DROP_ONE_SLOT)) {
                assertTrue(cancelled(slot, action), "$action on $slot")
            }
        }
        for (slot in 36..52) {
            assertTrue(cancelled(slot, InventoryAction.PICKUP_ALL, ClickType.NUMBER_KEY), "own slot $slot")
        }
        val drag = { slots: Map<Int, ItemStack> ->
            InventoryDragEvent(admin.openInventory, null, ItemStack(Material.DIRT), false, slots).also { editors.onDrag(it) }.isCancelled
        }
        val dirt = ItemStack(Material.DIRT)
        assertFalse(drag(mapOf(1 to dirt, 2 to dirt, 60 to dirt)))
        assertTrue(drag(mapOf(1 to dirt, 40 to dirt)))
        assertNotNull(session)
    }

    @Test
    fun `a plugin that refuses the change of a stored inventory undoes the edit`() {
        val heard = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.pluginManager.registerEvents(object : org.bukkit.event.Listener {
            @org.bukkit.event.EventHandler
            fun on(e: sh.pcx.ashlar.inventories.api.event.PlayerDataModifyEvent) {
                heard += "${e.modifiedBy} ${e.before.isPresent} ${e.after.get().items().values.count { it.type == Material.DIAMOND }}"
                e.isCancelled = true
            }
        }, MockBukkit.createMockPlugin())
        val session = edit()!!
        take(session)
        close(session)
        assertEquals(listOf("${admin.name} true 0"), heard)
        assertEquals(16, stored(Material.DIAMOND))
        assertEquals(0, admin.has(Material.DIAMOND))
        coVerify(exactly = 0) { storage.savePlayerDataImmediate(any()) }
    }
}
