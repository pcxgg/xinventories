package sh.pcx.ashlar.inventories.unit.platform

import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.plugin.Plugin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler
import sh.pcx.ashlar.inventories.internal.platform.paper.RegionPlatformScheduler
import sh.pcx.ashlar.inventories.testkit.SchedulerContract

/** The kit's scheduler contract on the Bukkit scheduler (Paper and Spigot). */
@DisplayName("Scheduler contract (Bukkit: Paper, Spigot)")
class BukkitSchedulerContractTest : SchedulerContract() {
    override fun create(plugin: Plugin): PlatformScheduler = BukkitPlatformScheduler(plugin)
}

/** The kit's scheduler contract on Folia's region schedulers (as MockBukkit provides them). */
@DisplayName("Scheduler contract (Folia regions)")
class RegionSchedulerContractTest : SchedulerContract() {

    override fun create(plugin: Plugin): PlatformScheduler = RegionPlatformScheduler(plugin)

    @Test
    fun `an entity task is forgotten when the entity is retired`() {
        val region = scheduler as RegionPlatformScheduler
        val world = server.addSimpleWorld("world")
        val zombie = world.spawnEntity(Location(world, 0.0, 64.0, 0.0), EntityType.ZOMBIE)
        region.runForEntityLater(zombie, 2, null) {}
        assertEquals(1, region.outstanding())

        // The server retires the entity: only the retired callback runs, never the task.
        zombie.remove()
        server.scheduler.performTicks(3)

        assertEquals(0, region.outstanding(), "a retired task must not hold on to the entity")
    }
}
