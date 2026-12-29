package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.service.ExpirationService
import sh.pcx.ashlar.inventories.internal.util.CronExpression
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.logging.Logger

/**
 * `expiration.schedule` decides when the automatic cleanup runs. It used to run an hour after
 * start and then every hour, whatever the schedule said.
 */
@DisplayName("Expiration schedule")
class ExpirationScheduleTest {

    private val zone = ZoneId.of("UTC")

    /** Wednesday 2026-12-09 10:30 UTC. */
    private val wednesday = ZonedDateTime.of(2026, 12, 9, 10, 30, 15, 0, zone)

    @Test
    fun `nextMatch finds the next minute the expression matches`() {
        val sundayAtFour = CronExpression.parse("0 4 * * 0")!!
        assertEquals(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, zone), sundayAtFour.nextMatch(wednesday))
        assertEquals(ZonedDateTime.of(2026, 12, 9, 10, 31, 0, 0, zone), CronExpression.parse("* * * * *")!!.nextMatch(wednesday))
        assertEquals(ZonedDateTime.of(2026, 12, 9, 10, 45, 0, 0, zone), CronExpression.parse("*/15 * * * *")!!.nextMatch(wednesday))
        assertEquals(ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, zone), CronExpression.parse("0 0 1 JAN *")!!.nextMatch(wednesday))
        assertNull(CronExpression.parse("0 0 31 2 *")!!.nextMatch(wednesday), "31 February never comes")
    }

    @Test
    fun `the next run in the status follows expiration_schedule`() {
        Logging.init(Logger.getLogger("ExpirationScheduleTest"), false)
        val config = YamlConfiguration().apply {
            set("expiration.enabled", true)
            set("expiration.schedule", "0 4 * * 0")
        }
        val plugin = mockk<XInventories>(relaxed = true) { every { this@mockk.plugin.config } returns config }
        val service = ExpirationService(
            plugin, CoroutineScope(Dispatchers.Unconfined), mockk(relaxed = true), mockk(relaxed = true),
            Clock.fixed(wednesday.toInstant(), zone)
        )
        service.reload()
        try {
            assertEquals(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, zone).toInstant(), service.getStatus().nextScheduledRun)
        } finally {
            service.shutdown()
        }
    }
}
