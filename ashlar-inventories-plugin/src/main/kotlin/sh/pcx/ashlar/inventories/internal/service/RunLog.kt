package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Which runs of this server ended without a clean stop (killed, crashed, power lost).
 *
 * [begin] gives this run an id and writes it to [file] as running; [finish] marks it as stopped
 * once every save is in storage or in the journal. A run still marked as running at the next start
 * crashed. [HeldMark] asks for it: saves of that run may be missing from storage.
 *
 * It also remembers where the records were, so an empty storage opened instead is noticed.
 */
class RunLog(private val file: File?) {

    /** This run. */
    var id: String = ""
        private set

    private var crashed: List<String> = emptyList()

    /** Where the players' records are ([sh.pcx.ashlar.inventories.internal.storage.WrongStore]), null while unknown. */
    var recordsIn: String? = null
        set(value) {
            if (field == value) return
            field = value
            if (id.isNotEmpty()) write(clean = false)
        }

    /** Starts a run. @return whether the last one crashed */
    fun begin(): Boolean {
        val yaml = YamlConfiguration()
        val known = file?.takeIf { it.exists() }?.let { source ->
            try {
                yaml.load(source)
                true
            } catch (e: Exception) {
                // Nothing is known about the last run: stored records win, as after a clean stop.
                Logging.warning("${source.name} could not be read (${e.message}); the last run counts as stopped cleanly")
                false
            }
        } ?: false
        val last = yaml.getString(RUN).takeIf { known && !yaml.getBoolean(CLEAN) }
        crashed = (listOfNotNull(last) + yaml.getStringList(CRASHED)).distinct().take(KEPT)
        recordsIn = yaml.getString(RECORDS_IN).takeIf { known }
        id = UUID.randomUUID().toString().substring(0, ID_LENGTH)
        write(clean = false)
        return last != null
    }

    fun hasCrashed(run: String): Boolean = run in crashed

    /** This run stopped, and none of its saves are missing. */
    fun finish() {
        if (id.isNotEmpty()) write(clean = true)
    }

    private fun write(clean: Boolean) {
        val target = file ?: return
        val yaml = YamlConfiguration()
        yaml.options().setHeader(listOf("Written by Ashlar Inventories: whether the server stopped cleanly. Do not edit."))
        yaml.set(RUN, id)
        yaml.set(CLEAN, clean)
        yaml.set(CRASHED, crashed)
        yaml.set(RECORDS_IN, recordsIn)
        try {
            target.absoluteFile.parentFile.mkdirs()
            val temp = File(target.absoluteFile.parentFile, "${target.name}.tmp")
            FileOutputStream(temp).use {
                it.write(yaml.saveToString().toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: java.io.IOException) {
            Logging.warning("Could not write ${target.name} (${e.message}): a crash of this run would not be noticed")
        }
    }

    companion object {
        const val FILE_NAME = "last-run.yml"
        private const val RUN = "run"
        private const val CLEAN = "stopped-cleanly"
        private const val CRASHED = "crashed-runs"
        private const val RECORDS_IN = "records-in"

        /** How many crashed runs are remembered; players who have not joined since are loaded as usual. */
        private const val KEPT = 200
        private const val ID_LENGTH = 13
    }
}
