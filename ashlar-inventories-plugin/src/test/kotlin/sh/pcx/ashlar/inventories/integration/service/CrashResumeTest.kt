package sh.pcx.ashlar.inventories.integration.service

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.legacy.event.GroupChangeEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.HeldMark
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.SharedSlotService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.OutageStorage
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * A server killed at some point of a player's visit, over real SQLite storage: the next start sees
 * only what reached the database and the player's own file. Every item must then exist once.
 */
@DisplayName("Joining after the server was killed")
class CrashResumeTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var worldA: World
    private lateinit var worldB: World
    private lateinit var player: FilePlayer
    private val groups = mutableMapOf(
        "alpha" to Group("alpha", worlds = setOf("world_a"), settings = GroupSettings()),
        "beta" to Group("beta", worlds = setOf("world_b"), settings = GroupSettings())
    )

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    /** A player with the file the server would keep for them: items and persistent data, saved as one. */
    private class FilePlayer(server: ServerMock) : PlayerMock(server, "Alex") {
        private var items: Array<ItemStack?> = arrayOfNulls(36)
        private var mark: String? = null
        private var world: World? = null
        var saves = 0

        override fun saveData() {
            saves++
            items = Array(36) { inventory.getItem(it)?.clone() }
            mark = persistentDataContainer.get(HeldMark.KEY, PersistentDataType.STRING)
            world = location.world
        }

        /** What a restarted server reads. */
        override fun loadData() {
            inventory.clear()
            items.forEachIndexed { slot, item -> inventory.setItem(slot, item?.clone()) }
            mark?.let { persistentDataContainer.set(HeldMark.KEY, PersistentDataType.STRING, it) }
                ?: persistentDataContainer.remove(HeldMark.KEY)
            world?.let { teleport(it.spawnLocation) }
        }
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("CrashResumeTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldB = server.addSimpleWorld("world_b")
        player = FilePlayer(server)
        server.addPlayer(player)
        player.teleport(worldA.spawnLocation)
        player.gameMode = GameMode.SURVIVAL
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    /** One run of the server. Saves wait in memory until [flush] unless something writes them at once. */
    private inner class Run {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val config = MainConfig(
            storage = StorageConfig(type = StorageType.SQLITE, sqlite = SqliteConfig(file = DB)),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 3600),
            features = FeaturesConfig(asyncSaving = true, saveOnWorldChange = true, saveOnGamemodeChange = true)
        )
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getGroup(any()) } answers { groups[firstArg<String>()] }
            every { getGroupForWorld(any<String>()) } answers { groupFor(firstArg()) }
            every { getGroupForWorld(any<World>()) } answers { groupFor(firstArg<World>().name) }
            every { getGroupForPlayer(any()) } answers { groupFor(firstArg<Player>().world.name) }
            every { getGroupForPlayer(any(), any()) } answers { groupFor(secondArg()) }
        }
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns tempDir.toFile()
            every { this@mockk.server } returns this@CrashResumeTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                }
            }
            every { configManager.mainConfig } returns this@Run.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.economyService.balanceForRecord(any(), any()) } returns null
            coEvery { serviceManager.economyService.balanceForSave(any(), any()) } returns null
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { service }
        }
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope)
        val service = InventoryService(plugin, scope, storage, groupService, mockk(relaxed = true))
        val outage = OutageStorage.wrap(Storage::class.java, SqliteStorage(plugin, DB), setOf("shutdown"))

        suspend fun start() = also { storage.initialize(outage.storage(), File(tempDir.toFile(), PendingJournal.FILE_NAME)) }

        private fun groupFor(world: String) = groups.values.first { world in it.worlds }

        /** Killed: nothing in memory is written any more. */
        suspend fun kill() {
            scope.cancel()
            storage.storage.shutdown()
            player.loadData()
        }

        /** Stopped as a server stops: the players are saved, then their files. */
        suspend fun stop() {
            service.saveInventory(player)
            service.finishForShutdown(1_000)
            storage.shutdown()
            scope.cancel()
            player.saveData()
            player.loadData()
        }

        suspend fun quit() {
            val captured = service.capturePlayerData(player)
            player.saveData()
            service.handlePlayerQuit(player, captured)
        }

        suspend fun toWorld(world: World) {
            val from = player.world.name
            player.teleport(world.spawnLocation)
            service.handleWorldChange(player, from, world.name)
        }
    }

    private suspend fun run() = Run().start()

    private fun give(material: Material, amount: Int) = player.inventory.addItem(ItemStack(material, amount))

    private fun count(material: Material) = (0..35).sumOf { slot ->
        player.inventory.getItem(slot)?.takeIf { it.type == material }?.amount ?: 0
    }

    private suspend fun Run.stored(group: String, material: Material): Int? =
        storage.storage.loadPlayerData(player.uniqueId, group, null)?.mainInventory?.values
            ?.filter { it.type == material }?.sumOf { it.amount }

    @Test
    fun `items put away after the last save do not come back`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        assertEquals(5, first.stored("alpha", Material.DIAMOND))
        // Into a chest; the server saves the world and its players, then it is killed.
        player.inventory.clear()
        give(Material.DIRT, 3)
        player.saveData()
        first.kill()

        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals(0, count(Material.DIAMOND), "they are in the chest")
        assertEquals(3, count(Material.DIRT))
        second.storage.flushDirtyEntries()
        assertEquals(0, second.stored("alpha", Material.DIAMOND))
        assertEquals(3, second.stored("alpha", Material.DIRT))
    }

    @Test
    fun `a record saved after the player file wins`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        player.saveData()
        give(Material.EMERALD, 2)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        first.kill()
        assertEquals(0, count(Material.EMERALD), "the file is older")

        run().service.handlePlayerJoin(player)
        assertEquals(5, count(Material.DIAMOND))
        assertEquals(2, count(Material.EMERALD))
    }

    @Test
    fun `an inventory never stored before the crash is kept`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        player.saveData()
        first.kill()

        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals(5, count(Material.DIAMOND))
        assertEquals("alpha", second.service.getCurrentGroup(player))
    }

    @Test
    fun `killed right after a switch, the group left is stored and the one entered is theirs`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        player.saveData()
        val saves = player.saves
        first.toWorld(worldB)
        assertEquals("beta", first.service.getCurrentGroup(player))
        assertEquals(saves + 1, player.saves, "their file was written with the switch")
        first.kill()

        assertEquals(0, count(Material.DIAMOND))
        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals("beta", second.service.getCurrentGroup(player))
        assertEquals(0, count(Material.DIAMOND))
        second.toWorld(worldA)
        assertEquals(5, count(Material.DIAMOND), "alpha was in storage before it was taken off them")
    }

    @Test
    fun `killed between the save and the new inventory, nothing is lost or doubled`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        // The listener runs after the save and before the inventory is replaced; the file is
        // written at that moment, in the new world with the old inventory.
        val holder = MockBukkit.createMockPlugin()
        server.pluginManager.registerEvents(object : Listener {
            @EventHandler
            fun on(@Suppress("unused") event: GroupChangeEvent) = player.saveData()
        }, holder)
        first.toWorld(worldB)
        // Restore the file of that moment: the last one is the one written after the switch.
        val between = HeldMark(true, first.storage.runs.id, "alpha", GameMode.SURVIVAL, stamp(first, "alpha"))
        player.inventory.clear()
        give(Material.DIAMOND, 5)
        HeldMark.write(player, between)
        player.saveData()
        first.kill()

        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals("beta", second.service.getCurrentGroup(player), "they are in beta's world")
        assertEquals(0, count(Material.DIAMOND))
        second.toWorld(worldA)
        assertEquals(5, count(Material.DIAMOND))
    }

    private suspend fun stamp(run: Run, group: String) =
        run.storage.storage.loadPlayerData(player.uniqueId, group, null)!!.version

    @Test
    fun `a switch is refused when the inventory cannot be stored`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.storage.storage.savePlayerData(PlayerData(player.uniqueId, "Alex", "beta", GameMode.SURVIVAL))
        first.storage.loadPlayerData(player.uniqueId, "beta", null)
        first.outage.down = true
        first.toWorld(worldB)
        assertEquals("alpha", first.service.getCurrentGroup(player))
        assertEquals(5, count(Material.DIAMOND))
        first.outage.down = false
        first.kill()
    }

    @Test
    fun `a quit whose save was still in memory is not undone`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        player.inventory.clear()
        first.quit()
        assertEquals(5, first.stored("alpha", Material.DIAMOND), "write-behind has not run")
        first.kill()

        run().service.handlePlayerJoin(player)
        assertEquals(0, count(Material.DIAMOND))
    }

    @Test
    fun `after a clean stop the stored record wins, also an older one put back`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.stop()
        assertFalse(HeldMark.read(player)!!.open)

        // The database is restored from a backup made before.
        val backup = PlayerData(player.uniqueId, "Alex", "alpha", GameMode.SURVIVAL)
        backup.version = 1
        backup.mainInventory[0] = ItemStack(Material.STONE, 1)
        val second = run()
        second.storage.storage.savePlayerData(backup)
        second.service.handlePlayerJoin(player)
        assertEquals(0, count(Material.DIAMOND))
        assertEquals(1, count(Material.STONE))
    }

    @Test
    fun `an admin's change after the crash wins`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        player.saveData()
        first.kill()

        val second = run()
        val edited = second.storage.loadPlayerDataForUpdate(player.uniqueId, "alpha", null)!!
        edited.mainInventory.clear()
        second.storage.savePlayerData(edited)
        second.service.handlePlayerJoin(player)
        assertEquals(0, count(Material.DIAMOND))
    }

    @Test
    fun `a balance saved alone does not bring the older items back`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        player.inventory.clear()
        player.saveData()
        val record = first.storage.loadPlayerDataForUpdate(player.uniqueId, "alpha", null)!!
        record.balances["alpha"] = 12.5
        record.keepsItemsOf = record.itemsVersion
        first.storage.savePlayerDataImmediate(record)
        first.kill()

        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals(0, count(Material.DIAMOND))
        second.storage.flushDirtyEntries()
        assertEquals(12.5, second.storage.storage.loadPlayerData(player.uniqueId, "alpha", null)!!.balances["alpha"])
    }

    @Test
    fun `what they carry for a group that is gone is stored under its name`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        player.saveData()
        first.kill()

        groups.remove("alpha")
        groups["beta"] = Group("beta", worlds = setOf("world_a", "world_b"), settings = GroupSettings())
        val second = run()
        second.service.handlePlayerJoin(player)
        assertEquals("beta", second.service.getCurrentGroup(player))
        assertEquals(0, count(Material.DIAMOND), "not carried into another group")
        assertEquals(5, second.storage.storage.loadAllPlayerDataResult(player.uniqueId).data.values
            .filter { it.group == "alpha" }.sumOf { data -> data.mainInventory.values.sumOf { it.amount } })
    }

    @Test
    fun `a storage that is away at the start does not undo the crash rule`() = runBlocking {
        val first = run()
        first.service.handlePlayerJoin(player)
        give(Material.DIAMOND, 5)
        first.service.saveInventory(player)
        first.storage.flushDirtyEntries()
        player.inventory.clear()
        player.saveData()
        first.kill()

        val second = Run()
        second.storage.reconnectDelayMillis = { 50L }
        second.outage.down = true
        second.start()
        second.service.handlePlayerJoin(player)
        assertNull(second.service.getCurrentGroup(player))
        assertEquals("alpha", second.service.arrivals[player.uniqueId]!!.group)
        second.outage.down = false
        val deadline = System.currentTimeMillis() + 10_000
        while (!second.storage.isAvailable && System.currentTimeMillis() < deadline) Thread.sleep(20)
        second.service.reconcileAfterOutage()
        while (second.service.getCurrentGroup(player) == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals("alpha", second.service.getCurrentGroup(player))
        assertEquals(0, count(Material.DIAMOND))
        assertNull(second.service.arrivals[player.uniqueId])
        assertNotNull(HeldMark.read(player))
        assertTrue(HeldMark.read(player)!!.open)
    }

    private companion object {
        const val DB = "inventories.db"
    }
}
