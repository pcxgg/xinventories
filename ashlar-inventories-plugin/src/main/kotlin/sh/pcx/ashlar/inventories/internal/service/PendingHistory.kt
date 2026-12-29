package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.util.HistorySerializer
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Inventory versions and death records storage has not taken yet: taken while it could not be
 * reached, or refused by it. They are kept in memory and in [file] (`pending-history.yml` in the
 * plugin folder, present only while some wait), and written once storage answers, also after a
 * restart. The counterpart of [PendingJournal] for the player records.
 */
class PendingHistory(private val file: File?) {

    private val versions = ConcurrentHashMap<String, InventoryVersion>()
    private val deaths = ConcurrentHashMap<String, DeathRecord>()
    private val fileLock = Any()

    /** Reads [file]; entries that cannot be read are reported and the file is kept aside. */
    fun load() {
        val source = file ?: return
        if (!source.exists()) return
        try {
            val yaml = YamlConfiguration()
            yaml.load(source)
            var unreadable = 0
            yaml.getConfigurationSection(VERSIONS)?.let { section ->
                section.getKeys(false).forEach { key ->
                    val version = section.getConfigurationSection(key)?.let(HistorySerializer::versionFromYaml)
                    if (version != null) versions[version.id] = version else unreadable++
                }
            }
            yaml.getConfigurationSection(DEATHS)?.let { section ->
                section.getKeys(false).forEach { key ->
                    val record = section.getConfigurationSection(key)?.let(HistorySerializer::deathFromYaml)
                    if (record != null) deaths[record.id] = record else unreadable++
                }
            }
            if (unreadable > 0) {
                Logging.severe("$unreadable entr(ies) of ${source.name} could not be read and are not written to storage")
            }
            if (size > 0) {
                Logging.warning(
                    "${versions.size} inventory version(s) and ${deaths.size} death record(s) taken while storage " +
                        "could not be reached are written once it answers (${source.name})"
                )
            }
        } catch (e: Exception) {
            val aside = File(source.parentFile, "${source.name}.unreadable-${System.currentTimeMillis()}")
            val moved = runCatching { Files.move(source.toPath(), aside.toPath()) }.isSuccess
            Logging.severe(
                "${source.name} could not be read (${e.message}); " +
                    (if (moved) "it was moved to ${aside.name} and kept" else "it was left in place")
            )
        }
    }

    /** How many entries wait for storage. */
    val size: Int
        get() = versions.size + deaths.size

    fun add(version: InventoryVersion) {
        versions[version.id] = version
    }

    fun add(record: DeathRecord) {
        deaths[record.id] = record
    }

    /** The versions waiting, oldest first. */
    fun pendingVersions(): List<InventoryVersion> = versions.values.sortedBy { it.timestamp }

    /** The death records waiting, oldest first. */
    fun pendingDeaths(): List<DeathRecord> = deaths.values.sortedBy { it.timestamp }

    fun written(version: InventoryVersion) {
        versions.remove(version.id)
    }

    fun written(record: DeathRecord) {
        deaths.remove(record.id)
    }

    /**
     * Writes [file] (a temporary file moved into place), or deletes it when nothing waits. Does
     * file I/O: call it off the server thread.
     */
    fun persist() {
        val target = file ?: return
        synchronized(fileLock) {
            try {
                if (size == 0) {
                    Files.deleteIfExists(target.toPath())
                    return
                }
                val yaml = YamlConfiguration()
                versions.values.forEach { HistorySerializer.versionToYaml(it, yaml.createSection("$VERSIONS.${it.id}")) }
                deaths.values.forEach { HistorySerializer.deathToYaml(it, yaml.createSection("$DEATHS.${it.id}")) }
                target.absoluteFile.parentFile?.mkdirs()
                val temp = File(target.absoluteFile.parentFile, "${target.name}.tmp")
                yaml.save(temp)
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (e: Exception) {
                Logging.error("Could not write ${target.name}; $size version(s) and death record(s) are only in memory", e)
            }
        }
    }

    companion object {
        const val FILE_NAME = "pending-history.yml"
        private const val VERSIONS = "versions"
        private const val DEATHS = "deaths"
    }
}
