package sh.pcx.xinventories.internal.util

import org.bukkit.command.CommandSender
import sh.pcx.xinventories.internal.model.DeathRecord
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.service.MessageService
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * How long ago a version or death was taken, what it holds and what caused a death, in the
 * recipient's language from the message files (`history-*`; plain text). Commands and menus show
 * these instead of the English the models used to build.
 */
object HistoryText {

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

    /**
     * When [timestamp] was, "2026-12-09 10:15:00" in the server's time zone: for menu titles, which
     * must not change while the menu is open or between openings, as an age ("just now") does.
     */
    fun stamp(timestamp: Instant): String = STAMP.format(timestamp)

    /** "just now", "5 minutes ago", ... for [timestamp], seen at [now]. */
    fun age(messages: MessageService, recipient: CommandSender?, timestamp: Instant, now: Instant = Instant.now()): String {
        val seconds = Duration.between(timestamp, now).seconds.coerceAtLeast(0)
        val (key, count) = when {
            seconds < 60 -> return messages.getRawFor(recipient, "history-age-now")
            seconds < 3_600 -> "history-age-minutes" to seconds / 60
            seconds < 86_400 -> "history-age-hours" to seconds / 3_600
            seconds < 604_800 -> "history-age-days" to seconds / 86_400
            else -> "history-age-weeks" to seconds / 604_800
        }
        val text = when (key) {
            "history-age-minutes" -> messages.getRawFor(recipient, "history-age-minutes")
            "history-age-hours" -> messages.getRawFor(recipient, "history-age-hours")
            "history-age-days" -> messages.getRawFor(recipient, "history-age-days")
            else -> messages.getRawFor(recipient, "history-age-weeks")
        }
        return text.replace("{count}", count.toString())
    }

    /** "12 items, 4 armor, off hand", or "empty", for what [data] holds. */
    fun contents(messages: MessageService, recipient: CommandSender?, data: PlayerData): String {
        val parts = mutableListOf<String>()
        if (data.mainInventory.isNotEmpty()) {
            parts += messages.getRawFor(recipient, "history-contents-items").replace("{count}", data.mainInventory.size.toString())
        }
        if (data.armorInventory.isNotEmpty()) {
            parts += messages.getRawFor(recipient, "history-contents-armor").replace("{count}", data.armorInventory.size.toString())
        }
        if (data.offhand != null) parts += messages.getRawFor(recipient, "history-contents-offhand")
        if (data.enderChest.isNotEmpty()) {
            parts += messages.getRawFor(recipient, "history-contents-ender").replace("{count}", data.enderChest.size.toString())
        }
        return if (parts.isEmpty()) messages.getRawFor(recipient, "history-contents-empty") else parts.joinToString(", ")
    }

    /** Who or what killed the player of [record]. The damage cause itself is Minecraft's name for it. */
    fun deathCause(messages: MessageService, recipient: CommandSender?, record: DeathRecord): String {
        val killer = record.killerName
        return when {
            killer != null && record.killerUuid != null ->
                messages.getRawFor(recipient, "history-death-by-player").replace("{killer}", killer)
            killer != null -> messages.getRawFor(recipient, "history-death-by").replace("{killer}", killer)
            record.deathCause != null -> record.deathCause.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
            else -> messages.getRawFor(recipient, "history-death-unknown")
        }
    }
}
