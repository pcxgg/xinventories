package sh.pcx.ashlar.inventories.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Test kit: what the plugin's data service promises for every write a plugin adds, checked against
 * a real SQLite storage behind an {@link OutageStorage}. A plugin extends this once per kind of
 * write and says how to make change {@code n} ({@link #change}), whether the cache has it
 * ({@link #cached}) and how often the database holds it ({@link #stored}).
 *
 * <p>The contract: a change is in the cache at once and in the database after the storage
 * thread's next round; a change the database refuses stays queued, served from the cache, and is
 * written after the retry interval; a change queued when the server stops is written by
 * closing the service, or kept in the journal while the database is down and written once after
 * the restart; a damaged journal is reported and the service runs without it; a change made while
 * the database is read-only survives a cache refresh. When the plugin announces saved changes
 * ({@link #announces()}), each is announced exactly once, across restarts.
 *
 * <p>The storage thread runs only when a test calls {@link #round()}; the clock moves only when it
 * calls {@link #advance}.
 *
 * <p>Ported from the PCX template's kit ({@code common/testkit/DataServiceContract}) to
 * xInventories' {@code StorageService}: the template's {@code DataService}, {@code DataStorage},
 * {@code PendingJournal}, {@code ManualExecutor} and clock are replaced by the hooks below ({@code S}
 * is the service, {@code T} the storage interface), and the log lines the template's service
 * writes by {@link #keptAtStop}, {@link #readBack} and {@link #journalUnreadable}. The assertions
 * are the template's.
 */
public abstract class DataServiceContract<S, T> {

    @TempDir
    protected Path folder;

    protected OutageStorage<T> outage;
    private final List<S> started = new ArrayList<>();
    private T checker;

    /** Makes change number {@code n} through the service, the way the plugin's code does. */
    protected abstract void change(S service, int n);

    /** Whether the service's cache holds change {@code n}. */
    protected abstract boolean cached(S service, int n);

    /** How many times {@code storage} holds change {@code n}: 1 once it is written, never more. */
    protected abstract int stored(T storage, int n) throws Exception;

    /**
     * Whether the plugin announces saved changes; if so, {@link #onSaved} reports change
     * {@code n} each time the service announces it.
     */
    protected boolean announces() {
        return false;
    }

    /** Subscribes to the service's announcements of saved changes; see {@link #announces()}. */
    protected void onSaved(S service, IntConsumer saved) {
        throw new UnsupportedOperationException("announces() is true but onSaved is not overridden");
    }

    // ---- hooks: the plugin's service, storage, journal, storage thread and clock ----

    /** The storage interface the service talks to. */
    protected abstract Class<T> storageType();

    /** The calls of the storage that never fail, outage or not (closing it). */
    protected abstract java.util.Set<String> neverFail();

    /** The real storage, uninitialised: SQLite in {@link #folder}. */
    protected abstract T newStorage();

    protected abstract void initStorage(T storage) throws Exception;

    protected abstract void closeStorage(T storage) throws Exception;

    /** The plugin's service on {@code storage}, logging to {@code log}, its journal in {@link #folder}. */
    protected abstract S newService(T storage, RecordingLog log);

    /** Starts the service, as the plugin does on enable. */
    protected abstract void startService(S service) throws Exception;

    /** Closes the service, as the plugin does on disable. */
    protected abstract void closeService(S service);

    /** How many changes wait for the database. */
    protected abstract int pendingWrites(S service);

    /** Whether the service's last write reached the database. */
    protected abstract boolean healthy(S service);

    /** Whether the service started and serves data. */
    protected abstract boolean loaded(S service);

    /** The service's timed work that is due at the current clock (retries, refreshes). */
    protected abstract void maintenance(S service);

    /** One round of the storage thread. */
    protected abstract void round();

    /** Moves the clock on. */
    protected abstract void advance(long millis);

    /** The journal file the service keeps unwritten changes in. */
    protected abstract Path journalFile();

    /** The start of the log line about {@code n} changes kept at stop (the template's "WARN n change(s)"). */
    protected String keptAtStop(int n) {
        return "WARN " + n + " change(s)";
    }

    /** Part of the log line about changes read back from the journal at start. */
    protected String readBack() {
        return "read back from";
    }

    /** The start of the log line about a journal that cannot be read. */
    protected String journalUnreadable() {
        return "ERROR " + journalFile().getFileName() + " cannot be read";
    }

    @BeforeEach
    void openServiceContract() {
        outage = OutageStorage.wrap(storageType(), newStorage(), neverFail());
    }

    @AfterEach
    void closeServiceContract() throws Exception {
        for (S service : started) {
            closeService(service);
        }
        if (checker != null) {
            closeStorage(checker);
        }
    }

    /** A started service with a journal, its first round run. */
    protected S start(RecordingLog log) throws Exception {
        S service = newService(outage.storage(), log);
        started.add(service);
        startService(service);
        round();
        return service;
    }

    /** Closes a service started by {@link #start}, as the plugin does on disable. */
    protected void stop(S service) {
        started.remove(service);
        closeService(service);
    }

    /** How often the database holds change {@code n}, read through a storage of its own. */
    protected int storedNow(int n) throws Exception {
        if (checker == null) {
            checker = newStorage();
            initStorage(checker);
        }
        return stored(checker, n);
    }

    @Test
    public void aChangeIsCachedAtOnceAndStoredAfterTheNextRound() throws Exception {
        S service = start(new RecordingLog());

        change(service, 1);
        assertTrue(cached(service, 1), "in the cache at once");
        assertEquals(1, pendingWrites(service));
        assertEquals(0, storedNow(1), "not before the storage thread ran");

        round();
        assertEquals(0, pendingWrites(service));
        assertEquals(1, storedNow(1));
    }

    @Test
    public void aChangeTheDatabaseRefusesStaysQueuedAndIsWrittenAfterTheRetryInterval() throws Exception {
        S service = start(new RecordingLog());
        outage.down = true;

        change(service, 1);
        round();
        assertEquals(1, pendingWrites(service));
        assertFalse(healthy(service));
        assertTrue(cached(service, 1), "the cache keeps serving the change");

        outage.down = false;
        maintenance(service);
        assertEquals(1, pendingWrites(service), "not before the retry interval");

        advance(10_000);
        maintenance(service);
        assertEquals(0, pendingWrites(service));
        assertTrue(healthy(service));
        assertEquals(1, storedNow(1));
    }

    @Test
    public void changesQueuedAtShutdownAreWrittenByClose() throws Exception {
        S service = start(new RecordingLog());
        change(service, 1);
        change(service, 2);

        stop(service);

        assertEquals(1, storedNow(1));
        assertEquals(1, storedNow(2));
        assertFalse(Files.exists(journalFile()), "nothing was left to keep");
    }

    @Test
    public void aRestartDuringAnOutageKeepsTheChangesAndWritesEachOnceTheDatabaseIsBack() throws Exception {
        outage.down = true;
        RecordingLog firstRun = new RecordingLog();
        S before = start(firstRun);
        change(before, 1);
        change(before, 2);
        stop(before);
        assertTrue(firstRun.has(keptAtStop(2)), firstRun.toString());
        assertTrue(Files.exists(journalFile()), "kept for the next start");

        RecordingLog secondRun = new RecordingLog();
        S after = start(secondRun);
        assertTrue(secondRun.lines.stream().anyMatch(line -> line.contains(readBack())), secondRun.toString());
        assertTrue(cached(after, 1) && cached(after, 2), "the cache has the changes before the database");
        assertEquals(2, pendingWrites(after));

        outage.down = false;
        advance(10_000);
        maintenance(after);
        assertEquals(0, pendingWrites(after));
        assertEquals(1, storedNow(1));
        assertEquals(1, storedNow(2));
        assertFalse(Files.exists(journalFile()), "deleted once the queue is empty");

        stop(after);
        S third = start(new RecordingLog());
        assertEquals(0, pendingWrites(third), "not replayed a second time");
    }

    @Test
    public void aDamagedJournalIsReportedAndTheServiceStartsWithoutIt() throws Exception {
        Files.writeString(journalFile(), "garbage");
        RecordingLog log = new RecordingLog();

        S service = start(log);

        assertTrue(log.has(journalUnreadable()), log.toString());
        assertTrue(loaded(service), "the service runs on");
        assertEquals(0, pendingWrites(service));
    }

    @Test
    public void aChangeMadeWhileTheDatabaseIsReadOnlySurvivesARefresh() throws Exception {
        S service = start(new RecordingLog());
        outage.writesDown = true;

        change(service, 1);
        round();
        advance(30_000);
        maintenance(service);

        assertEquals(1, pendingWrites(service));
        assertTrue(cached(service, 1), "the queued change wins over the database");
    }

    @Test
    public void eachSavedChangeIsAnnouncedOnceEvenAcrossARestartDuringAnOutage() throws Exception {
        Assumptions.assumeTrue(announces(), "the plugin announces no saved changes");
        List<Integer> announced = new CopyOnWriteArrayList<>();

        S first = newService(outage.storage(), new RecordingLog());
        onSaved(first, announced::add);
        started.add(first);
        startService(first);
        round();
        change(first, 1);
        round();
        assertEquals(List.of(1), announced, "announced when saved");

        outage.down = true;
        change(first, 2);
        round();
        stop(first);
        assertEquals(List.of(1), announced, "nothing is known of change 2 yet");

        outage.down = false;
        S second = newService(outage.storage(), new RecordingLog());
        onSaved(second, announced::add);
        started.add(second);
        startService(second);
        round();
        stop(second);

        S third = newService(outage.storage(), new RecordingLog());
        onSaved(third, announced::add);
        started.add(third);
        startService(third);
        round();

        assertEquals(List.of(1, 2), announced, "each change once");
    }
}
