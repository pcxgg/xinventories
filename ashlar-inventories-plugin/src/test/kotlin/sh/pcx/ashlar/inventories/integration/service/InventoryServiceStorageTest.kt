package sh.pcx.ashlar.inventories.integration.service

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Entity
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.config.FeaturesConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.listener.SwitchGuardListener
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.SharedSlotService
import sh.pcx.ashlar.inventories.internal.model.ItemConfig
import sh.pcx.ashlar.inventories.internal.model.SharedSlotEntry
import sh.pcx.ashlar.inventories.internal.model.SharedSlotsConfig
import sh.pcx.ashlar.inventories.internal.model.SlotMode
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * [InventoryService] over real YAML and SQLite storage in a temp directory, with MockBukkit
 * players: what ends up on the player and on disk when stored data cannot be read.
 */
@DisplayName("InventoryService over real storage")
class InventoryServiceStorageTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    private lateinit var worldA: World
    private lateinit var worldB: World
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val storageServices = mutableListOf<StorageService>()
    private val messages = mutableListOf<String>()

    private val groups = mapOf(
        "alpha" to Group("alpha", worlds = setOf("world_a"), settings = GroupSettings(separateGameModeInventories = true)),
        "beta" to Group("beta", worlds = setOf("world_b"), settings = GroupSettings(separateGameModeInventories = true)),
        // A parent that enforces creative, and a child that sets nothing itself.
        "creative_parent" to Group("creative_parent", settings = GroupSettings(enforceGameMode = GameMode.CREATIVE), explicitSettings = setOf("enforceGameMode")),
        "gamma" to Group("gamma", worlds = setOf("world_c"), parent = "creative_parent")
    )

    /** Runs dispatched blocks in place, as the Bukkit main-thread dispatcher does on the main thread. */
    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("InventoryServiceStorageTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldB = server.addSimpleWorld("world_b")
    }

    @AfterEach
    fun tearDown() = runBlocking {
        storageServices.forEach { it.shutdown() }
        storageServices.clear()
        scope.cancel()
        MockBukkit.unmock()
    }

    private inner class Fixture(type: StorageType, folder: File) {
        val config = MainConfig(
            storage = StorageConfig(type = type, sqlite = SqliteConfig(file = "data/inventories.db")),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false, saveOnWorldChange = true, saveOnGamemodeChange = true)
        )
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getGroup(any()) } answers { groups[firstArg<String>()] }
            every { getGroupForWorld(any<String>()) } answers { groupFor(firstArg()) }
            every { getGroupForWorld(any<World>()) } answers { groupFor(firstArg<World>().name) }
            every { getGroupForPlayer(any()) } answers { groupFor(firstArg<Player>().world.name) }
            every { getGroupForPlayer(any(), any()) } answers { groupFor(secondArg()) }
            every { resolveSettings(any()) } answers {
                val group = groups.getValue(firstArg())
                groups.getValue(group.parent!!).settings.merge(group.settings, group.explicitSettings)
            }
        }
        val messageService = mockk<MessageService>(relaxed = true) {
            every { send(any(), any(), *anyVararg()) } answers { messages.add(secondArg()) }
        }
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder
            every { this@mockk.server } returns this@Fixture.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            // The test thread stands in for the main thread while it waits in runBlocking; storage
            // calls resume on their own threads (Immediate), which act for it.
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                }
            }
            every { configManager.mainConfig } returns this@Fixture.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { service }
        }
        private val server get() = this@InventoryServiceStorageTest.server
        /** Disabled until a test configures it with [SharedSlotService.updateConfig]. */
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope)
        val service = InventoryService(plugin, scope, storage, groupService, messageService)

        private fun groupFor(world: String) = groups.values.first { world in it.worlds }

        suspend fun start() = also {
            storage.initialize()
            storageServices.add(storage)
        }

        /** Lets queued main-thread tasks (inventory applies) run. */
        fun tick() = server.scheduler.performTicks(2)
    }

    private suspend fun fixture(type: StorageType, name: String) =
        Fixture(type, File(tempDir.toFile(), "$name-$type").apply { mkdirs() }).start()

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("only switches the player's movement causes are checked for rapid switching")
    fun rapidSwitchOnlyForPlayerMovement(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "rapid-check")
        val antiDupe = fx.plugin.serviceManager.antiDupeService
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()

        fx.service.switchInventory(
            player, groups.getValue("alpha").toApiModel(), groups.getValue("beta").toApiModel(),
            sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent.SwitchReason.API
        )
        io.mockk.verify(exactly = 0) { antiDupe.checkRapidSwitch(any(), any(), any()) }

        player.teleport(worldA.spawnLocation)
        fx.service.handleWorldChange(player, "world_b", "world_a")
        io.mockk.verify(exactly = 1) { antiDupe.checkRapidSwitch(player, "beta", "alpha") }
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("a child group runs with the settings it inherits: the parent's enforced gamemode applies")
    fun childInheritsEnforcedGameMode(type: StorageType): Unit = runBlocking {
        val worldC = server.addSimpleWorld("world_c")
        val fx = fixture(type, "inherit")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()

        player.teleport(worldC.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_c")
        fx.tick()

        assertEquals("gamma", fx.service.getCurrentGroup(player))
        assertEquals(GameMode.CREATIVE, player.gameMode, "inherited from creative_parent")
    }

    private fun player(world: World): PlayerMock = server.addPlayer().also {
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
    }

    private fun PlayerMock.items(): Map<Int, Material> =
        (0..35).mapNotNull { slot -> inventory.getItem(slot)?.takeIf { !it.type.isAir }?.let { slot to it.type } }.toMap()

    /** Makes the stored record of (player, group, SURVIVAL) unreadable. */
    private fun corrupt(fx: Fixture, folder: String, type: StorageType, player: PlayerMock, group: String) {
        val base = File(tempDir.toFile(), "$folder-$type")
        when (type) {
            StorageType.YAML -> File(base, "data/players/${player.uniqueId}/${group}_SURVIVAL.yml").writeText("uuid: [broken")
            else -> java.sql.DriverManager.getConnection("jdbc:sqlite:${File(base, "data/inventories.db").absolutePath}").use { conn ->
                conn.prepareStatement(
                    "UPDATE xinventories_player_data SET main_inventory = 'not base64 %%%' WHERE uuid = ? AND group_name = ?"
                ).use {
                    it.setString(1, player.uniqueId.toString())
                    it.setString(2, group)
                    it.executeUpdate()
                }
            }
        }
        fx.storage.clearCache()
    }

    private suspend fun stored(fx: Fixture, player: PlayerMock, group: String): PlayerData? {
        fx.storage.clearCache()
        return fx.storage.loadPlayerData(player.uniqueId, group, GameMode.SURVIVAL)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("an unreadable inventory on join is not applied, and nothing is saved over it on quit")
    fun unreadableOnJoin(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "join")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.DIAMOND, 7)
        })
        corrupt(fx, "join", type, player, "alpha")
        player.inventory.setItem(4, ItemStack(Material.DIRT, 1))

        fx.service.handlePlayerJoin(player)
        fx.tick()

        assertEquals(mapOf(4 to Material.DIRT), player.items(), "the player is left exactly as they were")
        assertNull(fx.service.getCurrentGroup(player))
        assertEquals(listOf("inventory-unreadable"), messages)

        assertFalse(fx.service.saveInventory(player, "alpha"))
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))

        // Still unreadable: neither the quit nor a manual save wrote the dirt over it.
        assertNull(stored(fx, player, "alpha"))
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("an unreadable target inventory aborts the switch: the player keeps the current inventory and group")
    fun unreadableTargetAbortsSwitch(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "switch")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.EMERALD, 3)
        })
        corrupt(fx, "switch", type, player, "beta")
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        fx.tick()

        assertEquals(mapOf(0 to Material.DIAMOND), player.items(), "the alpha inventory is not replaced")
        assertEquals("alpha", fx.service.getCurrentGroup(player))
        assertNull(stored(fx, player, "beta"), "nothing was written over the unreadable beta record")
        assertFalse(messages.contains("inventory-switched"))
        assertEquals(listOf("inventory-unreadable"), messages)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("an unreadable inventory for the new gamemode leaves the player's inventory alone")
    fun unreadableGameModeSlot(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "gamemode")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        // A CREATIVE entry exists but cannot be read.
        val base = File(tempDir.toFile(), "gamemode-$type")
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.CREATIVE).apply {
            mainInventory[0] = ItemStack(Material.GOLD_INGOT, 1)
        })
        if (type == StorageType.YAML) {
            File(base, "data/players/${player.uniqueId}/alpha_CREATIVE.yml").writeText("uuid: [broken")
        } else {
            java.sql.DriverManager.getConnection("jdbc:sqlite:${File(base, "data/inventories.db").absolutePath}").use {
                it.createStatement().executeUpdate("UPDATE xinventories_player_data SET main_inventory = 'not base64 %%%' WHERE gamemode = 'CREATIVE'")
            }
        }
        fx.storage.clearCache()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        player.gameMode = GameMode.CREATIVE
        fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
        fx.tick()

        assertEquals(mapOf(0 to Material.DIAMOND), player.items())
        assertEquals(Material.DIAMOND, stored(fx, player, "alpha")?.mainInventory?.get(0)?.type, "survival slot saved")
        assertEquals(listOf("inventory-unreadable"), messages)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("shared slots survive a switch both ways and are not saved with either group")
    fun sharedSlotsSurviveSwitch(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "shared")
        fx.sharedSlots.updateConfig(SharedSlotsConfig(slots = listOf(SharedSlotEntry.single(8, SlotMode.PRESERVE))))
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.EMERALD, 3)
        })
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        player.inventory.setItem(8, ItemStack(Material.COMPASS, 1))

        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        fx.tick()

        assertEquals(mapOf(0 to Material.EMERALD, 8 to Material.COMPASS), player.items(), "beta inventory plus the shared slot")

        player.teleport(worldA.spawnLocation)
        fx.service.handleWorldChange(player, "world_b", "world_a")
        fx.tick()

        assertEquals(mapOf(0 to Material.DIAMOND, 8 to Material.COMPASS), player.items(), "alpha inventory plus the shared slot")
        assertEquals(setOf(0), stored(fx, player, "alpha")?.mainInventory?.keys, "the shared slot is not saved with alpha")
        assertEquals(setOf(0), stored(fx, player, "beta")?.mainInventory?.keys, "nor with beta")
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("enforced shared-slot items are on the player after the join load, not wiped by it")
    fun enforcedItemsAfterJoin(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "enforced")
        fx.sharedSlots.updateConfig(
            SharedSlotsConfig(slots = listOf(SharedSlotEntry.single(8, SlotMode.LOCK, ItemConfig(Material.CLOCK))))
        )
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.DIAMOND, 5)
        })

        fx.service.handlePlayerJoin(player)
        fx.tick()

        assertEquals(mapOf(0 to Material.DIAMOND, 8 to Material.CLOCK), player.items())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("rapid A -> B -> A: the second switch waits for the first, nothing is duplicated or lost")
    fun rapidSwitchBackAndForth(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "rapid")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.EMERALD, 3)
        })
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        // Both world changes start, as from their events, before either has finished.
        player.teleport(worldB.spawnLocation)
        val there = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handleWorldChange(player, "world_a", "world_b") }
        player.teleport(worldA.spawnLocation)
        val back = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handleWorldChange(player, "world_b", "world_a") }
        assertTrue(fx.service.isSwitching(player.uniqueId))
        joinAll(there, back)
        fx.tick()

        assertEquals(mapOf(0 to Material.DIAMOND), player.items(), "back in alpha with the alpha inventory")
        assertEquals("alpha", fx.service.getCurrentGroup(player))
        assertEquals(5, stored(fx, player, "alpha")?.mainInventory?.get(0)?.amount)
        assertEquals(mapOf(0 to Material.EMERALD), stored(fx, player, "beta")?.mainInventory?.mapValues { it.value.type })
        assertFalse(fx.service.isSwitching(player.uniqueId))
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a drop attempted while a switch is in flight is cancelled; afterwards drops work again")
    fun dropDuringSwitch(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "drop")
        val guard = SwitchGuardListener(fx.plugin)
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        player.teleport(worldB.spawnLocation)
        // Made first: the switch runs on other threads here and could end while the event is being made.
        val during = org.bukkit.event.player.PlayerDropItemEvent(
            player, player.world.dropItem(player.location, ItemStack(Material.DIAMOND, 1))
        )
        val switch = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handleWorldChange(player, "world_a", "world_b") }
        guard.onDrop(during)
        switch.join()
        fx.tick()
        val after = org.bukkit.event.player.PlayerDropItemEvent(
            player, player.world.dropItem(player.location, ItemStack(Material.STONE, 1))
        )
        guard.onDrop(after)

        assertTrue(during.isCancelled, "no drop while the alpha inventory is being saved and replaced")
        assertFalse(after.isCancelled)
        assertEquals(5, stored(fx, player, "alpha")?.mainInventory?.get(0)?.amount)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a death while a switch is in flight drops nothing: the items exist once, in the saved record")
    fun deathDuringSwitch(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "death")
        val guard = SwitchGuardListener(fx.plugin)
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        // The player dies after the switch saved the alpha inventory and before it applies beta's:
        // GroupChangeEvent fires exactly there.
        var death: org.bukkit.event.entity.PlayerDeathEvent? = null
        var dropped = -1
        server.pluginManager.registerEvents(object : org.bukkit.event.Listener {
            @org.bukkit.event.EventHandler
            fun onGroupChange(event: sh.pcx.ashlar.inventories.internal.model.legacy.event.GroupChangeEvent) {
                val d = org.bukkit.event.entity.PlayerDeathEvent(
                    player,
                    mockk<org.bukkit.damage.DamageSource>(relaxed = true),
                    player.inventory.contents.filterNotNull().map { it.clone() }.toMutableList(),
                    10,
                    "died"
                )
                guard.onDeath(d)
                // What the server does after the event: drop and clear unless the inventory is kept.
                dropped = d.drops.sumOf { it.amount }
                if (!d.keepInventory) player.inventory.clear()
                death = d
            }
        }, MockBukkit.createMockPlugin())

        player.teleport(worldB.spawnLocation)
        val switch = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handleWorldChange(player, "world_a", "world_b") }
        switch.join()
        fx.tick()

        assertNotNull(death, "the death happened mid-switch")
        assertTrue(death!!.keepInventory)
        assertEquals(0, dropped, "nothing reaches the world")
        assertEquals(0, death!!.droppedExp)
        assertEquals(5, stored(fx, player, "alpha")?.mainInventory?.get(0)?.amount, "the saved alpha record keeps the items")
        assertEquals(emptyMap<Int, Material>(), player.items(), "the player holds beta's (empty) inventory")
        assertEquals("beta", fx.service.getCurrentGroup(player))
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a gamemode change during a world switch: each inventory is saved under the slot it was loaded from")
    fun gameModeChangeDuringSwitch(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "mid-switch")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.CREATIVE).apply {
            mainInventory[0] = ItemStack(Material.GOLD_INGOT, 2)
        })
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.EMERALD, 3)
        })
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        // The world switch is waiting on storage (nothing cached) when the gamemode changes.
        fx.storage.clearCache()
        player.teleport(worldB.spawnLocation)
        val switch = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handleWorldChange(player, "world_a", "world_b") }
        player.gameMode = GameMode.CREATIVE
        val gameModeChange = launch(start = CoroutineStart.UNDISPATCHED) {
            fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
        }
        joinAll(switch, gameModeChange)
        fx.tick()

        fx.storage.clearCache()
        fun slot(group: String, mode: GameMode) = runBlocking {
            fx.storage.loadPlayerData(player.uniqueId, group, mode)?.mainInventory?.mapValues { it.value.type }
        }
        assertEquals(mapOf(0 to Material.DIAMOND), slot("alpha", GameMode.SURVIVAL), "alpha's survival inventory saved as survival")
        assertEquals(mapOf(0 to Material.GOLD_INGOT), slot("alpha", GameMode.CREATIVE), "alpha's creative inventory untouched")
        assertEquals(mapOf(0 to Material.EMERALD), slot("beta", GameMode.SURVIVAL))
        assertEquals(emptyMap<Int, Material>(), player.items(), "the player ends in beta's (empty) creative slot")
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a quit after a gamemode change whose slot could not be loaded saves under the slot the inventory came from")
    fun quitAfterRefusedGameModeSlot(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "quit-tag")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.CREATIVE).apply {
            mainInventory[0] = ItemStack(Material.GOLD_INGOT, 2)
        })
        val base = File(tempDir.toFile(), "quit-tag-$type")
        if (type == StorageType.YAML) {
            File(base, "data/players/${player.uniqueId}/alpha_CREATIVE.yml").writeText("uuid: [broken")
        } else {
            java.sql.DriverManager.getConnection("jdbc:sqlite:${File(base, "data/inventories.db").absolutePath}").use {
                it.createStatement().executeUpdate("UPDATE xinventories_player_data SET main_inventory = 'not base64 %%%' WHERE gamemode = 'CREATIVE'")
            }
        }
        fx.storage.clearCache()

        player.gameMode = GameMode.CREATIVE
        fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
        player.inventory.setItem(1, ItemStack(Material.STONE, 1))
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))

        assertEquals(
            mapOf(0 to Material.DIAMOND, 1 to Material.STONE),
            stored(fx, player, "alpha")?.mainInventory?.mapValues { it.value.type },
            "the survival inventory the player kept is saved as survival"
        )
        fx.storage.clearCache()
        assertNull(fx.storage.loadPlayerData(player.uniqueId, "alpha", GameMode.CREATIVE), "the unreadable creative record is not overwritten")
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("a shared offhand slot keeps its item through a switch")
    fun sharedOffhand(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "offhand")
        fx.sharedSlots.updateConfig(SharedSlotsConfig(slots = listOf(SharedSlotEntry.offhand(SlotMode.PRESERVE))))
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItemInOffHand(ItemStack(Material.SHIELD))
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 2))

        player.teleport(worldB.spawnLocation)
        fx.service.handleWorldChange(player, "world_a", "world_b")
        fx.tick()

        assertEquals(Material.SHIELD, player.inventory.itemInOffHand.type)
        assertEquals(emptyMap<Int, Material>(), player.items())
    }

    /** What is on the cursor and in the crafting grid belongs to the gamemode it was picked up in. */
    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("items on the cursor and in the crafting grid stay in the gamemode they were in")
    fun looseItemsStayInTheirGameMode(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "loose")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val grid = mockk<org.bukkit.inventory.CraftingInventory>(relaxed = true)
        var matrix = arrayOf<ItemStack?>(ItemStack(Material.EMERALD, 7), null, null, null)
        every { grid.matrix } answers { matrix }
        every { grid.matrix = any() } answers { matrix = firstArg() }
        mockkObject(sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat)
        try {
            every { sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat.topInventory(any()) } returns grid
            player.setItemOnCursor(ItemStack(Material.DIAMOND, 5))
            player.gameMode = GameMode.CREATIVE
            fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
            fx.tick()
        } finally {
            unmockkObject(sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat)
        }

        assertTrue(player.itemOnCursor.type.isAir, "nothing on the cursor")
        assertTrue(matrix.all { it == null }, "nothing in the grid")
        assertEquals(emptyMap<Int, Material>(), player.items())
        assertEquals(
            mapOf(Material.DIAMOND to 5, Material.EMERALD to 7),
            stored(fx, player, "alpha")!!.mainInventory.values.associate { it.type to it.amount }
        )
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("a second quit whose join had no turn saves nothing under the group of the visit before")
    fun rejoinBeforeTheFirstQuitIsDone(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "rejoin")
        val first = player(worldA)
        fx.service.handlePlayerJoin(first)
        fx.tick()
        first.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        lateinit var join: kotlinx.coroutines.Job
        var second: PlayerData? = null
        // The first quit still holds the player's turn when they are back and leave again.
        fx.service.switchGuard.withLock(first.uniqueId) {
            join = launch(start = CoroutineStart.UNDISPATCHED) { fx.service.handlePlayerJoin(first) }
            second = fx.service.capturePlayerData(first)
        }
        assertEquals(null, second, "nothing known about what they hold")
        join.join()
        assertNotNull(fx.service.capturePlayerData(first), "after the join had its turn")
    }
}
