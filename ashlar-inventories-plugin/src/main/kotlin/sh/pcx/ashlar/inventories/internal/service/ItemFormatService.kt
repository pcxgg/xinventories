package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.util.ItemCodec
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.CancellationException
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The item format records are written in (`storage.item-format`), and converting the records
 * already stored: once at startup after the setting changed (`storage.migrate-item-format`), or on
 * demand with `/ashinv itemformat migrate`. Both copy the stored records first.
 *
 * Only player data records are converted. Inventory versions and death records keep the format they
 * were written in; both formats are read everywhere the byte format can be read.
 */
class ItemFormatService(
    private val plugin: PluginContext,
    private val storageService: StorageService
) {
    private val running = AtomicBoolean(false)

    /** Remembers the format the stored records were last converted to. */
    private val stateFile: File
        get() = File(File(plugin.plugin.dataFolder, "data"), "item-format.yml")

    /** The outcome of converting the stored records to [target]. */
    data class MigrationReport(
        val target: ItemFormat,
        /** Where the records were copied first; null when no copy was asked for. */
        val backup: String?,
        /** Records in storage. */
        val total: Int,
        val converted: Int,
        val alreadyInFormat: Int,
        /** Saved again while the conversion ran: already written in the new format. */
        val changedMeanwhile: Int,
        /** Readable except for some items: left as they are, so those items are not lost. */
        val partlyUnreadable: Int,
        /** Could not be rewritten (see the log). */
        val failed: Int,
        /** Records that could not be read at all (see the log), left as they are. */
        val unreadable: Int
    ) {
        val leftAsTheyAre: Int get() = partlyUnreadable + failed + unreadable
    }

    /** What the stored records are in, after reading every one. */
    data class VerifyReport(
        val total: Int,
        val byFormat: Map<ItemFormat, Int>,
        /** Readable, but some items in them are not. */
        val partlyUnreadable: Int,
        /** Not readable at all. */
        val unreadable: Int
    )

    /**
     * Sets the format new records are written in from the configuration. On a server that cannot
     * write the configured format (the byte format on Spigot) that is the bukkit format, with a
     * warning.
     */
    fun applyConfig(): ItemFormat {
        val configured = plugin.configManager.mainConfig.storage.itemFormat
        val effective = ItemCodec.effectiveFormat(configured)
        if (effective != configured) {
            Logging.warning(
                "storage.item-format is ${configured.id}, which ${ServerPlatform.kind.displayName} cannot write: " +
                    "items are stored in the ${effective.id} format"
            )
        }
        if (ItemCodec.writeFormat != effective) {
            Logging.info("Items are stored in the ${effective.id} format")
        }
        ItemCodec.writeFormat = effective
        return effective
    }

    /** The format the stored records were last converted to, if any conversion is on record. */
    fun lastMigratedFormat(): ItemFormat? = readState()?.let { ItemFormat.fromId(it.getString("format")) }

    /** When the last conversion finished, if any is on record. */
    fun lastMigration(): YamlConfiguration? = readState()

    /**
     * The one-off conversion at startup: runs when `storage.migrate-item-format` is on and the
     * configured format is not the one the records were last converted to. Records written before
     * 1.3.0 are all in the bukkit format, so a server that keeps that format has nothing to do.
     * When the copy or the conversion fails, it runs again at the next start.
     */
    suspend fun migrateOnStartup() {
        val config = plugin.configManager.mainConfig.storage
        val configured = config.itemFormat
        val last = lastMigratedFormat()
        if (!config.migrateItemFormat || last == configured) return
        if (last == null && configured == ItemFormat.BUKKIT) {
            writeState(configured, null)
            return
        }
        if (ItemCodec.effectiveFormat(configured) != configured) {
            Logging.warning(
                "Stored records are not converted to the ${configured.id} format: this server cannot write it"
            )
            return
        }

        Logging.info(
            "storage.item-format is now ${configured.id}: converting the stored records once, after a backup..."
        )
        try {
            val report = migrate(configured)
            writeState(configured, report)
            log(report)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.severe(
                "Converting the stored records to the ${configured.id} format failed: ${e.message}. " +
                    "Nothing was converted unless the log above says so; it is tried again at the next start."
            )
            Logging.error("Item format conversion failure", e)
        }
    }

    /**
     * Rewrites every stored record that is not in [target]: a copy of the records first (unless
     * [backup] is false), then record by record, each only if it was read completely and has not
     * been saved since it was read.
     *
     * @throws IllegalStateException when this server cannot write [target], or a conversion runs
     * @throws Exception when the backup cannot be made; nothing is converted then
     */
    suspend fun migrate(target: ItemFormat, backup: Boolean = true): MigrationReport {
        check(ItemCodec.effectiveFormat(target) == target) {
            "${ServerPlatform.kind.displayName} cannot write the ${target.id} format"
        }
        check(running.compareAndSet(false, true)) { "an item format conversion is already running" }
        try {
            // Pending saves go first: what is in the cache is newer than what is stored.
            storageService.flushDirtyEntries()
            val storage = storageService.storage
            val where = if (backup) storage.backupPlayerData() else null

            var converted = 0
            var already = 0
            var changed = 0
            var partly = 0
            var failed = 0
            val (total, read) = scan(storage) { data ->
                when {
                    data.storedItemFormat == target -> already++
                    data.unreadableItems > 0 -> partly++
                    else -> try {
                        if (storage.rewriteItemFormat(data, target)) converted++ else changed++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                        Logging.error("Could not convert the record of ${data.uuid} in group '${data.group}'", e)
                    }
                }
            }
            val unreadable = (total - read).coerceAtLeast(0)
            return MigrationReport(target, where, total, converted, already, changed, partly, failed, unreadable)
        } finally {
            running.set(false)
        }
    }

    /** Reads every stored record and counts them by item format. Writes nothing. */
    suspend fun verify(): VerifyReport {
        val byFormat = linkedMapOf<ItemFormat, Int>()
        var partly = 0
        val (total, read) = scan(storageService.storage) { data ->
            val format = data.storedItemFormat ?: ItemFormat.BUKKIT
            byFormat[format] = (byFormat[format] ?: 0) + 1
            if (data.unreadableItems > 0) partly++
        }
        return VerifyReport(total, byFormat, partly, (total - read).coerceAtLeast(0))
    }

    /**
     * Calls [each] with every readable record; returns (records stored, records read). Records that
     * exist but cannot be read are logged by the storage (and counted as stored, not read).
     */
    private suspend fun scan(storage: Storage, each: suspend (PlayerData) -> Unit): Pair<Int, Int> {
        val total = storage.getEntryCount()
        var read = 0
        var failed = 0
        for (uuid in storage.getAllPlayerUUIDs()) {
            val loaded = storage.loadAllPlayerDataResult(uuid)
            failed += loaded.failures.size
            for (data in loaded.data.values) {
                read++
                each(data)
            }
        }
        // The entry count may be cheaper and coarser than a read; never report fewer unreadable
        // records than were seen failing.
        return maxOf(total, read + failed) to read
    }

    fun log(report: MigrationReport) {
        Logging.info(
            "Item format conversion to ${report.target.id}: ${report.converted} converted, " +
                "${report.alreadyInFormat} already in that format, " +
                "${report.changedMeanwhile} saved meanwhile (written in the new format), of ${report.total}" +
                (report.backup?.let { ". Backup: $it" } ?: "")
        )
        if (report.leftAsTheyAre > 0) {
            Logging.warning(
                "${report.leftAsTheyAre} record(s) were left as they are: " +
                    "${report.partlyUnreadable} with items that cannot be read, " +
                    "${report.unreadable} not readable at all, " +
                    "${report.failed} not writable (see the errors above). " +
                    "They are still read in their old format."
            )
        }
    }

    private fun readState(): YamlConfiguration? {
        val file = stateFile
        if (!file.exists()) return null
        return try {
            YamlConfiguration().apply { load(file) }
        } catch (e: Exception) {
            Logging.warning("Could not read ${file.path}: ${e.message}")
            null
        }
    }

    private fun writeState(format: ItemFormat, report: MigrationReport?) {
        val yaml = YamlConfiguration()
        yaml.options().setHeader(
            listOf("Written by Ashlar Inventories: the item format the stored records were last converted to.")
        )
        yaml.set("format", format.id)
        yaml.set("completed", Instant.now().toString())
        report?.let {
            yaml.set("converted", it.converted)
            yaml.set("left-as-they-are", it.leftAsTheyAre)
            yaml.set("backup", it.backup)
        }
        stateFile.parentFile.mkdirs()
        yaml.save(stateFile)
    }
}
