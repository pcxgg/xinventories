package sh.pcx.ashlar.inventories.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Test kit: what every config file and the code that reads it must agree on. A plugin extends it
 * once per config file with the parsed bundled file and the call that reads its settings.
 *
 * <p>The contract: the bundled file reads without a problem; every key in it is read by the code
 * (a key nobody reads is a setting that does nothing); every key the code reads is in it (a
 * setting admins cannot find); a wrong value at any key, of any type, is reported and does not
 * throw, so one typo never takes the plugin down; an empty file gives the defaults without a
 * problem; the migration steps chain from the first layout to the current version, which the
 * bundled file declares.
 *
 * <p>A key counts as read when the code asked for it or for a section above it (a section read as
 * a whole). Keys read by other code than the settings reader go in {@link #readElsewhere()}; keys
 * read on purpose without a line in the file (hidden switches) in {@link #absentOnPurpose()}. Keys
 * read only when another setting is switched on are found through {@link #variants}.
 *
 * <p>Ported from the PCX template's kit ({@code common/testkit/ConfigContract}) to xInventories,
 * which reads its settings from a Bukkit {@code FileConfiguration} instead of the template's
 * {@code ConfigReader}: {@link #read} replaces the reader (with {@link RecordingYaml} recording the
 * keys asked), {@link #migrationSteps()} the template's {@code ConfigMigration} list, and
 * {@link #versionKey()} its {@code ConfigMigrations.VERSION_KEY}. The assertions are the template's.
 */
public abstract class ConfigContract {

    /** The bundled file, parsed: nested maps, lists and scalars. */
    protected abstract Map<?, ?> bundled() throws Exception;

    /**
     * Reads the settings from {@code file} the way the plugin does and returns the problems it
     * reported; every key the code asked for is added to {@code asked}.
     */
    protected abstract List<String> read(Map<?, ?> file, Set<String> asked);

    /** The migration steps of this file, as {@code {from, to}} versions. */
    protected abstract List<int[]> migrationSteps();

    /** The layout version this build writes. */
    protected abstract int currentVersion();

    /** The key that holds the layout version. */
    protected abstract String versionKey();

    /** Keys in the file that other code reads (the layout version, by the migrations). */
    protected Set<String> readElsewhere() {
        return Set.of(versionKey());
    }

    /** Keys the code reads that the bundled file leaves out on purpose. */
    protected Set<String> absentOnPurpose() {
        return Set.of();
    }

    /**
     * The bundled file and the variants of it that switch on what the bundled values leave off,
     * so that keys read only then count as read: for example the bundled file with
     * {@code storage.type} set to {@code mysql} through {@link #with}.
     */
    protected List<Map<?, ?>> variants(Map<?, ?> bundled) {
        return List.of(bundled);
    }

    /** Reads {@code file} and returns the problems reported. */
    protected List<String> problems(Map<?, ?> file) {
        return read(file, new LinkedHashSet<>());
    }

    /** The value at a dotted path of nested maps, or null. */
    protected static Object valueAt(Map<?, ?> map, String path) {
        Object current = map;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> m)) {
                return null;
            }
            current = m.get(part);
        }
        return current;
    }

    /** Every leaf of {@code map} (a scalar, a list or an empty section) by its dotted path. */
    protected static Map<String, Object> leaves(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        collect("", map, out);
        return out;
    }

    private static void collect(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String path = prefix + entry.getKey();
            if (entry.getValue() instanceof Map<?, ?> child && !child.isEmpty()) {
                collect(path + ".", child, out);
            } else {
                out.put(path, entry.getValue());
            }
        }
    }

    /** A deep copy of {@code map} with {@code path} set to {@code value}. */
    protected static Map<String, Object> with(Map<?, ?> map, String path, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>();
        int dot = path.indexOf('.');
        String head = dot < 0 ? path : path.substring(0, dot);
        boolean found = false;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object v = entry.getValue();
            if (key.equals(head)) {
                found = true;
                v = dot < 0 ? value : with(v instanceof Map<?, ?> m ? m : Map.of(), path.substring(dot + 1), value);
            }
            copy.put(key, v);
        }
        if (!found) {
            copy.put(head, dot < 0 ? value : with(Map.of(), path.substring(dot + 1), value));
        }
        return copy;
    }

    private static boolean readOrUnder(String path, Set<String> asked) {
        for (String prefix = path; ; prefix = prefix.substring(0, prefix.lastIndexOf('.'))) {
            if (asked.contains(prefix)) {
                return true;
            }
            if (prefix.indexOf('.') < 0) {
                return false;
            }
        }
    }

    private Set<String> asked() throws Exception {
        Set<String> asked = new LinkedHashSet<>();
        for (Map<?, ?> variant : variants(bundled())) {
            read(variant, asked);
        }
        return asked;
    }

    /** The template's {@code ConfigMigrations.verifyChain}: one step from each version below the current one. */
    static void verifyChain(List<int[]> steps, int currentVersion) {
        for (int version = 1; version < currentVersion; version++) {
            int finalVersion = version;
            long count = steps.stream().filter(step -> step[0] == finalVersion).count();
            if (count != 1) {
                throw new IllegalStateException(count + " config migration steps from version " + version
                        + "; expected exactly one");
            }
        }
        for (int[] step : steps) {
            if (step[0] < 1 || step[0] >= currentVersion) {
                throw new IllegalStateException("config migration step from version " + step[0]
                        + " is outside 1.." + (currentVersion - 1));
            }
        }
    }

    @Test
    public void theBundledFileReadsWithoutProblems() throws Exception {
        for (Map<?, ?> variant : variants(bundled())) {
            assertEquals(List.of(), problems(variant));
        }
    }

    @Test
    public void everyKeyInTheBundledFileIsReadByTheCode() throws Exception {
        Set<String> asked = asked();
        Set<String> unread = new TreeSet<>();
        for (String path : leaves(bundled()).keySet()) {
            if (!readElsewhere().contains(path) && !readOrUnder(path, asked)) {
                unread.add(path);
            }
        }
        assertEquals(Set.of(), unread, "keys in the bundled file that no code reads");
    }

    @Test
    public void everyKeyTheCodeReadsIsInTheBundledFile() throws Exception {
        Map<?, ?> file = bundled();
        Set<String> missing = new TreeSet<>();
        for (String path : asked()) {
            if (valueAt(file, path) == null && !absentOnPurpose().contains(path)) {
                missing.add(path);
            }
        }
        assertEquals(Set.of(), missing, "keys the code reads that the bundled file lacks");
    }

    @Test
    public void aWrongValueAtAnyKeyIsReportedAndNeverThrows() throws Exception {
        Map<?, ?> file = bundled();
        List<String> silent = new ArrayList<>();
        for (String path : leaves(file).keySet()) {
            if (readElsewhere().contains(path)) {
                continue;
            }
            boolean reported = false;
            for (Map<?, ?> variant : variants(file)) {
                try {
                    reported |= !problems(with(variant, path, Map.of("not", List.of("a", "value")))).isEmpty();
                } catch (RuntimeException e) {
                    fail(path + ": a wrong value threw " + e, e);
                    return;
                }
            }
            if (!reported) {
                silent.add(path);
            }
        }
        assertEquals(List.of(), silent, "keys where a wrong value is taken without a report");
    }

    @Test
    public void anEmptyFileGivesTheDefaultsWithoutProblems() {
        assertEquals(List.of(), problems(Map.of()));
    }

    @Test
    public void theMigrationsChainToTheCurrentVersionTheBundledFileDeclares() throws Exception {
        verifyChain(migrationSteps(), currentVersion());
        Object declared = valueAt(bundled(), versionKey());
        assertFalse(declared == null, "the bundled file has no " + versionKey());
        assertEquals(String.valueOf(currentVersion()), String.valueOf(declared));
    }
}
