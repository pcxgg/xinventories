package sh.pcx.ashlar.inventories.internal.upgrade

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.FileVisitOption
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant

/**
 * Takes the plugin folder of xInventories (`plugins/xInventories`) over into
 * `plugins/Ashlar-Inventories` on the first start: every file is copied, flushed to the disk and
 * compared, and the old folder is left exactly as it is, so it stays a complete backup and going
 * back to the old jar works.
 *
 * It runs before anything of the plugin does. Nothing starts on part of a copy: [MARKER_RUNNING] is
 * there until every file is over, and a start that finds it copies again. A failure stops the
 * plugin, because starting with an empty folder would hand every player an empty inventory.
 */
class FolderTakeover(
    private val folder: Path,
    private val old: Path,
    private val log: (String) -> Unit,
    private val usableSpace: (Path) -> Long = { Files.getFileStore(it).usableSpace }
) {

    companion object {
        /** The plugin's name and folder until 1.3. */
        const val OLD_NAME = "xInventories"

        /** Present while a copy is not finished. */
        const val MARKER_RUNNING = ".xinventories-takeover-unfinished"

        /** Written when the copy is complete; never copies again while it is there. */
        const val MARKER_DONE = "taken-over-from-xInventories.txt"

        /** What the old folder holds that the new plugin makes itself: the drivers it downloaded. */
        private val LEFT_OUT = setOf("libraries")
        private const val CONFIG = "config.yml"
        private const val BUFFER = 1 shl 16
    }

    /** The folder cannot be taken over; the plugin must not start. */
    class TakeoverException(message: String, cause: Throwable? = null) : IOException(message, cause)

    enum class Outcome {
        /** The old folder was copied now. */
        TAKEN_OVER,

        /** There is no old folder, or this one has been in use already. */
        NOTHING_TO_DO
    }

    /** Copies the old folder when this one was never used. Blocking: at the plugin's start. */
    fun run(): Outcome {
        val unfinished = Files.exists(folder.resolve(MARKER_RUNNING))
        if (Files.exists(folder.resolve(MARKER_DONE)) || !Files.isDirectory(old)) {
            if (unfinished) {
                throw TakeoverException(
                    "$folder holds an unfinished copy of the old plugin's folder, and $old is gone. " +
                        "Put it back, or empty $folder to start without the old data."
                )
            }
            return Outcome.NOTHING_TO_DO
        }
        if (!unfinished && inUse()) {
            log(
                "$old is there, but $folder has a $CONFIG or a data folder of its own, so nothing is taken over. If the old " +
                    "inventories should be: stop the server, move $folder away and start again."
            )
            return Outcome.NOTHING_TO_DO
        }
        try {
            copyAll()
        } catch (e: TakeoverException) {
            throw e
        } catch (e: Exception) {
            throw TakeoverException("$old could not be copied to $folder: ${e.message ?: e}", e)
        }
        return Outcome.TAKEN_OVER
    }

    /** Whether the new folder has settings or player data of its own. */
    private fun inUse(): Boolean = Files.exists(folder.resolve(CONFIG)) || Files.exists(folder.resolve("data"))

    private fun files(): List<Path> = Files.walk(old, FileVisitOption.FOLLOW_LINKS).use { walk ->
        walk.filter { Files.isRegularFile(it) }
            .map { old.relativize(it) }
            .filter { it.getName(0).toString() !in LEFT_OUT }
            .sorted()
            .toList()
    }

    private fun copyAll() {
        val files = files()
        if (files.isEmpty()) return
        val bytes = files.sumOf { Files.size(old.resolve(it)) }
        Files.createDirectories(folder)
        val free = usableSpace(folder)
        // A tenth over for the file system's own needs, and for the databases to grow at once.
        if (free < bytes + bytes / 10) {
            throw TakeoverException(
                "the disk has ${mebibytes(free)} MiB free, but $old holds ${mebibytes(bytes)} MiB: make room and start again"
            )
        }
        log("Taking over $old: ${files.size} files, ${mebibytes(bytes)} MiB. The old folder is only read.")
        write(folder.resolve(MARKER_RUNNING), "The copy of $old is not finished; the next start copies it again.\n")

        // config.yml last: it is what makes a folder look used, also to a person.
        val (config, rest) = files.partition { it.toString() == CONFIG }
        (rest + config).forEach { copy(old.resolve(it), folder.resolve(it.toString())) }

        val changed = files().filter { Files.mismatch(old.resolve(it), folder.resolve(it.toString())) != -1L }
        if (changed.isNotEmpty()) {
            throw TakeoverException(
                "${changed.size} file(s) of $old differ from their copy (${changed.take(3).joinToString()}): " +
                    "does another server still use the folder? Stop it and start again"
            )
        }
        write(
            folder.resolve(MARKER_DONE),
            "Copied from $old on ${Instant.now()}: ${files.size} files, $bytes bytes.\n" +
                "The old folder is not used any more. Keep it until you are sure you will not go back; then delete it.\n" +
                "Do not delete this file: without it and without config.yml the old folder would be copied again.\n"
        )
        Files.delete(folder.resolve(MARKER_RUNNING))
        log("Took over ${files.size} files from $old. It was not changed; keep it as a backup until you no longer need it.")
        val settings = folder.resolve(CONFIG).takeIf { Files.exists(it) }?.let { Files.readString(it).lines() }.orEmpty()
        if (settings.any { "plugins/$OLD_NAME/" in it && !it.trimStart().startsWith("#") }) {
            log("config.yml names a file in plugins/$OLD_NAME/: change that path before you delete the old folder.")
        }
    }

    private fun copy(from: Path, to: Path) {
        Files.createDirectories(to.parent)
        val temp = to.resolveSibling("${to.fileName}.takeover")
        FileChannel.open(from, StandardOpenOption.READ).use { source ->
            FileChannel.open(
                temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE
            ).use { target ->
                val buffer = ByteBuffer.allocate(BUFFER)
                while (source.read(buffer) >= 0) {
                    buffer.flip()
                    while (buffer.hasRemaining()) target.write(buffer)
                    buffer.clear()
                }
                target.force(true)
            }
        }
        Files.setLastModifiedTime(temp, Files.getLastModifiedTime(from))
        Files.move(temp, to, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun write(file: Path, text: String) {
        FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use {
            it.write(StandardCharsets.UTF_8.encode(text))
            it.force(true)
        }
    }

    private fun mebibytes(bytes: Long): Long = (bytes + (1 shl 20) - 1) / (1 shl 20)
}
