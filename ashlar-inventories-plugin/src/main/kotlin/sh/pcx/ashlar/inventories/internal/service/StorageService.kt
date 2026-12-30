package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.cache.PlayerDataCache
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.storage.AllPlayerDataResult
import sh.pcx.ashlar.inventories.internal.storage.ConditionalSaveResult
import sh.pcx.ashlar.inventories.internal.storage.CorruptRecordException
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.StaleRecordException
import sh.pcx.ashlar.inventories.internal.storage.Storage
import sh.pcx.ashlar.inventories.internal.storage.StorageFactory
import sh.pcx.ashlar.inventories.internal.storage.WrongStore
import sh.pcx.ashlar.inventories.internal.storage.WrongStoreException
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import sh.pcx.ashlar.inventories.internal.util.PlayerNameIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.GameMode
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Service orchestrating storage operations with caching.
 */
class StorageService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    lateinit var storage: Storage
        private set

    lateinit var cache: PlayerDataCache
        private set

    /** Which runs of this server crashed; begun by [initialize]. */
    var runs = RunLog(null)
        private set

    private var writeBehindJob: Job? = null
    private var initialized = false

    /** The clock record versions are taken from; replaced in tests. */
    internal var clock: () -> Long = System::currentTimeMillis

    // The highest version this server has seen for each slot (cache key), loaded or saved.
    private val knownVersions = ConcurrentHashMap<String, Long>()

    // The version of each slot (PlayerDataSerializer.slotKey) this server saved per player since
    // they arrived: what the next server must find when it loads them (network handoff).
    private val savedVersions = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Long>>()

    val storageType: StorageType
        get() = plugin.configManager.mainConfig.storage.type

    // ═══════════════════════════════════════════════════════════════════
    // Availability: protected mode while storage cannot be reached
    // ═══════════════════════════════════════════════════════════════════
    //
    // The service starts whether or not storage can be reached. While it cannot (it never connected
    // since the start, or the connection was lost), saves wait in the cache and the pending-writes
    // journal, loads answer from the cache or fail with StorageUnavailableException, and the
    // connection is tried again in the background: 5 s after the failure, then twice as long each
    // time up to a minute. Once it is back the waiting saves are written and the recovery listeners
    // run (InventoryService brings the online players up to date). A lost connection is noticed when
    // a write or read fails and a health check confirms it.

    /** Whether storage can be used. */
    enum class Availability {
        /** Storage answered; inventories are switched, loaded and saved as usual. */
        CONNECTED,

        /** Storage has not connected since the start (or since the backend was replaced). */
        CONNECTING,

        /** Storage was connected and stopped answering. */
        LOST
    }

    /** What /ashinv status shows about the connection. */
    data class ConnectionStatus(
        val availability: Availability,
        val type: StorageType,
        /** When storage stopped being available (epoch millis), null while connected. */
        val unavailableSince: Long?,
        /** Reconnect attempts made since then. */
        val attempts: Int,
        /** When the next attempt is due (epoch millis), null while connected. */
        val nextAttemptAt: Long?,
        /** Why the last attempt (or the operation that noticed the loss) failed. */
        val lastError: String?,
        /** Saves waiting for storage. */
        val pendingSaves: Int
    )

    /** Called when storage stops or starts being available. */
    interface AvailabilityListener {
        /** Storage was lost after it had connected ([Availability.LOST]). */
        fun onLost(reason: String) {}

        /**
         * Storage is available again and the waiting saves were written (as far as it took them).
         * [firstConnect] when it had not connected since the start or the backend was replaced.
         */
        suspend fun onRecovered(firstConnect: Boolean) {}
    }

    // Both are set by initialize(). Until then a backend handed to the service directly (tests) is
    // taken to be connected.
    @Volatile
    var availability: Availability = Availability.CONNECTED
        private set(value) {
            field = value
            if (value == Availability.CONNECTED) {
                if (notAvailable.isCompleted) notAvailable = CompletableDeferred()
            } else {
                notAvailable.complete(Unit)
            }
        }

    // Completed the moment storage stops being available; replaced when it is back. A read that
    // is still waiting for the database gives up on it (see unlessLost).
    @Volatile
    private var notAvailable = CompletableDeferred<Unit>()

    /**
     * How long a read may wait for storage before storage is asked, in the background, whether it
     * still answers. A database that went away makes a read wait the pool's connection-timeout
     * (30 s in the bundled config); the health check finds out within its own 5 s instead, and the
     * read gives up as soon as storage is marked lost.
     */
    internal var slowReadProbeMillis = 1_000L

    /** True while storage can be used; false in protected mode. */
    val isAvailable: Boolean
        get() = availability == Availability.CONNECTED

    // The backend is the one the settings name (tests give their own).
    private var fromSettings = false

    // The current backend's initialize() succeeded, so it may be called.
    @Volatile
    private var storageReady = true

    @Volatile
    private var unavailableSince: Long? = null

    @Volatile
    private var lastConnectionError: String? = null

    @Volatile
    private var reconnectAttempts = 0

    @Volatile
    private var nextReconnectAt: Long? = null

    private var reconnectJob: Job? = null
    private var healthJob: Job? = null
    private val availabilityLock = Any()

    /** How often a connected storage is asked whether it still answers, so a loss shows without activity. */
    internal var healthCheckMillis = 30_000L

    // Set while shutdown() runs: a failure then is not a lost connection to reconnect to.
    @Volatile
    private var closing = false

    private val running: Boolean
        get() = initialized && !closing
    private val probing = AtomicBoolean(false)
    private val availabilityListeners = CopyOnWriteArrayList<AvailabilityListener>()

    /** The pause before reconnect attempt [attempt] (0 = the first): 5 s, doubling, at most 1 min. */
    internal var reconnectDelayMillis: (attempt: Int) -> Long =
        { attempt -> minOf(RECONNECT_FIRST_MILLIS shl minOf(attempt, 5), RECONNECT_MAX_MILLIS) }

    /** Adds a listener told when storage is lost and when it is back. */
    fun addAvailabilityListener(listener: AvailabilityListener) {
        availabilityListeners += listener
    }

    /** The connection state for /ashinv status. */
    fun connectionStatus(): ConnectionStatus = ConnectionStatus(
        availability = availability,
        type = activeType,
        unavailableSince = unavailableSince,
        attempts = reconnectAttempts,
        nextAttemptAt = nextReconnectAt.takeIf { !isAvailable },
        lastError = lastConnectionError.takeIf { !isAvailable },
        pendingSaves = if (::cache.isInitialized) cache.getDirtyCount() else 0
    )

    /** Initializes the current backend. @return false (and remembers why) when it cannot connect */
    private suspend fun connect(): Boolean = try {
        storage.initialize()
        refuseWrongStore(storage, runs.recordsIn)
        storageReady = true
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        lastConnectionError = reasonOf(e)
        false
    }

    /**
     * Refuses an empty [opened] storage when the inventories are known to be elsewhere (see
     * [WrongStore]). At a start that means protected mode with the reason on the console; nothing
     * is loaded or saved until the settings are corrected.
     */
    private suspend fun refuseWrongStore(opened: Storage, remembered: String?) {
        if (!fromSettings) return
        val config = plugin.configManager.mainConfig.storage
        if (opened.getEntryCount() > 0) {
            runs.recordsIn = WrongStore.describe(config)
            return
        }
        val reason = WrongStore.reason(plugin.plugin.dataFolder, config, remembered) ?: return
        opened.shutdown()
        throw WrongStoreException(reason)
    }

    /**
     * [e]'s message as a reason inside a sentence ("Could not connect to MYSQL storage: <reason>.
     * Ashlar Inventories is ..."): without its own final full stop, so the sentence has one.
     */
    private fun reasonOf(e: Exception): String =
        (e.message?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() }) ?: e.javaClass.simpleName

    /** Why storage cannot be used, for messages: the last error, or "no connection". */
    fun unavailableReason(): String = lastConnectionError ?: "no connection"

    /** Asks the connected backend whether it answers. */
    private suspend fun probe(): Boolean = try {
        storage.isHealthy().also { if (!it) lastConnectionError = "the health check failed" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        lastConnectionError = reasonOf(e)
        false
    }

    /**
     * A write or read failed: if storage no longer answers, it is lost. Runs the health check
     * once in the background however many operations failed.
     */
    private fun checkConnection(reason: String) {
        if (!running || availability != Availability.CONNECTED) return
        if (!probing.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (!probe()) markLost(lastConnectionError ?: reason)
            } finally {
                probing.set(false)
            }
        }
    }

    private fun markLost(cause: String) {
        val reason = cause.lineSequence().first() // MySQL's driver goes on for lines about packets
        synchronized(availabilityLock) {
            if (!running || availability != Availability.CONNECTED) return
            availability = Availability.LOST
            unavailableSince = clock()
            reconnectAttempts = 0
            lastConnectionError = reason
        }
        Logging.severe(
            "Lost the connection to $activeType storage ($reason). Ashlar Inventories is in protected mode: " +
                "inventories are not switched or loaded, saves are kept in ${PendingJournal.FILE_NAME}, and the " +
                "connection is retried in the background."
        )
        availabilityListeners.forEach { listener ->
            try {
                listener.onLost(reason)
            } catch (e: Exception) {
                Logging.error("A storage availability listener failed", e)
            }
        }
        startReconnecting()
    }

    /** Asks storage every [healthCheckMillis] whether it still answers, while it is connected. */
    private fun startHealthChecks() {
        healthJob?.cancel()
        healthJob = scope.launch {
            while (isActive) {
                delay(healthCheckMillis)
                if (running && availability == Availability.CONNECTED && storageReady && !probe()) {
                    markLost(lastConnectionError ?: "the health check failed")
                }
            }
        }
    }

    /** Tries the connection again with backoff until it works; see [reconnectDelayMillis]. */
    private fun startReconnecting() {
        synchronized(availabilityLock) {
            if (reconnectJob?.isActive == true) return
            reconnectJob = scope.launch {
                var attempt = 0
                while (isActive && availability != Availability.CONNECTED) {
                    val wait = reconnectDelayMillis(attempt)
                    nextReconnectAt = clock() + wait
                    delay(wait)
                    attempt++
                    reconnectAttempts = attempt
                    val back = if (storageReady) probe() else connect()
                    if (back) {
                        recover()
                        return@launch
                    }
                    Logging.warning(
                        "$activeType storage is still unreachable (attempt $attempt: $lastConnectionError); " +
                            "trying again in ${reconnectDelayMillis(attempt) / 1000} s"
                    )
                }
            }
        }
    }

    private fun stopReconnecting() {
        synchronized(availabilityLock) {
            reconnectJob?.cancel()
            reconnectJob = null
        }
    }

    /** Storage answers again: write what waited, then tell the listeners. */
    private suspend fun recover() {
        val firstConnect: Boolean
        val since: Long?
        synchronized(availabilityLock) {
            if (availability == Availability.CONNECTED) return
            firstConnect = availability == Availability.CONNECTING
            since = unavailableSince
            availability = Availability.CONNECTED
            unavailableSince = null
            nextReconnectAt = null
            lastConnectionError = null
        }
        val waited = since?.let { " after ${(clock() - it).coerceAtLeast(0) / 1000} s" } ?: ""
        Logging.info(
            "Connected to $activeType storage$waited. Writing the ${cache.getDirtyCount()} waiting save(s) " +
                "and bringing online players up to date."
        )
        if (firstConnect) warmNameIndex()
        try {
            flushDirtyEntries()
            flushPendingHistory()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Writing the saves that waited for storage failed; they stay pending", e)
        }
        availabilityListeners.forEach { listener ->
            try {
                listener.onRecovered(firstConnect)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logging.error("A storage availability listener failed after storage came back", e)
            }
        }
    }

    /**
     * Initializes the storage service.
     */
    suspend fun initialize() {
        if (initialized) return
        fromSettings = true
        initialize(
            createStorage(plugin.configManager.mainConfig.storage),
            File(plugin.plugin.dataFolder, PendingJournal.FILE_NAME)
        )
    }

    /**
     * [initialize] on the given (not yet initialized) backend, journalling unwritten saves to
     * [journalFile] (none when null).
     */
    internal suspend fun initialize(backend: Storage, journalFile: File?) {
        if (initialized) return
        closing = false

        val config = plugin.configManager.mainConfig

        // Initialize cache
        cache = PlayerDataCache(config.cache)

        // Initialize storage backend
        storage = backend
        activeBackend = backendKey(config.storage)
        activeType = config.storage.type

        // The journal first: its saves are served from the cache whether or not storage answers.
        journal = journalFile?.let(::PendingJournal)
        val replayCount = replayJournal()
        history = PendingHistory(journalFile?.let { File(it.absoluteFile.parentFile, PendingHistory.FILE_NAME) })
            .also { it.load() }

        runs = RunLog(journalFile?.let { File(it.absoluteFile.parentFile, RunLog.FILE_NAME) })
        if (runs.begin()) {
            Logging.warning(
                "The server did not stop cleanly last time. Players whose own file is newer than their stored " +
                    "inventory keep what they carry when they join."
            )
        }

        storageReady = false
        val connected = connect()
        initialized = true
        startFlushing()
        startHealthChecks()

        if (!connected) {
            synchronized(availabilityLock) {
                availability = Availability.CONNECTING
                unavailableSince = clock()
            }
            Logging.severe(
                "Could not connect to ${config.storage.type} storage: $lastConnectionError. Ashlar Inventories is " +
                    "running in protected mode: players keep what they carry, inventories are not switched, " +
                    "loaded or saved over, and the connection is retried in the background " +
                    "(first in ${reconnectDelayMillis(0) / 1000} s)."
            )
            startReconnecting()
            return
        }

        availability = Availability.CONNECTED
        warmNameIndex()
        Logging.info("Storage service initialized with ${config.storage.type} backend")
        flushPendingHistory()

        if (replayCount > 0) {
            flushDirtyEntries()
            if (!journalActive) Logging.info("Settled the $replayCount saves from ${PendingJournal.FILE_NAME}")
        }
    }

    /**
     * Fills [PlayerNameIndex] from the names stored with the records, in the background (YAML
     * storage reads a file per player), so name lookups never read storage on a server thread.
     */
    private fun warmNameIndex() {
        val source = storage
        scope.launch(Dispatchers.IO) {
            try {
                val names = source.loadPlayerNames()
                names.forEach { PlayerNameIndex.record(it.uuid, it.name, it.savedAt) }
                Logging.debug { "Player name index: ${names.size} stored names read" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logging.warning("Could not read the stored player names for name lookups: ${e.message}")
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Pending-writes journal
    // ═══════════════════════════════════════════════════════════════════
    //
    // Saves storage has not taken are held in the cache's pending map. While any of them failed to
    // be written (storage is down), they are also kept on disk in pending-writes.bin: written in
    // full when the first write fails and after every failed flush, a save made meanwhile appended
    // to it, rewritten once storage took some and deleted once it took them all. Every write is
    // forced to disk. A failed final flush therefore leaves them in the file, and the next start
    // replays it.
    //
    // A replayed save can be older than the stored record: on a network, another server may have
    // saved the player after this one stopped. Replayed saves are therefore written only where
    // storage holds an older version of the slot (Storage.savePlayerDataIfNewer); the others are
    // dropped with a warning, and the newer stored record stays.

    private var journal: PendingJournal? = null

    /** True while pending-writes.bin holds saves (storage refused a write and has not caught up). */
    @Volatile
    private var journalActive = false

    private val journalLock = Any()

    // The saves replayed from the journal that are still pending: cache key to version. A pending
    // entry is a replay while its version is the one recorded here (a newer save replaces it).
    private val replayed = ConcurrentHashMap<String, Long>()

    private fun isReplay(data: PlayerData): Boolean = replayed[versionKey(data)] == data.version

    /** Loads pending-writes.bin into the pending saves. @return how many saves were replayed */
    private fun replayJournal(): Int {
        val journal = journal ?: return 0
        val loaded = journal.load()
        if (loaded.damage != null) {
            Logging.severe(
                "${PendingJournal.FILE_NAME} could not be read completely (${loaded.damage}). " +
                    (loaded.setAside?.let { "It was moved to ${it.name} and kept; " }
                        ?: "It could not be moved aside; ") +
                    "${loaded.records.size} save(s) read from it are replayed. Saves that could not be read " +
                    "are not applied; the players' stored records are as they were before them."
            )
        }
        if (loaded.records.isEmpty()) return 0
        Logging.warning(
            "Replaying ${loaded.records.size} save(s) storage had not taken before the last shutdown " +
                "(${PendingJournal.FILE_NAME})"
        )
        loaded.records.forEach { data ->
            noteLoaded(data)
            replayed[versionKey(data)] = data.version
            cache.put(data, markDirty = true)
        }
        journalActive = true
        return loaded.records.size
    }

    /**
     * Brings pending-writes.bin in line with the saves still waiting: writes them, or deletes the
     * file when there are none. Called after a write storage refused, and after every write and
     * save while the file exists. With [appended], a single save that is now waiting too, and a
     * journal already holding the others, only that save is added at the end of the file.
     */
    private fun updateJournal(appended: PlayerData? = null) {
        val journal = journal ?: return
        synchronized(journalLock) {
            if (appended != null && journalActive) {
                try {
                    if (journal.append(appended)) return
                } catch (e: Exception) {
                    Logging.warning("Could not add a save to ${PendingJournal.FILE_NAME} (${e.message}); rewriting it")
                }
            }
            val waiting = cache.getDirtyEntries()
            try {
                if (waiting.isEmpty()) {
                    journal.delete()
                    if (journalActive) Logging.info("Storage has taken every pending save; ${PendingJournal.FILE_NAME} removed")
                    journalActive = false
                } else {
                    journal.save(waiting)
                    if (!journalActive) {
                        Logging.warning(
                            "Storage did not take ${waiting.size} save(s); they are kept in ${PendingJournal.FILE_NAME} " +
                                "and retried until it does"
                        )
                    }
                    journalActive = true
                }
            } catch (e: Exception) {
                Logging.error(
                    "Could not write ${PendingJournal.FILE_NAME}: ${waiting.size} unwritten save(s) are only in memory",
                    e
                )
            }
        }
    }

    /**
     * Updates the journal after an attempt to write saves: always on failure, else when it exists.
     * [refused] is the one save a single write tried, which is appended when that is enough.
     */
    private fun afterWrite(allWritten: Boolean, refused: PlayerData? = null) {
        if (!allWritten) updateJournal(appended = refused) else if (journalActive) updateJournal()
    }

    /** Whether pending-writes.bin currently holds saves (for status output and tests). */
    fun hasJournalledSaves(): Boolean = journalActive

    /** Identifies the configured backend: its type plus the settings that locate its data. */
    private var activeBackend: Any? = null
    private var activeType: StorageType = StorageType.YAML

    private fun backendKey(config: StorageConfig): Any = StorageFactory.backendKey(config)

    private fun createStorage(config: StorageConfig): Storage = StorageFactory.create(plugin, config)

    /**
     * Switches to the backend in the (reloaded) configuration when it differs from the running one,
     * e.g. after `/ashinv convert yaml sqlite` and changing `storage.type`. Pending cache writes are
     * flushed to the old backend first and the cache is dropped, so later reads come from the new
     * one. If the new backend cannot be initialized the running one is kept and the error rethrown.
     *
     * @return the previous backend type if a switch happened, null if nothing changed
     */
    suspend fun switchToConfiguredBackend(): StorageType? {
        if (!initialized) return null
        val config = plugin.configManager.mainConfig.storage
        if (!storageReady) return connectToConfiguredBackend(config)
        if (backendKey(config) == activeBackend) return null

        val previous = storage
        val previousType = activeType

        writeBehindJob?.cancel()
        writeBehindJob = null
        retryJob?.cancel()
        retryJob = null
        try {
            val pending = cache.getDirtyEntries().size
            val flushed = flushDirtyEntries()
            check(flushed >= pending) {
                "only $flushed of $pending pending saves reached the $previousType backend; not switching"
            }

            val replacement = createStorage(config)
            replacement.initialize()
            refuseWrongStore(replacement, runs.recordsIn.takeIf { previous.getEntryCount() > 0 })

            storage = replacement
            activeBackend = backendKey(config)
            activeType = config.type
            warmNameIndex()
            // A save that raced the flush above is newer than anything converted: keep it, in the
            // new backend, before dropping the old backend's view.
            flushDirtyEntries()
            // Saves the new backend has not taken yet stay pending and are written to it later.
            cache.clearWritten()
        } finally {
            startFlushing()
        }

        previous.shutdown()
        Logging.info("Storage backend switched from $previousType to ${config.type}")
        return previousType
    }

    /**
     * The backend never connected: replaces it with the one configured now (the settings may have
     * been corrected, or point somewhere else) and tries it at once. The saves waiting in the
     * cache and journal are written to it once it connects.
     *
     * @return the previous backend type when the new one connected, null when it did not (it is
     * retried in the background)
     */
    private suspend fun connectToConfiguredBackend(config: StorageConfig): StorageType? {
        stopReconnecting()
        val previous = storage
        val previousType = activeType
        try {
            previous.shutdown()
        } catch (e: Exception) {
            Logging.debug { "Closing the unconnected backend: ${e.message}" }
        }
        storage = createStorage(config)
        storageReady = false
        activeBackend = backendKey(config)
        activeType = config.type
        reconnectAttempts = 0
        if (connect()) {
            Logging.info("Storage settings reloaded: connected to ${config.type} storage")
            recover()
            return previousType
        }
        Logging.severe(
            "Storage settings reloaded, but ${config.type} storage cannot be reached either: $lastConnectionError. " +
                "Still in protected mode; retrying in the background."
        )
        startReconnecting()
        return null
    }

    /**
     * Shuts down the storage service.
     */
    suspend fun shutdown() {
        if (!initialized) return
        closing = true

        // Stop write-behind and reconnecting
        writeBehindJob?.cancel()
        writeBehindJob = null
        retryJob?.cancel()
        retryJob = null
        healthJob?.cancel()
        healthJob = null
        stopReconnecting()

        // Flush dirty cache entries; what storage refuses stays in the journal for the next start.
        flushDirtyEntries()
        flushPendingHistory()
        if (history.size > 0) {
            Logging.warning(
                "${history.size} inventory version(s) and death record(s) could not be written at shutdown; they are " +
                    "kept in ${PendingHistory.FILE_NAME} and written at the next start"
            )
        }
        val left = cache.getDirtyCount()
        if (left > 0) {
            Logging.severe(
                if (journal != null && journalActive) {
                    "$left save(s) could not be written at shutdown; they are kept in ${PendingJournal.FILE_NAME} " +
                        "and written at the next start"
                } else {
                    "$left save(s) could not be written at shutdown and could not be journalled; they are lost"
                }
            )
        }

        if (fromSettings && storageReady && isAvailable && runs.recordsIn == null && storage.getEntryCount() > 0) {
            runs.recordsIn = WrongStore.describe(plugin.configManager.mainConfig.storage)
        }
        // Every save is in storage or in the journal: nothing of this run is missing.
        if (left == 0 || (journal != null && journalActive)) runs.finish()

        // Shutdown storage
        storage.shutdown()
        storageReady = false
        PlayerNameIndex.clear()

        initialized = false
        Logging.info("Storage service shut down")
    }

    /**
     * Saves player data.
     */
    suspend fun savePlayerData(data: PlayerData, useCache: Boolean = true): Boolean {
        normalizeSlot(data)
        stampVersion(data)
        PlayerNameIndex.record(data.uuid, data.playerName, data.timestamp.toEpochMilli())

        if (useCache && cache.isEnabled()) {
            cache.put(data, markDirty = true)

            // If async saving is disabled, save immediately
            if (!plugin.configManager.mainConfig.features.asyncSaving) {
                return writeNow(data)
            }

            // While storage is refusing writes, keep the journal current with this save too.
            if (journalActive) updateJournal(appended = data)

            // Async saving: the data is cached and marked dirty, normally flushed by the write-behind
            // job. But if write-behind is NOT running (e.g. cache.writeBehindSeconds <= 0), nothing
            // would ever persist it until shutdown - so kick off a background write ourselves to
            // avoid silently losing the save on a crash/restart.
            if (!isWriteBehindActive()) {
                scope.launch { if (initialized) writeNow(data) }
            }

            return true
        }

        // No cache: write now. A save storage refuses is still kept pending (and journalled) and
        // retried; the caller is told it was not written.
        cache.put(data, markDirty = true)
        return writeNow(data)
    }

    /**
     * Whether this server is the one serving a player (network sync: it holds their lock). A save for
     * anybody else is written only over an older record: another server may have loaded the player and
     * saved them since.
     */
    @Volatile
    var holdsPlayer: (UUID) -> Boolean = { true }

    /**
     * Writes the pending save [data] now. Written: no longer pending (unless a newer save replaced
     * it meanwhile). Refused: stays pending and goes in the journal.
     */
    private suspend fun writeNow(data: PlayerData): Boolean {
        if (!storageReady) {
            // Protected mode: kept pending and journalled, written once storage connects.
            afterWrite(false, refused = data)
            return false
        }
        if (!holdsPlayer(data.uuid)) {
            val settled = writeIfNewer(data)
            afterWrite(settled, refused = data)
            afterWriteAttempt(settled)
            return settled
        }
        val written = try {
            timed(save = true) { storage.savePlayerData(data).also { ok(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Saving ${data.uuid} in group ${data.group} failed", e)
            false
        }
        if (written) {
            cache.markCleanIfCurrent(data)
            // Broadcast update to other servers if sync is enabled
            broadcastDataUpdate(data)
        }
        afterWrite(written, refused = data)
        afterWriteAttempt(written)
        return written
    }

    /**
     * Writes the save [data], which [savePlayerData] took, to storage now instead of when
     * write-behind gets to it.
     *
     * @return true when storage did not take it: it is still only pending here
     */
    suspend fun isLeftUnwritten(data: PlayerData): Boolean {
        val waiting = cache.getPending(data.uuid, data.group, data.storageGameMode) ?: return false
        // A newer save of the slot took its place: that one is what must not be lost.
        // The caller holds the player meanwhile: a database that went away is given up on in seconds.
        val written = unlessLost({ false }) { writeNow(waiting) }
        if (!written && !journalActive) updateJournal()
        return !written
    }

    /**
     * A write reached storage or was refused: a refusal may mean the connection is lost, a write
     * that went through while it was lost means it is back (sooner than the next reconnect attempt).
     */
    private fun afterWriteAttempt(written: Boolean) {
        if (!written) {
            checkConnection("a save was refused")
        } else if (availability == Availability.LOST && running) {
            scope.launch { recover() }
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Record versions
    // ═══════════════════════════════════════════════════════════════════
    //
    // Every save gives the record a version higher than any this server has seen for that slot,
    // and at least the current time in milliseconds. Saves of a slot on one server therefore
    // count up, a server that loaded a record always writes a higher version than it read, and a
    // server that never loaded the slot still writes a version above older records (clocks of a
    // network are close enough; the per-slot maximum wins when they are not). A captured inventory
    // starts at version 0, so before this every save wrote version 1.

    private fun versionKey(data: PlayerData): String =
        PlayerDataSerializer.cacheKey(data.uuid, data.group, data.storageGameMode)

    /** Gives [data] the next version of its slot (see above) and remembers it. */
    private fun stampVersion(data: PlayerData) {
        val key = versionKey(data)
        val next = maxOf(maxOf(knownVersions[key] ?: 0L, data.version) + 1, clock())
        data.version = next
        // Whatever note the record came with is about an older save.
        data.extra.remove(PlayerData.ITEMS_NOTE)
        data.keepsItemsOf?.let { data.extra[PlayerData.ITEMS_NOTE] = linkedMapOf("items" to it, "record" to next) }
        data.keepsItemsOf = null
        knownVersions.merge(key, next, ::maxOf)
        replayed.remove(key)
        savedVersions.getOrPut(data.uuid) { ConcurrentHashMap() }
            .merge(PlayerDataSerializer.slotKey(data), next, ::maxOf)
    }

    /**
     * Gives [data], captured this moment, its version now rather than when it is saved. The save
     * itself takes a higher one, so a stored record below this version is older than [data].
     */
    fun reserveVersion(data: PlayerData): Long {
        normalizeSlot(data)
        val key = versionKey(data)
        val reserved = maxOf(maxOf(knownVersions[key] ?: 0L, data.version) + 1, clock())
        knownVersions.merge(key, reserved, ::maxOf)
        data.version = reserved
        return reserved
    }

    /** Remembers the version of a record that was read, so the next save of it goes above it. */
    private fun noteLoaded(data: PlayerData) {
        knownVersions.merge(versionKey(data), data.version, ::maxOf)
    }

    /**
     * The version of every slot of [uuid] this server saved since [forgetPlayer] was last called
     * for them, by slot key (`<group>_<GAMEMODE|DEFAULT>`).
     */
    fun savedVersions(uuid: UUID): Map<String, Long> = savedVersions[uuid]?.toMap().orEmpty()

    /**
     * Drops what is remembered about [uuid]'s versions and expected versions, once they have left
     * and their saves are written.
     */
    fun forgetPlayer(uuid: UUID) {
        val prefix = "${uuid}_"
        knownVersions.keys.removeIf { it.startsWith(prefix) }
        savedVersions.remove(uuid)
        expectedVersions.remove(uuid)
    }

    /**
     * Broadcasts a data update notification to other servers via sync service.
     */
    private fun broadcastDataUpdate(data: PlayerData) {
        val syncService = plugin.serviceManager.syncService
        if (syncService != null && syncService.isEnabled) {
            syncService.broadcastUpdate(data.uuid, data.group, data.version)
            Logging.debug { "Broadcast sync update for ${data.uuid} in group ${data.group}, version ${data.version}" }
        }
    }

    /**
     * Saves player data immediately (bypasses write-behind). A save storage refuses is kept
     * pending (and journalled) and retried like any other; the caller is told it was not written.
     */
    suspend fun savePlayerDataImmediate(data: PlayerData): Boolean {
        normalizeSlot(data)
        stampVersion(data)
        PlayerNameIndex.record(data.uuid, data.playerName, data.timestamp.toEpochMilli())

        cache.put(data, markDirty = true)
        return writeNow(data)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Storage slots
    // ═══════════════════════════════════════════════════════════════════
    //
    // Every entry is keyed (uuid, group, slot). For a group that separates gamemode inventories
    // the slot is the gamemode; for any other group it is the single combined slot (null here,
    // `<group>_DEFAULT.yml` / a `DEFAULT` row in storage, `<uuid>_<group>` in the cache). Saves and
    // loads both go through the two functions below, so they can never disagree about the key.

    /**
     * Whether [group] keeps one inventory per gamemode: the global
     * `features.separate-gamemode-inventories` switch and the group's own setting must both be on.
     * Null when the group is not (or no longer) configured, in which case callers keep whatever
     * slot they were given.
     */
    fun isGameModeSeparated(group: String): Boolean? {
        val settings = try {
            plugin.serviceManager.groupService.let { groups -> groups.getGroup(group)?.let { groups.effectiveSettings(it) } }
        } catch (e: Exception) {
            null
        } ?: return null
        return plugin.configManager.mainConfig.features.separateGamemodeInventories &&
            settings.separateGameModeInventories
    }

    /**
     * The slot data for [group] in [gameMode] is stored in: [gameMode] for gamemode-separated
     * groups, null (the combined slot) for the others.
     */
    fun storageGameMode(group: String, gameMode: GameMode?): GameMode? =
        if (isGameModeSeparated(group) == false) null else gameMode

    /** Points [data] at the slot its group's settings call for. */
    private fun normalizeSlot(data: PlayerData) {
        isGameModeSeparated(data.group)?.let { separated -> data.combined = !separated }
    }

    /**
     * Loads player data.
     *
     * For a group that does not separate gamemode inventories [gameMode] is ignored. For a
     * gamemode-separated group a null [gameMode] means "whichever of the player's entries in this
     * group was saved last".
     */
    suspend fun loadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? =
        loadPlayerDataResult(uuid, group, gameMode).dataOrNull

    /**
     * Loads a record that the caller is about to change and save: a copy of it, so that a change that
     * is refused or fails stays out of the cache; or null when there is none (the caller may create one).
     *
     * @throws UnreadableRecordException when the record exists but could not be read: saving a new
     * or partial record there would replace the stored one. Callers must skip the write.
     */
    suspend fun loadPlayerDataForUpdate(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? =
        when (val result = loadPlayerDataResult(uuid, group, gameMode)) {
            is LoadResult.Found -> result.data.copy()
            LoadResult.Missing -> null
            is LoadResult.Failed -> throw UnreadableRecordException(
                "the stored '$group' record of $uuid could not be read (${result.error.message}); " +
                    "it was left as it is",
                result.error
            )
        }

    /**
     * Loads player data like [loadPlayerData], telling a missing entry ([LoadResult.Missing]) from
     * one that could not be read ([LoadResult.Failed]). Anything that applies the result to a
     * player or may save over it must use this and leave both alone on failure.
     */
    suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult {
        val slot = storageGameMode(group, gameMode)
        val expected = expectedFor(uuid, group, slot)
        if (expected.isEmpty()) return loadOnce(uuid, group, slot)

        // Another server handed this player over (network sync) and said which versions it wrote.
        // A read that comes back older came from somewhere that has not caught up yet (this
        // server's cache, a lagging replica): read again until the record shows up or time is up.
        val attempts = maxOf(1L, staleTimeoutMillis() / staleRetryDelayMillis)
        var attempt = 0L
        while (true) {
            val result = loadOnce(uuid, group, slot)
            val stale = staleness(result, expected) ?: return result
            if (++attempt >= attempts) {
                Logging.severe("Gave up loading $uuid's '$group' inventory: $stale after ${attempt} reads")
                return LoadResult.Failed(StaleRecordException(stale))
            }
            Logging.debug { "Stale read of $uuid's '$group' inventory ($stale); reading again" }
            cache.invalidateWrittenEntries(uuid, group)
            delay(staleRetryDelayMillis)
        }
    }

    private suspend fun loadOnce(uuid: UUID, group: String, slot: GameMode?): LoadResult {
        // Reads look in this order: saves not written yet, the cache, storage. A save not written
        // yet is the newest copy of its slot there is, so it is answered before anything that
        // depends on storage: an outage, or one that starts while this read runs, cannot hide it.
        if (slot != null || isGameModeSeparated(group) == false) {
            cache.getPending(uuid, group, slot)?.let { pending ->
                noteLoaded(pending)
                return LoadResult.Found(pending)
            }
        }
        var result = if (isAvailable) {
            unlessLost({ LoadResult.Failed(StorageUnavailableException(it)) }) {
                try {
                    loadFromCacheOrStorage(uuid, group, slot)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A backend that throws instead of reporting the failure: still a failure, not "missing".
                    LoadResult.Failed(e)
                }
            }
        } else {
            loadFromCache(uuid, group, slot)
        }
        // Storage was lost while the read waited for it: answer as protected mode does, from the
        // saves not written yet and the cache, rather than with nothing.
        if (result is LoadResult.Failed && result.error is StorageUnavailableException) {
            result = loadFromCache(uuid, group, slot)
        }
        when (result) {
            is LoadResult.Found -> noteLoaded(result.data)
            is LoadResult.Failed -> {
                // A read that failed for another reason than the record itself: if storage no longer
                // answers, say so (the caller holds the player) rather than "unreadable". That is also
                // the case when the loss was noticed elsewhere while this read waited for a
                // connection (the pool waits up to its connection-timeout).
                val error = result.error
                if (error !is StorageUnavailableException && error !is CorruptRecordException && running &&
                    (!isAvailable || !probe())
                ) {
                    markLost("a read failed: ${error.message}")
                    return LoadResult.Failed(StorageUnavailableException("$activeType storage stopped answering: ${error.message}"))
                }
            }
            LoadResult.Missing -> Unit
        }
        return result
    }

    /**
     * Runs [work] against storage, but gives up on it (with [lost], told why) the moment storage is
     * marked lost, instead of waiting for the database to answer or the pool to time out. Work
     * that has not answered after [slowReadProbeMillis] has storage checked in the background (at
     * most one check at a time), so the first world change of an outage is held within seconds.
     * The work runs detached from the caller, so giving up does not wait for it; it is cancelled.
     */
    private suspend fun <T> unlessLost(lost: (reason: String) -> T, work: suspend () -> T): T {
        val gone = notAvailable
        if (gone.isCompleted) return lost("$activeType storage cannot be reached right now")
        val detached = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        val reading = detached.async { work() }
        val checking = detached.launch {
            delay(slowReadProbeMillis)
            if (!running || availability != Availability.CONNECTED || !probing.compareAndSet(false, true)) return@launch
            try {
                if (!probe()) markLost(lastConnectionError ?: "storage gave no answer")
            } finally {
                probing.set(false)
            }
        }
        try {
            return select {
                reading.onAwait { it }
                gone.onAwait { lost("$activeType storage stopped answering: ${unavailableReason()}") }
            }
        } finally {
            checking.cancel()
            reading.cancel()
        }
    }

    /**
     * Protected mode: what the cache holds (saves not yet written, records read before), or
     * [StorageUnavailableException]. Never "missing": storage may hold a record nobody can see now.
     */
    private fun loadFromCache(uuid: UUID, group: String, slot: GameMode?): LoadResult {
        val cached = if (slot == null && isGameModeSeparated(group) != false) {
            cache.getAllForPlayer(uuid).values.filter { it.group == group }.maxByOrNull { it.timestamp }
        } else {
            cache.get(uuid, group, slot)
        }
        return cached?.let { LoadResult.Found(it) }
            ?: LoadResult.Failed(StorageUnavailableException("$activeType storage cannot be reached right now"))
    }

    /** Told of every call to storage for inventories: a save or a load, how many records, how long it took, whether it worked. */
    @Volatile
    var onStorageCall: (save: Boolean, records: Int, durationMs: Long, ok: Boolean) -> Unit = { _, _, _, _ -> }

    private class Verdict(var good: Boolean = false) {
        fun ok(yes: Boolean) { good = yes }
    }

    private inline fun <T> timed(save: Boolean, records: Int = 1, call: Verdict.() -> T): T {
        val start = System.nanoTime()
        val verdict = Verdict()
        try {
            return verdict.call()
        } finally {
            onStorageCall(save, records, (System.nanoTime() - start) / 1_000_000, verdict.good)
        }
    }

    private suspend fun loadFromCacheOrStorage(uuid: UUID, group: String, slot: GameMode?): LoadResult {
        if (slot == null && isGameModeSeparated(group) != false) {
            // No single slot to cache under: compare what is cached (possibly not yet flushed)
            // with what storage reports and take the newest.
            val cached = cache.getAllForPlayer(uuid).values.filter { it.group == group }
            val stored = timed(save = false) { storage.loadNewestInGroupResult(uuid, group).also { ok(it !is LoadResult.Failed) } }
            if (stored is LoadResult.Failed) return stored
            val newest = (cached + listOfNotNull(stored.dataOrNull)).maxByOrNull { it.timestamp }
                ?: return LoadResult.Missing
            return if (newest === stored.dataOrNull) stored else LoadResult.Found(newest)
        }

        cache.get(uuid, group, slot)?.let { return LoadResult.Found(it) }
        val result = timed(save = false) { storage.loadPlayerDataResult(uuid, group, slot).also { ok(it !is LoadResult.Failed) } }
        if (result is LoadResult.Found) {
            // A save that raced this load is newer than what was read; keep the cached entry then.
            val raced = cache.get(uuid, group, slot)
            if (raced != null) return LoadResult.Found(raced)
            cache.put(result.data)
        }
        return result
    }

    // ═══════════════════════════════════════════════════════════════════
    // Network handoff: versions the previous server wrote
    // ═══════════════════════════════════════════════════════════════════

    // Per player, the version of each slot (slot key) the server they came from wrote last.
    private val expectedVersions = ConcurrentHashMap<UUID, Map<String, Long>>()

    /** How long between reads of a record that came back older than expected. */
    internal var staleRetryDelayMillis = 250L

    private fun staleTimeoutMillis(): Long =
        plugin.configManager.mainConfig.sync.transferLock.timeoutSeconds * 1000L

    /**
     * Loads of [uuid]'s records must find at least these versions (slot key to version): the
     * previous server wrote them before it gave up the player's network lock. Replaces earlier
     * expectations; an empty map clears them.
     */
    fun expectVersions(uuid: UUID, versions: Map<String, Long>) {
        if (versions.isEmpty()) expectedVersions.remove(uuid) else expectedVersions[uuid] = versions.toMap()
    }

    /** The expected versions that apply to a load of [group] in [slot] (null: any slot of it). */
    private fun expectedFor(uuid: UUID, group: String, slot: GameMode?): Map<String, Long> {
        val all = expectedVersions[uuid] ?: return emptyMap()
        return if (slot == null && isGameModeSeparated(group) != false) {
            all.filterKeys { it.startsWith("${group}_") }
        } else {
            val key = "${group}_${slot?.name ?: PlayerDataSerializer.COMBINED_SLOT}"
            all[key]?.let { mapOf(key to it) }.orEmpty()
        }
    }

    /** Why [result] is older than [expected], or null when it is not (or failed outright). */
    private fun staleness(result: LoadResult, expected: Map<String, Long>): String? = when (result) {
        is LoadResult.Failed -> null
        LoadResult.Missing -> "no record, expected version ${expected.values.max()}"
        is LoadResult.Found -> expected[PlayerDataSerializer.slotKey(result.data)]
            ?.takeIf { result.data.version < it }
            ?.let { "version ${result.data.version}, expected $it" }
    }

    /**
     * Loads all player data for a player.
     */
    suspend fun loadAllPlayerData(uuid: UUID): Map<String, PlayerData> = loadAllPlayerDataResult(uuid).data

    /**
     * Loads all player data like [loadAllPlayerData], also naming the stored records that could not
     * be read.
     */
    suspend fun loadAllPlayerDataResult(uuid: UUID): AllPlayerDataResult {
        requireAvailable()
        val fromStorage = read("reading the records of $uuid", { STORAGE_FAILURE in it.failures }) {
            storage.loadAllPlayerDataResult(uuid)
        }
        // Saves not written yet and cached entries win over what storage holds. They are looked up
        // after the storage read, so a save made while it ran is seen too, and with caching off
        // as well: saves not written yet are held then too.
        val cached = cache.getAllForPlayer(uuid)
        if (cached.isEmpty()) {
            fromStorage.data.values.forEach(::cacheWhole)
            return fromStorage
        }
        // Cache keys carry the uuid; report entries under the same slot keys storage uses.
        val merged = cached.values.associateByTo(mutableMapOf()) { PlayerDataSerializer.slotKey(it) }
        fromStorage.data.forEach { (key, data) ->
            if (!merged.containsKey(key)) {
                merged[key] = data
                cacheWhole(data)
            }
        }
        return AllPlayerDataResult(merged, fromStorage.failures)
    }

    /**
     * Caches [data] unless items in it could not be read. A join answered from such an entry would skip
     * what a load does about them (a quarantine copy and a warning, or on Spigot leaving the record alone),
     * and the next save would lose them.
     */
    private fun cacheWhole(data: PlayerData) {
        if (data.unreadableItems == 0) cache.put(data)
    }

    /**
     * Deletes player data.
     */
    suspend fun deletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        requireAvailable()
        val slot = storageGameMode(group, gameMode)
        if (slot == null) {
            // Combined slot, or "every gamemode" of a separated group: storage removes all of the
            // player's entries in the group, so the cache must too.
            cache.invalidatePlayerGroup(uuid, group)
        } else {
            cache.invalidate(uuid, group, slot)
        }
        // A deleted record is not stale: stop expecting the handoff's versions for the group.
        expectedVersions.computeIfPresent(uuid) { _, versions ->
            versions.filterKeys { !it.startsWith("${group}_") }.takeIf { it.isNotEmpty() }
        }
        return storage.deletePlayerData(uuid, group, slot)
    }

    /**
     * Deletes all player data.
     */
    suspend fun deleteAllPlayerData(uuid: UUID): Int {
        requireAvailable()
        cache.invalidatePlayer(uuid)
        expectedVersions.remove(uuid)
        return storage.deleteAllPlayerData(uuid)
    }

    /**
     * Checks if player data exists.
     */
    suspend fun hasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        val slot = storageGameMode(group, gameMode)
        if (cache.contains(uuid, group, slot)) {
            return true
        }
        return read("looking up the '$group' record of $uuid", { false }) { storage.hasPlayerData(uuid, group, slot) }
    }

    /**
     * Convenience method to check if player has any data for a group.
     */
    suspend fun hasData(uuid: UUID, group: String): Boolean {
        return hasPlayerData(uuid, group, null) ||
               hasPlayerData(uuid, group, GameMode.SURVIVAL) ||
               hasPlayerData(uuid, group, GameMode.CREATIVE)
    }

    /**
     * Alias for hasPlayerData without requiring GameMode for import compatibility.
     * Checks if any data exists for the player in the group.
     */
    suspend fun hasPlayerData(uuid: UUID, group: String): Boolean {
        return hasData(uuid, group)
    }

    /**
     * Convenience alias for loadPlayerData.
     */
    suspend fun load(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? {
        return loadPlayerData(uuid, group, gameMode)
    }

    /**
     * Every player with a stored record, and those with a save not written yet.
     *
     * @throws StorageUnavailableException while storage cannot be reached: an empty answer would
     *   read as "no players" (and let a bulk operation or expiry run on nothing, or on part)
     */
    suspend fun getAllPlayerUUIDs(): Set<UUID> {
        val stored = read("listing the stored players", { it.isEmpty() }) { storage.getAllPlayerUUIDs() }
        val pending = cache.getDirtyEntries().map { it.uuid }
        return if (pending.isEmpty()) stored else stored + pending
    }

    /**
     * The UUID of the player stored under [name] (see [Storage.findPlayerUuid]); null when there is
     * no such record or storage cannot be read.
     */
    suspend fun findPlayerUuid(name: String): UUID? = try {
        storage.findPlayerUuid(name)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Logging.warning("Could not look up player '$name' in storage: ${e.message}")
        null
    }

    /**
     * The groups [uuid] has a stored record in, or a save not written yet.
     *
     * @throws StorageUnavailableException while storage cannot be reached
     */
    suspend fun getPlayerGroups(uuid: UUID): Set<String> {
        val stored = read("listing the groups of $uuid", { it.isEmpty() }) { storage.getPlayerGroups(uuid) }
        val pending = cache.getDirtyEntries().filter { it.uuid == uuid }.map { it.group }
        return if (pending.isEmpty()) stored else stored + pending
    }

    /**
     * Throws [StorageUnavailableException] while storage cannot be used (protected mode). Readers
     * call it so that an outage reads as "unavailable", never as "no data"; destructive operations
     * call it before they start.
     */
    fun requireAvailable() {
        if (!isAvailable || !storageReady) throw StorageUnavailableException("$activeType storage cannot be reached right now")
    }

    /**
     * Runs the storage read [block] (about [what]) while storage is available. A read that threw,
     * or whose result [looksFailed] (empty: a backend that cannot be reached answers that too), is
     * checked against the connection: if storage stopped answering it fails with
     * [StorageUnavailableException] instead of passing on an empty answer.
     */
    private suspend fun <T> read(what: String, looksFailed: (T) -> Boolean, block: suspend () -> T): T {
        requireAvailable()
        val result = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            confirmReachable("$what failed (${e.message})")
            throw e
        }
        if (looksFailed(result)) confirmReachable("$what returned nothing")
        return result
    }

    /**
     * A read came back empty or failed, which an unreachable backend also does: if storage no
     * longer answers, it is lost, and the read reports that rather than its empty result.
     */
    private suspend fun confirmReachable(reason: String) {
        if (!running || availability != Availability.CONNECTED || probe()) return
        markLost(lastConnectionError ?: reason)
        throw StorageUnavailableException("$activeType storage stopped answering: ${lastConnectionError ?: reason}")
    }

    /**
     * Saves multiple player data in a batch, written now. When storage does not take all of them,
     * they all stay pending (and journalled) and are retried like any other save.
     *
     * @return how many storage reported written
     */
    suspend fun savePlayerDataBatch(dataList: List<PlayerData>): Int {
        if (dataList.isEmpty()) return 0
        dataList.forEach { data ->
            normalizeSlot(data)
            stampVersion(data)
            PlayerNameIndex.record(data.uuid, data.playerName, data.timestamp.toEpochMilli())
            cache.put(data, markDirty = true)
        }
        if (!storageReady) {
            if (!journalActive) updateJournal()
            return 0
        }

        val outcome = writePending(dataList, "Saving a batch of ${dataList.size} records failed")
        if (!outcome.allSettled) {
            Logging.warning(
                "Storage took ${outcome.written}/${dataList.size} saves of a batch; " +
                    "keeping them pending for retry"
            )
        }
        afterWrite(outcome.allSettled)
        return outcome.written
    }

    // ═══════════════════════════════════════════════════════════════════
    // Inventory versions and death records
    // ═══════════════════════════════════════════════════════════════════
    //
    // Taken during an outage (or refused by storage), they are kept in pending-history.yml and
    // written once storage answers, like the player saves in the journal, rather than dropped.

    /** What became of a version or death record handed to storage. */
    enum class HistorySave {
        /** Storage has it. */
        WRITTEN,

        /** Storage cannot take it now: it waits in [PendingHistory.FILE_NAME] and is written once it can. */
        PENDING
    }

    private var history = PendingHistory(null)

    /** How many versions and death records wait for storage. */
    fun pendingHistoryCount(): Int = history.size

    /** Stores [version], or keeps it for storage when storage cannot take it now. */
    suspend fun saveVersion(version: InventoryVersion): HistorySave =
        writeHistory("inventory version ${version.id} of ${version.playerUuid}", { storage.saveVersion(version) }) {
            history.add(version)
        }

    /** Stores [record], or keeps it for storage when storage cannot take it now. */
    suspend fun saveDeathRecord(record: DeathRecord): HistorySave =
        writeHistory("death record ${record.id} of ${record.playerUuid}", { storage.saveDeathRecord(record) }) {
            history.add(record)
        }

    private suspend fun writeHistory(what: String, write: suspend () -> Boolean, keep: () -> Unit): HistorySave {
        if (isAvailable && storageReady) {
            val written = try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logging.error("Writing the $what failed", e)
                false
            }
            if (written) return HistorySave.WRITTEN
            checkConnection("writing the $what failed")
        }
        keep()
        withContext(Dispatchers.IO) { history.persist() }
        Logging.debug { "The $what waits for storage (${PendingHistory.FILE_NAME})" }
        return HistorySave.PENDING
    }

    /**
     * Writes the versions and death records that waited for storage. @return how many were written
     */
    suspend fun flushPendingHistory(): Int {
        if (history.size == 0 || !isAvailable || !storageReady) return 0
        var written = 0
        for (version in history.pendingVersions()) {
            if (!runCatching { storage.saveVersion(version) }.getOrDefault(false)) break
            history.written(version)
            written++
        }
        for (record in history.pendingDeaths()) {
            if (!runCatching { storage.saveDeathRecord(record) }.getOrDefault(false)) break
            history.written(record)
            written++
        }
        withContext(Dispatchers.IO) { history.persist() }
        if (written > 0) Logging.info("Wrote $written inventory version(s) and death record(s) that waited for storage")
        return written
    }

    // Invalidating and clearing the cache (commands, the API) drop cached copies only. Saves not
    // written yet are kept: dropping them would lose them. Deletes drop those too.

    /**
     * Invalidates cache for a player.
     */
    fun invalidateCache(uuid: UUID) {
        cache.invalidateWrittenEntries(uuid, null)
    }

    /**
     * Invalidates specific cache entry.
     */
    fun invalidateCache(uuid: UUID, group: String, gameMode: GameMode?) {
        cache.invalidateWritten(uuid, group, storageGameMode(group, gameMode))
    }

    /**
     * Invalidates every cache entry a player has in a group, whatever slot it is in.
     */
    fun invalidateCacheForGroup(uuid: UUID, group: String) {
        cache.invalidateWrittenEntries(uuid, group)
    }

    /**
     * Another server wrote [uuid]'s data in [group] (all groups when null): drop what is cached
     * here so the next load reads it from storage. Every slot of the group goes, since a
     * gamemode-separated group caches one entry per gamemode. Saves of ours that are not written
     * yet are kept; dropping them would lose them.
     */
    fun onRemoteUpdate(uuid: UUID, group: String?) {
        val count = cache.invalidateWrittenEntries(uuid, group)
        Logging.debug { "Cache invalidated for $uuid (group: ${group ?: "all"}, $count entries) via sync" }
    }

    /**
     * Clears all cache entries.
     */
    fun clearCache(): Int = cache.clearWritten()

    /**
     * Gets cache statistics.
     */
    fun getCacheStats() = cache.getStats()

    /**
     * Gets storage entry count.
     */
    suspend fun getEntryCount(): Int {
        return read("counting the stored records", { false }) { storage.getEntryCount() }
    }

    /**
     * Gets storage size.
     */
    suspend fun getStorageSize(): Long = storage.getStorageSize()

    /**
     * Checks storage health.
     */
    suspend fun isHealthy(): Boolean = storageReady && storage.isHealthy()

    /**
     * Flushes all dirty cache entries to storage.
     */
    suspend fun flushDirtyEntries(): Int {
        if (history.size > 0) flushPendingHistory()
        val dirty = cache.getDirtyEntries()
        if (dirty.isEmpty()) return 0
        if (!storageReady) {
            // Protected mode: they stay pending (and journalled) until storage is back.
            if (!journalActive) updateJournal()
            return 0
        }

        Logging.debug { "Flushing ${dirty.size} dirty cache entries" }

        // NOTE: each entry's version was already incremented by savePlayerData when it was marked
        // dirty. Do NOT increment again here, or persisted versions drift ahead of reality and trip
        // sync conflict detection.

        val outcome = writePending(dirty, "Write-behind flush failed")
        if (!outcome.allSettled) {
            Logging.warning(
                "Write-behind flush persisted ${outcome.written}/${dirty.size} entries; " +
                    "keeping the remainder dirty for retry"
            )
        }
        afterWrite(outcome.allSettled)
        afterWriteAttempt(outcome.allSettled)

        return outcome.written
    }

    /**
     * What [writePending] did: [written] entries reached storage or were settled (a replayed save
     * storage already had a newer version of); [allSettled] when none of them is still pending.
     */
    private class WriteOutcome(val written: Int, val allSettled: Boolean)

    /**
     * Writes the pending saves [entries]. Saves made on this server go in one batch; saves replayed
     * from the journal, or for a player this server does not serve ([holdsPlayer]), are written one
     * by one, only over an older stored version. A written save
     * is marked clean (unless a newer save replaced it meanwhile) and broadcast; a replayed save
     * storage has a newer version of is dropped. Everything else stays pending.
     */
    private suspend fun writePending(entries: List<PlayerData>, failureMessage: String): WriteOutcome {
        val (replays, fresh) = entries.partition { isReplay(it) || !holdsPlayer(it.uuid) }
        var written = 0
        var allSettled = true

        if (fresh.isNotEmpty()) {
            val saved = try {
                timed(save = true, records = fresh.size) { storage.savePlayerDataBatch(fresh).also { ok(it == fresh.size) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logging.error(failureMessage, e)
                0
            }
            written += saved
            if (saved == fresh.size) {
                fresh.forEach { data ->
                    // A save that replaced the entry during the write is not on disk yet.
                    cache.markCleanIfCurrent(data)
                    broadcastDataUpdate(data)
                }
            } else {
                // savePlayerDataBatch reports only a count, not which entries failed, so keep
                // them ALL dirty for the next flush rather than dropping whatever did not persist.
                // Re-saving the ones that succeeded is harmless (idempotent upsert).
                allSettled = false
            }
        }

        replays.forEach { data -> if (writeIfNewer(data)) written++ else allSettled = false }
        return WriteOutcome(written, allSettled)
    }

    /**
     * Writes a save unless storage holds the same or a newer version of its slot. @return false when storage could not be asked (the save stays pending)
     */
    private suspend fun writeIfNewer(data: PlayerData): Boolean {
        val kind = if (isReplay(data)) "journalled save" else "save"
        val result = try {
            storage.savePlayerDataIfNewer(data)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("Writing the $kind of ${data.uuid} in group '${data.group}' failed", e)
            return false
        }
        val key = versionKey(data)
        replayed.remove(key, data.version)
        when (result) {
            ConditionalSaveResult.Written -> {
                cache.markCleanIfCurrent(data)
                broadcastDataUpdate(data)
            }
            is ConditionalSaveResult.NotNewer -> {
                if (result.storedVersion != data.version) {
                    Logging.warning(
                        "Skipped the $kind of ${data.uuid} in group '${data.group}' " +
                            "(${data.storageGameMode?.name ?: "combined slot"}, version ${data.version}): " +
                            "storage holds version ${result.storedVersion}, saved after it, possibly by another " +
                            "server. The newer stored record is kept."
                    )
                }
                knownVersions.merge(key, result.storedVersion, ::maxOf)
                // Drop the older copy so the next load reads the stored record.
                cache.markCleanIfCurrent(data)
                cache.invalidateWritten(data.uuid, data.group, data.storageGameMode)
            }
        }
        return true
    }

    /**
     * Writes [uuid]'s saves that are still waiting in the write-behind cache. Network sync calls
     * this before giving up the player's lock, so the next server reads their latest inventory.
     *
     * @return true when nothing of theirs is left unwritten
     */
    suspend fun flushPlayer(uuid: UUID): Boolean {
        val dirty = cache.getDirtyEntries().filter { it.uuid == uuid }
        if (dirty.isEmpty()) return true
        if (!storageReady) return false

        val outcome = writePending(dirty, "Writing the pending saves of $uuid failed")
        if (!outcome.allSettled) {
            Logging.warning("Wrote ${outcome.written}/${dirty.size} pending saves for $uuid; keeping them dirty for retry")
        }
        afterWrite(outcome.allSettled)
        return outcome.allSettled
    }

    /**
     * Whether the background write-behind job is currently running. When false, async saves must
     * persist themselves rather than relying on a flush that will never happen.
     */
    private fun isWriteBehindActive(): Boolean = writeBehindJob?.isActive == true

    // Retries pending saves when write-behind is off (saves are then written as they are made,
    // and only one storage refused waits here).
    private var retryJob: Job? = null

    /** How often pending saves are retried when write-behind is off. */
    internal var retryIntervalMillis = 30_000L

    /** Starts write-behind when it is configured, otherwise the retry of refused saves. */
    private fun startFlushing() {
        val cacheConfig = plugin.configManager.mainConfig.cache
        if (cacheConfig.enabled && cacheConfig.writeBehindSeconds > 0) {
            startWriteBehind()
            return
        }
        retryJob = scope.launch {
            while (isActive) {
                delay(retryIntervalMillis)
                if (cache.getDirtyCount() == 0) continue
                try {
                    flushDirtyEntries()
                } catch (e: Exception) {
                    Logging.error("Retrying pending saves failed", e)
                }
            }
        }
    }

    /**
     * Starts the write-behind background job.
     */
    private fun startWriteBehind() {
        writeBehindJob = scope.launch {
            while (isActive) {
                delay(cache.writeBehindDelayMs)

                try {
                    val flushed = flushDirtyEntries()
                    if (flushed > 0) {
                        Logging.debug { "Write-behind: saved $flushed entries" }
                    }
                } catch (e: Exception) {
                    Logging.error("Write-behind error", e)
                }
            }
        }

        Logging.debug { "Write-behind job started (delay: ${cache.writeBehindDelayMs}ms)" }
    }

    private companion object {
        /** The key [Storage.loadAllPlayerDataResult] reports a failure of the whole read under. */
        const val STORAGE_FAILURE = "*"
        const val RECONNECT_FIRST_MILLIS = 5_000L
        const val RECONNECT_MAX_MILLIS = 60_000L
    }

}
