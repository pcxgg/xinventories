package sh.pcx.ashlar.inventories.unit.util

import io.mockk.every
import io.mockk.mockk
import org.bukkit.GameMode
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.HistoryText
import sh.pcx.ashlar.inventories.testsupport.englishRawMessages
import java.io.File
import java.time.Instant
import java.util.UUID

/** The age, contents and death cause commands and menus show, from the message files. */
@DisplayName("HistoryText")
class HistoryTextTest {

    private val german: MessageService = run {
        val file = YamlConfiguration.loadConfiguration(File("src/main/resources/messages_de.yml"))
        mockk(relaxed = true) {
            every { getRawFor(any(), any()) } answers { file.getString("messages.${secondArg<String>()}")!! }
        }
    }

    private val now = Instant.parse("2026-12-08T12:00:00Z")
    private val uuid = UUID(1, 2)

    private fun death(killer: String?, killerUuid: UUID?, cause: String?) = DeathRecord(
        id = "d", playerUuid = uuid, timestamp = now, world = "world", x = 0.0, y = 0.0, z = 0.0,
        deathCause = cause, killerName = killer, killerUuid = killerUuid, group = "g", gameMode = GameMode.SURVIVAL,
        inventoryData = PlayerData(uuid, "P", "g", GameMode.SURVIVAL)
    )

    @Test
    fun `the age is in the recipient's language`() {
        assertEquals("just now", HistoryText.age(englishRawMessages(), null, now.minusSeconds(5), now))
        assertEquals("5 minutes ago", HistoryText.age(englishRawMessages(), null, now.minusSeconds(300), now))
        assertEquals("vor 3 Stunden", HistoryText.age(german, null, now.minusSeconds(3 * 3600), now))
        assertEquals("vor 2 Wochen", HistoryText.age(german, null, now.minusSeconds(14 * 86400), now))
    }

    @Test
    fun `the contents and the death cause are in the recipient's language`() {
        assertEquals("empty", HistoryText.contents(englishRawMessages(), null, PlayerData(uuid, "P", "g", GameMode.SURVIVAL)))
        assertEquals("leer", HistoryText.contents(german, null, PlayerData(uuid, "P", "g", GameMode.SURVIVAL)))
        assertEquals("Getötet von Spieler Steve", HistoryText.deathCause(german, null, death("Steve", UUID(3, 4), null)))
        assertEquals("Killed by Zombie", HistoryText.deathCause(englishRawMessages(), null, death("Zombie", null, null)))
        assertEquals("Fall", HistoryText.deathCause(german, null, death(null, null, "FALL")))
        assertEquals("Unbekannte Ursache", HistoryText.deathCause(german, null, death(null, null, null)))
    }
}
