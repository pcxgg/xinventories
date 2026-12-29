package sh.pcx.ashlar.inventories.internal.pcxapi

import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What the PCX service's answer means for this server's admins: the update notice, the
 * announcements, and the compatibility and unsafe-version warnings. [handle] turns each answer
 * into console lines; [forJoin] into the messages a player with `ashlar.inventories.notify` is sent on
 * join. Each part follows its switch under `service:`.
 *
 * - The update notice and the two warnings are logged once per server start (the check repeats
 *   every few hours and only a change is logged again) and shown on every admin join.
 * - An announcement is logged and shown once per id: its id is remembered in [SHOWN_FILE], so it
 *   is not repeated after a restart. A `critical` one is repeated on every start and is never
 *   remembered. Each admin sees each announcement once per server start, on their next join.
 *
 * Any thread: [handle] runs on the HTTP client's thread, [forJoin] on the joining player's.
 *
 * @param running this plugin's version
 * @param minecraft the server's Minecraft version (`26.3`)
 * @param dataFolder where [SHOWN_FILE] is kept
 */
class ServiceNotices(
    private val settings: () -> ServiceConfig,
    private val running: String,
    private val minecraft: String,
    dataFolder: File,
    private val log: Log = Log.DEFAULT
) {

    /** Where the console lines go. */
    class Log(val info: (String) -> Unit, val warn: (String) -> Unit, val debug: (String) -> Unit) {
        companion object {
            val DEFAULT = Log({ Logging.info(it) }, { Logging.warning(it) }, { Logging.debug(it) })
        }
    }

    /** A message for an admin: a message key and its placeholders. */
    data class Notice(val key: String, val placeholders: Map<String, String>)

    private val shownFile = File(dataFolder, SHOWN_FILE)
    private val remembered = LinkedHashSet<String>()

    /** What has been logged this start, so a repeated check only logs a change. */
    private val logged: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The announcements of this start, for admins who join. */
    private val current = LinkedHashMap<String, PluginInfo.Announcement>()

    /** Announcement ids each admin has been shown this start. */
    private val shown = ConcurrentHashMap<UUID, MutableSet<String>>()

    @Volatile
    private var info: PluginInfo? = null

    init {
        try {
            if (shownFile.isFile) {
                shownFile.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() }.forEach { remembered += it }
            }
        } catch (e: IOException) {
            log.debug("Cannot read $SHOWN_FILE: ${e.message}")
        }
    }

    /** Logs what a new answer says. Any thread; never throws. */
    @Synchronized
    fun handle(answer: PluginInfo) {
        info = answer
        val on = settings()
        val name = answer.name ?: "Ashlar Inventories"
        if (on.updatesOn) {
            if (answer.newerThan(running)) {
                once("update:${answer.latest}") {
                    log.info(
                        "$name ${answer.latest} is available (this server runs $running): ${updateUrl(answer)}" +
                            (answer.latestNotes?.let { " - $it" } ?: "")
                    )
                }
            } else {
                log.debug("$name is up to date ($running)")
            }
        }
        if (on.compatibilityOn) {
            newerNeeded(answer)?.let { required ->
                once("needs:$required") {
                    log.warn(
                        "$name $running does not support Minecraft $minecraft; $required or newer does. " +
                            "Update: ${updateUrl(answer)}"
                    )
                }
            }
            answer.unsafeFor(running)?.let { unsafe ->
                once("unsafe:${unsafe.range}") {
                    log.warn(
                        "$name $running has a known problem" +
                            (unsafe.reason?.let { ": $it" } ?: "") +
                            (unsafe.fixedIn?.let { "; update to $it" } ?: " (no fix yet)") +
                            ". ${ServiceClient.DOCS_URL}"
                    )
                }
            }
        }
        if (on.announcementsOn) {
            var remember = false
            for (announcement in answer.announcementsFor(running)) {
                val critical = announcement.level == PluginInfo.Level.CRITICAL
                if (announcement.id in current || (!critical && announcement.id in remembered)) continue
                current[announcement.id] = announcement
                val line = "[${announcement.level.name.lowercase(Locale.ROOT)}] ${announcement.text}" +
                    (announcement.url?.let { " $it" } ?: "")
                if (announcement.level == PluginInfo.Level.INFO) log.info(line) else log.warn(line)
                if (!critical) {
                    remembered += announcement.id
                    remember = true
                }
            }
            if (remember) saveShown()
        }
    }

    /** What a player with `ashlar.inventories.notify` is told on join. Any thread. */
    fun forJoin(player: UUID): List<Notice> {
        val answer = info ?: return emptyList()
        val on = settings()
        val out = mutableListOf<Notice>()
        if (on.compatibilityOn) {
            newerNeeded(answer)?.let { required ->
                out += Notice(
                    "service-incompatible",
                    mapOf("version" to running, "minecraft" to minecraft, "required" to required, "url" to updateUrl(answer))
                )
            }
            answer.unsafeFor(running)?.let { unsafe ->
                out += Notice(
                    if (unsafe.fixedIn == null) "service-unsafe-unfixed" else "service-unsafe",
                    mapOf(
                        "version" to running, "reason" to (unsafe.reason ?: ""),
                        "fixed" to (unsafe.fixedIn ?: ""), "url" to ServiceClient.DOCS_URL
                    )
                )
            }
        }
        if (on.updatesOn && answer.newerThan(running)) {
            out += Notice("update-available", mapOf("latest" to answer.latest, "version" to running, "url" to updateUrl(answer)))
        }
        if (on.announcementsOn) {
            val announcements = synchronized(this) { current.values.toList() }
            val told = shown.computeIfAbsent(player) { ConcurrentHashMap.newKeySet() }
            for (announcement in announcements) {
                if (told.add(announcement.id)) {
                    out += Notice(
                        if (announcement.level == PluginInfo.Level.CRITICAL) "service-announcement-critical"
                        else "service-announcement",
                        mapOf("text" to announcement.text, "url" to (announcement.url ?: ServiceClient.DOCS_URL))
                    )
                }
            }
        }
        return out
    }

    /** The release this Minecraft version needs, when it is newer than the running one. */
    private fun newerNeeded(answer: PluginInfo): String? =
        answer.requiredFor(minecraft)?.takeIf { Versions.compare(running, it) < 0 }

    private fun updateUrl(answer: PluginInfo): String = answer.latestUrl ?: ServiceClient.DOWNLOAD_URL

    private inline fun once(key: String, action: () -> Unit) {
        if (logged.add(key)) action()
    }

    private fun saveShown() {
        try {
            shownFile.parentFile?.mkdirs()
            shownFile.writeText(remembered.joinToString("\n") + "\n", Charsets.UTF_8)
        } catch (e: IOException) {
            log.debug("Cannot write $SHOWN_FILE: ${e.message}")
        }
    }

    companion object {
        /** The ids of announcements already shown, one per line, in the data folder. */
        const val SHOWN_FILE = "announcements-shown.txt"
    }
}
