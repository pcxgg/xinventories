package sh.pcx.ashlar.inventories.integration.service

import sh.pcx.mortar.bukkit.teleport.TeleportResult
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
import org.bukkit.inventory.ItemStack
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import sh.pcx.ashlar.inventories.internal.model.legacy.model.LocationRestoreMode
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent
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
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.SharedSlotService
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * The per-group player state features (location, respawn point, enforced gamemode, extra state)
 * through [InventoryService] over real storage, with MockBukkit players.
 */
@DisplayName("Per-group player state through switches")
class PlayerStateSwitchTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    lateinit var worldA: World
    lateinit var worldA2: World
    lateinit var worldB: World
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val storageServices = mutableListOf<StorageService>()
    val messages = mutableListOf<String>()

    /** The teleports asked of Mortar, and how they end. */
    private val asked = mutableListOf<String>()
    private var teleportAnswer = teleportEnding(TeleportResult.Outcome.TELEPORTED)

    private fun teleportEnding(outcome: TeleportResult.Outcome) =
        TeleportResult(outcome, null, java.time.Duration.ZERO, "for the test")

    /** Group settings for each test; alpha holds world_a and world_a2, beta holds world_b. */
    var alphaSettings = GroupSettings()
    var betaSettings = GroupSettings()

    private val groups
        get() = mapOf(
            "alpha" to Group("alpha", worlds = setOf("world_a", "world_a2"), settings = alphaSettings),
            "beta" to Group("beta", worlds = setOf("world_b"), settings = betaSettings)
        )

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("PlayerStateSwitchTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldA2 = server.addSimpleWorld("world_a2")
        worldB = server.addSimpleWorld("world_b")
        // MockBukkit has no getPotentialRespawnLocation (what the Paper bridge reads).
        val detected = ServerPlatform.bridge
        ServerPlatform.override(object : PlatformBridge by detected {
            override fun respawnLocation(player: Player) = player.respawnLocation
        })
    }

    @AfterEach
    fun tearDown() = runBlocking {
        storageServices.forEach { it.shutdown() }
        storageServices.clear()
        scope.cancel()
        ServerPlatform.override(null)
        MockBukkit.unmock()
    }

    inner class Fixture(type: StorageType, folder: File) {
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
            every { getAllGroups() } answers { groups.values.toList() }
        }
        val messageService = mockk<MessageService>(relaxed = true) {
            every { send(any(), any(), *anyVararg()) } answers { messages.add(secondArg()) }
        }
        val plugin: MockedPlugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder
            every { this@mockk.server } returns this@PlayerStateSwitchTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                    override fun isOwnedByCurrentThread(location: org.bukkit.Location) = true
                }
            }
            // Mortar's safe teleport, which needs a running plugin: what it does is Mortar's to test.
            every { teleport(any(), any(), any(), any()) } answers {
                asked += "${arg<String>(3)} nearest=${thirdArg<Boolean>()}"
                val player = firstArg<PlayerMock>()
                val answer = teleportAnswer
                if (answer.moved()) player.teleport(secondArg<org.bukkit.Location>())
                java.util.concurrent.CompletableFuture.completedFuture(answer)
            }
            every { configManager.mainConfig } returns this@Fixture.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { service }
        }
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope)
        val service = InventoryService(plugin, scope, storage, groupService, messageService)

        // Unlisted worlds (MockBukkit's own "world") fall to alpha, as to a default group.
        private fun groupFor(world: String) = groups.values.firstOrNull { world in it.worlds } ?: groups.getValue("alpha")

        suspend fun start() = also {
            storage.initialize()
            storageServices.add(storage)
        }

        fun tick() = server.scheduler.performTicks(2)

        suspend fun stored(player: Player, group: String, mode: GameMode = GameMode.SURVIVAL): PlayerData? {
            storage.clearCache()
            return storage.loadPlayerData(player.uniqueId, group, mode)
        }

        /** Teleports [player] and handles the world change as WorldChangeListener does. */
        suspend fun moveTo(player: PlayerMock, to: org.bukkit.Location) {
            val from = player.world.name
            service.recordDeparture(player, player.location) // as WorldChangeListener does
            player.teleport(to)
            service.handleWorldChange(player, from, to.world!!.name)
            tick()
        }
    }

    suspend fun fixture(type: StorageType, name: String) =
        Fixture(type, File(tempDir.toFile(), "$name-$type").apply { mkdirs() }).start()

    fun player(world: World): PlayerMock = server.addPlayer().also {
        // MockBukkit starts every player with a last death location in a throwaway WorldMock that
        // nothing holds, so a GC can clear it and Location.getWorld() then throws "World unloaded".
        // A player who has never died has none on a real server.
        it.lastDeathLocation = null
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("extra state this version does not know survives a switch away and back, and a quit")
    fun unknownExtraKeysKept(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "extra")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.SURVIVAL).apply {
            extra["from-a-newer-version"] = mapOf("value" to 3)
        })
        fx.service.handlePlayerJoin(player)
        fx.tick()

        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(mapOf("value" to 3), fx.stored(player, "alpha")?.extra?.get("from-a-newer-version"))

        fx.moveTo(player, worldA.spawnLocation)
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        assertEquals(mapOf("value" to 3), fx.stored(player, "alpha")?.extra?.get("from-a-newer-version"))
    }

    // ------------------------------------------------------------------ F7 enforced gamemode

    private suspend fun storeSlots(fx: Fixture, player: Player) {
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.CREATIVE).apply {
            mainInventory[0] = ItemStack(Material.GOLD_INGOT, 2)
        })
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "beta", GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.EMERALD, 3)
        })
    }

    private fun PlayerMock.items(): Map<Int, Material> =
        (0..35).mapNotNull { slot -> inventory.getItem(slot)?.takeIf { !it.type.isAir }?.let { slot to it.type } }.toMap()

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("enforced gamemode: the switch loads that gamemode's slot and puts the player in it")
    fun enforcedGameModeOnSwitch(type: StorageType): Unit = runBlocking {
        betaSettings = GroupSettings(separateGameModeInventories = true, enforceGameMode = GameMode.CREATIVE)
        val fx = fixture(type, "enforce")
        val player = player(worldA)
        storeSlots(fx, player)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 5))

        fx.moveTo(player, worldB.spawnLocation)
        // The gamemode change the switch set off reaches the service as from GameModeListener.
        fx.service.handleGameModeChange(player, GameMode.SURVIVAL, GameMode.CREATIVE)
        fx.tick()

        assertEquals(GameMode.CREATIVE, player.gameMode)
        assertEquals(mapOf(0 to Material.GOLD_INGOT), player.items(), "beta's creative inventory")
        assertEquals(mapOf(0 to Material.DIAMOND), fx.stored(player, "alpha")?.mainInventory?.mapValues { it.value.type },
            "alpha's inventory was saved before the gamemode changed")
        assertEquals(mapOf(0 to Material.EMERALD), fx.stored(player, "beta", GameMode.SURVIVAL)?.mainInventory?.mapValues { it.value.type },
            "beta's survival slot untouched")
        assertEquals(mapOf(0 to Material.GOLD_INGOT), fx.stored(player, "beta", GameMode.CREATIVE)?.mainInventory?.mapValues { it.value.type })
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("enforced gamemode: applied on join too, and not to a player with the bypass permission")
    fun enforcedGameModeJoinAndBypass(type: StorageType): Unit = runBlocking {
        betaSettings = GroupSettings(separateGameModeInventories = true, enforceGameMode = GameMode.CREATIVE)
        val fx = fixture(type, "enforce-join")
        val joiner = player(worldB)
        storeSlots(fx, joiner)
        fx.service.handlePlayerJoin(joiner)
        fx.tick()
        assertEquals(GameMode.CREATIVE, joiner.gameMode)
        assertEquals(mapOf(0 to Material.GOLD_INGOT), joiner.items())

        val bypasser = player(worldA)
        bypasser.addAttachment(MockBukkit.createMockPlugin(), "ashlar.inventories.gamemode.bypass", true)
        storeSlots(fx, bypasser)
        fx.service.handlePlayerJoin(bypasser)
        fx.tick()
        fx.moveTo(bypasser, worldB.spawnLocation)
        assertEquals(GameMode.SURVIVAL, bypasser.gameMode)
        assertEquals(mapOf(0 to Material.EMERALD), bypasser.items())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("no enforced gamemode: the player keeps theirs")
    fun noEnforcedGameMode(type: StorageType): Unit = runBlocking {
        betaSettings = GroupSettings(separateGameModeInventories = true)
        val fx = fixture(type, "no-enforce")
        val player = player(worldA)
        storeSlots(fx, player)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(GameMode.SURVIVAL, player.gameMode)
        assertEquals(mapOf(0 to Material.EMERALD), player.items())
    }

    // ------------------------------------------------------------------ F6 respawn point

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("respawn point: each group keeps its own, and a group without one clears the other's")
    fun respawnPointPerGroup(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveRespawnPoint = true)
        betaSettings = GroupSettings(saveRespawnPoint = true)
        val fx = fixture(type, "respawn")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val alphaBed = org.bukkit.Location(worldA2, 10.0, 64.0, -4.0)
        player.setRespawnLocation(alphaBed, true)

        fx.moveTo(player, worldB.spawnLocation)
        assertNull(player.respawnLocation, "beta has no point yet: alpha's is not used in beta")
        assertEquals("world_a2", (fx.stored(player, "alpha")?.extra?.get("respawn-point") as? Map<*, *>)?.get("world"))

        val betaBed = org.bukkit.Location(worldB, 1.0, 70.0, 2.0)
        player.setRespawnLocation(betaBed, true)
        fx.moveTo(player, worldA.spawnLocation)
        assertEquals(alphaBed.toVector(), player.respawnLocation?.toVector())
        assertEquals("world_a2", player.respawnLocation?.world?.name)

        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(betaBed.toVector(), player.respawnLocation?.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("respawn point: a respawn outside the group is moved into it; without the setting it is left alone")
    fun respawnStaysInGroup(type: StorageType): Unit = runBlocking {
        betaSettings = GroupSettings(saveRespawnPoint = true)
        val fx = fixture(type, "respawn-event")
        val player = player(worldB)
        fx.service.handlePlayerJoin(player)
        fx.tick()

        assertEquals(worldB.spawnLocation, fx.service.respawnLocationInGroup(player, worldA.spawnLocation))
        assertNull(fx.service.respawnLocationInGroup(player, org.bukkit.Location(worldB, 5.0, 64.0, 5.0)),
            "a respawn inside the group is left alone")

        val other = player(worldA)
        fx.service.handlePlayerJoin(other)
        fx.tick()
        assertNull(fx.service.respawnLocationInGroup(other, worldB.spawnLocation), "alpha does not keep a respawn point")
    }

    // ------------------------------------------------------------------ F5 last location

    private fun near(world: World, dx: Double, dz: Double) = world.spawnLocation.clone().add(dx, 0.0, dz)

    private fun storedLocation(data: PlayerData?) = data?.extra?.get("location") as? Map<*, *>

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("last location: stored on leaving the group (where the player left), and on quit")
    fun locationStored(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true)
        val fx = fixture(type, "location")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.teleport(near(worldA, 5.0, 7.0))

        fx.moveTo(player, worldB.spawnLocation)
        val stored = storedLocation(fx.stored(player, "alpha"))
        assertEquals("world_a", stored?.get("world"))
        assertEquals(near(worldA, 5.0, 7.0).x, (stored?.get("x") as Number).toDouble())

        fx.moveTo(player, near(worldA2, 1.0, 1.0))
        player.teleport(near(worldA2, 2.0, 3.0))
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        assertEquals("world_a2", storedLocation(fx.stored(player, "alpha"))?.get("world"))
        assertNull(storedLocation(fx.stored(player, "beta")), "beta does not keep one")
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("restore-location always: back where they left on re-entry; not on join")
    fun restoreAlways(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS)
        val fx = fixture(type, "restore-always")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)

        fx.moveTo(player, near(worldA2, 20.0, 20.0))
        assertEquals("world_a", player.world.name)
        assertEquals(left.toVector(), player.location.toVector())

        // A rejoin is not a world change: they stay where the server put them.
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        player.teleport(near(worldA2, 9.0, 9.0))
        fx.service.handlePlayerJoin(player)
        fx.tick()
        assertEquals(near(worldA2, 9.0, 9.0).toVector(), player.location.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("restore-location at-spawn: only an arrival at the world's spawn is replaced")
    fun restoreAtSpawn(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.AT_SPAWN)
        val fx = fixture(type, "restore-spawn")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)

        fx.moveTo(player, worldB.spawnLocation)
        fx.moveTo(player, near(worldA2, 30.0, 30.0))
        assertEquals(near(worldA2, 30.0, 30.0).toVector(), player.location.toVector(), "a targeted teleport is left alone")

        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)
        fx.moveTo(player, worldA2.spawnLocation)
        assertEquals("world_a", player.world.name, "an arrival at spawn goes back to the last location")
        assertEquals(left.toVector(), player.location.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("restore-location: an unsafe last location is not used")
    fun restoreUnsafe(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS)
        val fx = fixture(type, "restore-unsafe")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)
        worldA.getBlockAt(left.blockX, (left.y + 0.5).toInt(), left.blockZ).type = Material.STONE

        fx.moveTo(player, worldA2.spawnLocation)
        assertEquals("world_a2", player.world.name)
        assertTrue("location-unsafe" in messages)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("/ashinv return: back to the previous group's last location, with the usual switch")
    fun returnCommand(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true)
        val fx = fixture(type, "return")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        assertEquals(InventoryService.ReturnResult.NO_PREVIOUS_GROUP, fx.service.returnToGroup(player).result)
        assertEquals(InventoryService.ReturnResult.SAME_GROUP, fx.service.returnToGroup(player, "alpha").result)

        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 1))
        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(InventoryService.ReturnResult.SAME_GROUP, fx.service.returnToGroup(player, "beta").result)

        val (result, group) = fx.service.returnToGroup(player)
        assertEquals(InventoryService.ReturnResult.TELEPORTED, result)
        assertEquals("alpha", group)
        assertEquals(left.toVector(), player.location.toVector())
        // The teleport's world change switches them as usual.
        fx.service.handleWorldChange(player, "world_b", "world_a")
        fx.tick()
        assertEquals("alpha", fx.service.getCurrentGroup(player))
        assertEquals(mapOf(0 to Material.DIAMOND), player.items())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("/ashinv return: exactly there when safe, else the nearest safe spot, and a refusal is passed on")
    fun returnThroughTheSafeTeleport(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true)
        val fx = fixture(type, "return-safe")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)

        teleportAnswer = teleportEnding(TeleportResult.Outcome.ENTRY_REFUSED)
        val refused = fx.service.returnToGroup(player)
        assertEquals(InventoryService.ReturnResult.FAILED, refused.result)
        assertEquals("mortar.teleport.denied", refused.refusal!!.key())
        assertEquals("world_b", player.world.name)

        worldA.getBlockAt(left.blockX, (left.y + 0.5).toInt(), left.blockZ).type = Material.STONE
        teleportAnswer = teleportEnding(TeleportResult.Outcome.NO_SAFE_SPOT)
        assertEquals(InventoryService.ReturnResult.UNSAFE, fx.service.returnToGroup(player).result)
        assertEquals(listOf("command nearest=false", "command nearest=true"), asked)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("restore-location leaves a player alone whom another plugin moved to an exact place, once")
    fun exactArrival(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS)
        val fx = fixture(type, "restore-exact")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)

        fx.service.expectExactArrival(player.uniqueId, "world_a2")
        fx.moveTo(player, near(worldA2, 20.0, 20.0))
        assertEquals(near(worldA2, 20.0, 20.0).toVector(), player.location.toVector())

        fx.moveTo(player, worldB.spawnLocation)
        fx.moveTo(player, near(worldA2, 30.0, 30.0))
        assertEquals("the last place in the group again" to near(worldA2, 20.0, 20.0).toVector(), "the last place in the group again" to player.location.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("/ashinv return and restore-location find the last location after another group enforced a gamemode")
    fun lastLocationAcrossGameModeSlots(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS)
        betaSettings = GroupSettings(enforceGameMode = GameMode.CREATIVE)
        val fx = fixture(type, "return-enforced")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()

        // Left alpha in survival; beta made them creative. Alpha's creative slot has no location.
        val left = near(worldA, 5.0, 7.0)
        player.teleport(left)
        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(GameMode.CREATIVE, player.gameMode)

        val (result, _) = fx.service.returnToGroup(player)
        assertEquals(InventoryService.ReturnResult.TELEPORTED, result)
        assertEquals(left.toVector(), player.location.toVector())

        // The same on a plain world change back into alpha (restore-location: always).
        fx.service.handleWorldChange(player, "world_b", "world_a")
        fx.tick()
        fx.moveTo(player, worldB.spawnLocation)
        fx.moveTo(player, near(worldA, -4.0, 2.0))
        assertEquals("alpha", fx.service.getCurrentGroup(player))
        assertEquals(left.toVector(), player.location.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("/ashinv return: a group with no stored location says so")
    fun returnNoLocation(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "return-none")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        assertEquals(InventoryService.ReturnResult.NO_LOCATION, fx.service.returnToGroup(player, "beta").result)
        assertEquals(InventoryService.ReturnResult.UNKNOWN_GROUP, fx.service.returnToGroup(player, "nope").result)
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("a group change in place (region, condition) switches through the guarded path and keeps the player where they are")
    fun reevaluateSwitchesInPlace(type: StorageType): Unit = runBlocking {
        alphaSettings = GroupSettings(saveLocation = true, restoreLocation = LocationRestoreMode.ALWAYS)
        val fx = fixture(type, "reevaluate")
        val player = player(worldA)
        fx.service.handlePlayerJoin(player)
        fx.tick()
        player.inventory.setItem(0, ItemStack(Material.DIAMOND, 3))

        // Nothing changed: no switch.
        assertEquals(false, fx.service.reevaluateGroup(player, InventorySwitchEvent.SwitchReason.REGION))
        assertEquals("alpha", fx.service.getCurrentGroup(player))

        // Stepped into a region bound to beta.
        val spot = player.location.clone()
        every { fx.groupService.getGroupForPlayer(player) } returns fx.groupService.getGroup("beta")!!
        assertTrue(fx.service.reevaluateGroup(player, InventorySwitchEvent.SwitchReason.REGION))
        fx.tick()
        assertEquals("beta", fx.service.getCurrentGroup(player))
        assertTrue(player.items().isEmpty())
        assertEquals(spot.toVector(), player.location.toVector())
        assertEquals(Material.DIAMOND, fx.stored(player, "alpha")!!.mainInventory[0]?.type)

        // Stepped out again: alpha's inventory comes back, still where they stand.
        every { fx.groupService.getGroupForPlayer(player) } returns fx.groupService.getGroup("alpha")!!
        assertTrue(fx.service.reevaluateGroup(player, InventorySwitchEvent.SwitchReason.REGION))
        fx.tick()
        assertEquals("alpha", fx.service.getCurrentGroup(player))
        assertEquals(mapOf(0 to Material.DIAMOND), player.items())
        assertEquals(spot.toVector(), player.location.toVector())
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML"])
    @DisplayName("a group change in place leaves a player whose join load has not run alone")
    fun reevaluateBeforeJoinDoesNothing(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "reevaluate-early")
        val player = player(worldA)
        every { fx.groupService.getGroupForPlayer(player) } returns fx.groupService.getGroup("beta")!!
        assertEquals(false, fx.service.reevaluateGroup(player, InventorySwitchEvent.SwitchReason.CONDITION))
        assertNull(fx.service.getCurrentGroup(player))
    }
}
