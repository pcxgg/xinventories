package sh.pcx.ashlar.inventories.unit.gui

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.bukkit.inventory.Inventory
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.gui.AbstractGUI
import sh.pcx.ashlar.inventories.internal.gui.GUIManager
import sh.pcx.ashlar.inventories.internal.gui.menu.BulkOperationsGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ConfirmationGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ExportToolGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.GroupListGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.ImportWizardGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.InventorySearchGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.PlayerLookupGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.SharedSlotsEditorGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.WorldManagerGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.DeathRecoveryGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.MainMenuGUI
import sh.pcx.ashlar.inventories.internal.gui.menu.VersionBrowserGUI
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.testsupport.plain
import sh.pcx.ashlar.inventories.testsupport.useRealMessages
import java.util.UUID

/** The admin menus show the text of the message files: titles, item names and lore. */
@DisplayName("Menu text from the message files")
class MenuTextTest {

    private lateinit var server: ServerMock
    private lateinit var admin: PlayerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private lateinit var messages: MessageService

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        admin = server.addPlayer()
        admin.isOp = true
        every { plugin.scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        every { plugin.guiManager } returns mockk<GUIManager>(relaxed = true)
        messages = plugin.useRealMessages()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        MockBukkit.unmock()
    }

    /** Every item name and lore line of [gui]'s inventory, as plain text. */
    private fun texts(gui: AbstractGUI): List<String> = texts(gui.createInventory(admin))

    private fun texts(inventory: Inventory): List<String> = inventory.contents.filterNotNull().flatMap { item ->
        val meta = item.itemMeta ?: return@flatMap emptyList()
        listOfNotNull(meta.displayName()?.let { plain(it) }) + (meta.lore() ?: emptyList()).map { plain(it) }
    }

    /** Opens [gui] (menus that load first fill themselves then) and returns its texts. */
    private fun opened(gui: AbstractGUI): List<String> {
        gui.open(admin)
        return texts(gui)
    }

    private fun assertNoMissing(texts: List<String>) =
        assertTrue(texts.none { it.contains("Missing message") }, texts.toString())

    @Test
    fun `main menu`() {
        val gui = MainMenuGUI(plugin)
        assertEquals("Ashlar Inventories Admin", plain(gui.title))
        val texts = texts(gui)
        assertNoMissing(texts)
        listOf("Manage Groups", "View and edit inventory groups", "Lock Manager", "inventory locks", "Close")
            .forEach { assertTrue(it in texts, "$it in $texts") }
    }

    @Test
    fun `version browser without versions`() {
        coEvery { plugin.serviceManager.versioningService.getVersions(any(), any(), any()) } returns emptyList()
        val gui = VersionBrowserGUI(plugin, UUID.randomUUID(), "Alex")
        assertEquals("Versions: Alex", plain(gui.title))
        val texts = opened(gui)
        assertNoMissing(texts)
        listOf("Version History", "Player: Alex", "All groups", "No Versions", "- Manual snapshots", "Showing all groups")
            .forEach { assertTrue(it in texts, "$it in $texts") }
    }

    @Test
    fun `death recovery without deaths`() {
        coEvery { plugin.serviceManager.deathRecoveryService.getDeathRecords(any(), any()) } returns emptyList()
        val gui = DeathRecoveryGUI(plugin, UUID.randomUUID(), "Alex")
        assertEquals("Deaths: Alex", plain(gui.title))
        val texts = opened(gui)
        assertNoMissing(texts)
        listOf("Death Recovery", "No Deaths Recorded", "No deaths recorded", "Total deaths: 0")
            .forEach { assertTrue(it in texts, "$it in $texts") }
    }

    @Test
    fun `the preview of a version or a death is titled with when it was taken, which does not change as it ages`() {
        // Titled with the age ("Preview: just now") it became "1 minute ago" while it was open:
        // the e2e GUI fuzzer could not reopen it by its title after the first minute (2026-12-09).
        val uuid = UUID.randomUUID()
        val taken = java.time.Instant.now().minusSeconds(2 * 3600)
        val data = sh.pcx.ashlar.inventories.internal.model.PlayerData(uuid, "Alex", "survival", org.bukkit.GameMode.SURVIVAL)
        val version = sh.pcx.ashlar.inventories.internal.model.InventoryVersion(
            "v", uuid, "survival", org.bukkit.GameMode.SURVIVAL, taken, sh.pcx.ashlar.inventories.internal.model.VersionTrigger.MANUAL, data
        )
        val death = sh.pcx.ashlar.inventories.internal.model.DeathRecord(
            id = "d", playerUuid = uuid, timestamp = taken, world = "world", x = 0.0, y = 0.0, z = 0.0,
            deathCause = null, killerName = null, killerUuid = null, group = "survival", gameMode = org.bukkit.GameMode.SURVIVAL,
            inventoryData = data
        )
        val stamp = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(java.time.ZoneId.systemDefault()).format(taken)

        assertEquals("Version: $stamp", plain(sh.pcx.ashlar.inventories.internal.gui.menu.VersionPreviewGUI(plugin, uuid, "Alex", version).title))
        assertEquals("Death: $stamp", plain(sh.pcx.ashlar.inventories.internal.gui.menu.DeathPreviewGUI(plugin, uuid, "Alex", death).title))
    }

    @Test
    fun `confirmation dialog`() {
        val gui = ConfirmationGUI(plugin, messages.get("gui-versions-delete-title"),
            messages.get("gui-versions-delete-line1", "time" to "5 minutes ago"), messages.get("gui-versions-delete-line2"), {}, {})
        assertEquals("Delete Version?", plain(gui.title))
        assertEquals(listOf("Confirm", "Click to confirm", "Confirmation Required", "Delete version from 5 minutes ago",
            "This action cannot be undone!", "Cancel", "Click to cancel"), texts(gui).filter { it.isNotBlank() })
    }

    /** Menus that open without arguments: each shows a title and items from the message files, none missing. */
    @Test
    fun `the other admin menus open with their English text`() {
        val menus: List<Pair<() -> AbstractGUI, String>> = listOf(
            { GroupListGUI(plugin) } to "Inventory Groups",
            { BulkOperationsGUI(plugin) } to "Bulk Operations",
            { InventorySearchGUI(plugin) } to "Inventory Search",
            { SharedSlotsEditorGUI(plugin) } to "Shared Slots Editor",
            { WorldManagerGUI(plugin) } to "World Management",
            { PlayerLookupGUI(plugin) } to "Player Lookup",
            { ExportToolGUI(plugin) } to "Export Tool",
            { ImportWizardGUI(plugin) } to "Import 1/6: Detect Sources",
        )
        for ((make, title) in menus) {
            val gui = make()
            assertEquals(title, plain(gui.title))
            val texts = opened(gui)
            assertNoMissing(texts)
            assertTrue(texts.isNotEmpty(), "$title shows no text")
        }
    }
}
