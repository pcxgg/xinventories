package sh.pcx.ashlar.inventories.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Test kit: what every SQL storage must do, whatever its tables. A plugin's storage test extends
 * this once (its own operations go in the subclass) and runs it on SQLite and on MySQL/MariaDB.
 *
 * <p>The contract: an empty database is migrated to the current schema version; preparing it
 * again changes nothing; every step can run again after it was applied (MySQL commits DDL on its
 * own, so a step that died half-way runs again from its start); a step that fails is not
 * recorded; a schema from a newer plugin is refused; a read-only client waits for a writer; two
 * servers preparing one empty database at the same moment both start; a shared database reports
 * its clock. {@link #together} runs two storage handles at once for a plugin's own
 * check-then-insert writes.
 *
 * <p>Ported from the PCX template's kit (pcx-plugin skill, {@code common/testkit/StorageContract})
 * to xInventories, whose storage is Kotlin with its own migrator: the template's classes
 * ({@code SqlDataStorage}, {@code Migrations}, {@code DataSources}, {@code StorageSettings}) are
 * replaced by the hooks below; the assertions are the template's. {@code S} is the plugin's
 * storage handle (one server's connection pool).
 */
public abstract class StorageContract<S> {

    @TempDir
    protected Path dataFolder;

    /** What the storages opened here reported about the schema (at info level). */
    protected final List<String> infos = new CopyOnWriteArrayList<>();
    private final List<S> opened = new CopyOnWriteArrayList<>();

    /** One schema step as the contract sees it: its number, description and body. */
    public record Step(int version, String description, Body body) {
    }

    /** What a step does to the database. */
    @FunctionalInterface
    public interface Body {
        void apply(Connection connection) throws Exception;
    }

    // ---- hooks: the plugin's storage ----

    /** A storage handle on the test database (one server), not yet initialised. */
    protected abstract S newStorage(boolean readOnly);

    /** Initialises (migrates) {@code storage}, as the plugin does at startup. */
    protected abstract void init(S storage) throws Exception;

    /** Closes {@code storage}. */
    protected abstract void shutdown(S storage) throws Exception;

    /** A fresh connection on the test database, outside any storage handle. */
    protected abstract Connection connect() throws Exception;

    /** Whether the test database is MySQL/MariaDB (shared, outlives the test). */
    protected abstract boolean mysql();

    /** The plugin's table prefix on the test database. */
    protected abstract String tablePrefix();

    /** The newest schema version this build knows. */
    protected abstract int currentVersion();

    /** The schema version recorded in the database. */
    protected abstract int schemaVersion(Connection connection) throws Exception;

    /** The plugin's schema steps, oldest first. */
    protected abstract List<Step> steps();

    /** Runs the plugin's migration on {@code connection} with {@code steps} instead of its own. */
    protected abstract void migrate(Connection connection, List<Step> steps) throws Exception;

    /** Records {@code version} as applied, as a (newer) plugin would. */
    protected abstract void recordVersion(Connection connection, int version) throws Exception;

    /** What the plugin throws when it refuses a schema from a newer plugin. */
    protected abstract Class<? extends Throwable> refusal();

    /** What a read-only client throws while no writer has created the schema. */
    protected abstract Class<? extends Throwable> notReady();

    /** The database's clock through {@code storage}, empty when the database is a local file. */
    protected abstract OptionalLong storageClock(S storage) throws Exception;

    @AfterEach
    void closeContract() throws Exception {
        for (S storage : opened) {
            shutdown(storage);
        }
        if (mysql()) {
            dropAll();
        }
    }

    /** A storage handle, closed after the test; not yet initialised. */
    protected S open(boolean readOnly) {
        S storage = newStorage(readOnly);
        opened.add(storage);
        return storage;
    }

    /** A writing storage handle, initialised (migrated). */
    protected S writer() throws Exception {
        S storage = open(false);
        init(storage);
        return storage;
    }

    /** Runs {@code sql} on a fresh connection. */
    protected void execute(String... sql) throws Exception {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            for (String line : sql) {
                statement.execute(line);
            }
        }
    }

    protected int schemaVersion() throws Exception {
        try (Connection connection = connect()) {
            return schemaVersion(connection);
        }
    }

    /** The tables in the database that carry the plugin's table prefix. */
    protected List<String> tables() throws Exception {
        String query = mysql()
                ? "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()"
                : "SELECT name FROM sqlite_master WHERE type = 'table'";
        List<String> found = new ArrayList<>();
        try (Connection connection = connect();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(query)) {
            while (rows.next()) {
                String name = rows.getString(1);
                if (name.toLowerCase(Locale.ROOT).startsWith(tablePrefix().toLowerCase(Locale.ROOT))) {
                    found.add(name);
                }
            }
        }
        return found;
    }

    /** Drops every table with the plugin's prefix; for databases that outlive the test. */
    protected void dropAll() throws Exception {
        List<String> drops = new ArrayList<>();
        for (String table : tables()) {
            drops.add("DROP TABLE IF EXISTS " + table);
        }
        if (!drops.isEmpty()) {
            execute(drops.toArray(String[]::new));
        }
    }

    /** One round of {@link #together}: what one of the two servers does. */
    @FunctionalInterface
    protected interface Side<S, T> {
        T run(S storage, int round) throws Exception;
    }

    /** Checks the two answers of one round of {@link #together}. */
    @FunctionalInterface
    protected interface Check<T> {
        void check(int round, T first, T second) throws Exception;
    }

    /**
     * Two servers on one database (two handles, each with its own pool), each running its side
     * at the same moment, {@code rounds} times; {@code check} sees both answers of each round.
     * The shape every check-then-insert write needs a test of.
     */
    protected <T> void together(int rounds, Side<S, T> first, Side<S, T> second, Check<T> check) throws Exception {
        S one = writer();
        S two = writer();
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < rounds; round++) {
                int r = round;
                CyclicBarrier start = new CyclicBarrier(2);
                Future<T> a = threads.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return first.run(one, r);
                });
                Future<T> b = threads.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return second.run(two, r);
                });
                check.check(round, a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            }
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    public void anEmptyDatabaseIsMigratedToTheCurrentVersion() throws Exception {
        writer();
        assertEquals(currentVersion(), schemaVersion());
        assertTrue(infos.stream().anyMatch(line -> line.contains("from version 0")), infos.toString());
    }

    @Test
    public void preparingTheDatabaseAgainChangesNothing() throws Exception {
        S first = writer();
        shutdown(first);
        infos.clear();
        writer();
        assertEquals(currentVersion(), schemaVersion());
        assertEquals(List.of(), infos);
    }

    @Test
    public void everyStepCanRunAgainAfterItWasApplied() throws Exception {
        shutdown(writer());
        try (Connection connection = connect()) {
            for (Step step : steps()) {
                try {
                    step.body().apply(connection);
                } catch (Exception e) {
                    fail("step " + step.version() + " (" + step.description() + ") cannot run again: " + e);
                }
            }
        }
    }

    @Test
    public void aSchemaFromANewerPluginIsRefused() throws Exception {
        shutdown(writer());
        try (Connection connection = connect()) {
            recordVersion(connection, currentVersion() + 1);
        }

        Throwable error = assertThrows(refusal(), this::writer);
        assertTrue(error.getMessage().contains("newer"), error.getMessage());
    }

    @Test
    public void aStepThatFailsIsNotRecordedAndRunsAgainNextTime() throws Exception {
        List<Step> steps = new ArrayList<>(steps());
        int broken = steps.size() + 1;
        steps.add(new Step(broken, "broken", connection -> {
            throw new SQLException("boom");
        }));
        try (Connection connection = connect()) {
            assertThrows(SQLException.class, () -> migrate(connection, steps));
            assertEquals(broken - 1, schemaVersion(connection));
        }
    }

    @Test
    public void aReadOnlyClientWaitsUntilAWriterHasCreatedTheSchema() throws Exception {
        S reader = open(true);
        assertThrows(notReady(), () -> init(reader));

        writer();
        init(reader);
    }

    /**
     * Two servers starting at once on an empty shared database both run the migration. The one
     * that records a version second must take it as done, not fail on the duplicate key ("Cannot
     * prepare the database: Duplicate entry '1' for key 'PRIMARY'", found with two backends behind
     * a proxy).
     */
    @Test
    public void twoServersPreparingAnEmptyDatabaseAtOnceBothStart() throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 8; round++) {
                dropAll();
                S one = open(false);
                S two = open(false);
                CyclicBarrier start = new CyclicBarrier(2);
                Future<?> a = threads.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    init(one);
                    return null;
                });
                Future<?> b = threads.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    init(two);
                    return null;
                });
                try {
                    a.get(30, TimeUnit.SECONDS);
                    b.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    fail("round " + round + ": " + e.getCause(), e.getCause());
                }
                shutdown(one);
                shutdown(two);
                assertEquals(currentVersion(), schemaVersion(), "round " + round);
            }
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    public void aSharedDatabaseReportsItsClockAndALocalFileLeavesItToThisMachine() throws Exception {
        long before = System.currentTimeMillis();
        OptionalLong storageClock = storageClock(writer());
        if (mysql()) {
            // The database server's clock; a test database runs nearby.
            assertTrue(Math.abs(storageClock.orElseThrow() - before) < 60_000, storageClock + ", local " + before);
        } else {
            assertEquals(OptionalLong.empty(), storageClock);
        }
    }
}
