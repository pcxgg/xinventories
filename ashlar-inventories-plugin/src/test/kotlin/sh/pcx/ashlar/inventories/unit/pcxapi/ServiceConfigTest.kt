package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig

/** The `service:` section of config.yml. */
@DisplayName("service settings")
class ServiceConfigTest {

    @Test
    fun `everything is on by default`() {
        val settings = ServiceConfig()
        assertTrue(settings.checks && settings.changelogOn && settings.languagesOn && settings.reportsOn)
    }

    @Test
    fun `each part also needs the master switch`() {
        val off = ServiceConfig(enabled = false)
        assertFalse(off.updatesOn || off.announcementsOn || off.compatibilityOn || off.changelogOn || off.languagesOn || off.reportsOn)
        assertFalse(off.checks, "the start-up check does not run")
    }

    @Test
    fun `the start-up check runs while any part that needs it is on`() {
        assertTrue(ServiceConfig(updates = false, announcements = false).checks)
        assertFalse(ServiceConfig(updates = false, announcements = false, compatibility = false).checks)
        val commandsOnly = ServiceConfig(updates = false, announcements = false, compatibility = false)
        assertTrue(commandsOnly.changelogOn && commandsOnly.languagesOn && commandsOnly.reportsOn)
    }
}
