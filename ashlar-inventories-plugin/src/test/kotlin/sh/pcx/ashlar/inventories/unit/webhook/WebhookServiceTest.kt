package sh.pcx.ashlar.inventories.unit.webhook

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.WebhookConfig
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import sh.pcx.ashlar.inventories.internal.service.DupeDetection
import sh.pcx.ashlar.inventories.internal.service.DupeDetectionType
import sh.pcx.ashlar.inventories.internal.service.DupeSeverity
import sh.pcx.ashlar.inventories.internal.webhook.DiscordWebhook
import sh.pcx.ashlar.inventories.internal.webhook.WebhookService
import java.time.Instant
import java.util.UUID

@DisplayName("Webhook messages for audit entries and dupe detections")
class WebhookServiceTest {

    private val webhook = mockk<DiscordWebhook>(relaxed = true)
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private var config = MainConfig(webhooks = WebhookConfig(enabled = true, url = "https://x.example/hook", serverName = "lobby"))
    private lateinit var service: WebhookService
    private val target = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        every { plugin.configManager.mainConfig } answers { config }
        service = WebhookService(plugin, webhook)
    }

    private fun entry(action: AuditAction) = AuditEntry.console(target, "Alex", action, group = "survival", details = "why")

    @Test
    fun `by default only destructive audit actions are sent`() {
        service.audit(entry(AuditAction.INVENTORY_SAVE))
        service.audit(entry(AuditAction.ADMIN_EDIT))
        verify(exactly = 0) { webhook.send(any(), any(), any(), any()) }

        val values = slot<Map<String, String>>()
        service.audit(entry(AuditAction.INVENTORY_CLEAR))
        verify(exactly = 1) { webhook.send(any(), "audit", any(), capture(values)) }
        assertEquals("INVENTORY_CLEAR", values.captured["action"])
        assertEquals("CONSOLE", values.captured["actor"])
        assertEquals("Alex", values.captured["target"])
        assertEquals(" in survival", values.captured["in_group"])
        assertEquals("lobby", values.captured["server"])
    }

    @Test
    fun `a configured action list replaces the default`() {
        config = config.copy(webhooks = config.webhooks.copy(audit = WebhookConfig.AuditWebhook(actions = setOf(AuditAction.ADMIN_EDIT))))
        service.audit(entry(AuditAction.INVENTORY_CLEAR))
        service.audit(entry(AuditAction.ADMIN_EDIT))
        verify(exactly = 1) { webhook.send(any(), "audit", any(), any()) }
    }

    @Test
    fun `dupe detections below the minimum severity are not sent`() {
        fun detection(severity: DupeSeverity) =
            DupeDetection(target, "Alex", DupeDetectionType.RAPID_SWITCH, Instant.now(), "fast", severity)
        service.dupe(detection(DupeSeverity.LOW))
        verify(exactly = 0) { webhook.send(any(), any(), any(), any()) }
        val values = slot<Map<String, String>>()
        service.dupe(detection(DupeSeverity.HIGH))
        verify(exactly = 1) { webhook.send(any(), "dupe", any(), capture(values)) }
        assertEquals("RAPID_SWITCH", values.captured["type"])
        assertEquals("HIGH", values.captured["severity"])
    }

    @Test
    fun `nothing is sent while webhooks are off`() {
        config = MainConfig()
        service.audit(entry(AuditAction.INVENTORY_CLEAR))
        service.dupe(DupeDetection(target, "Alex", DupeDetectionType.ITEM_ANOMALY, Instant.now(), "x", DupeSeverity.HIGH))
        verify(exactly = 0) { webhook.send(any(), any(), any(), any()) }
    }
}
