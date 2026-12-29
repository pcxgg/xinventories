package sh.pcx.ashlar.inventories.testkit;

import java.util.Map;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemorySection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Test kit: a Bukkit configuration that remembers every path the code asked for, for
 * {@link ConfigContract} on a plugin that reads its settings from a Bukkit
 * {@code FileConfiguration} (xInventories) instead of the template's {@code ConfigReader}.
 *
 * <p>Every typed getter ({@code getInt}, {@code getString}, {@code getConfigurationSection},
 * {@code contains}, ...) goes through {@code get(path, def)}; this records the full path of each
 * call the code made, on the root or on a section it got from it. The calls Bukkit makes itself
 * while walking a dotted path are not recorded.
 */
public final class RecordingYaml extends YamlConfiguration {

    private final Recorder recorder;

    private static final class Recorder {
        final Set<String> asked;
        int depth;

        Recorder(Set<String> asked) {
            this.asked = asked;
        }
    }

    private RecordingYaml(Recorder recorder) {
        this.recorder = recorder;
    }

    /** {@code file} as a configuration that adds every path asked for to {@code asked}. */
    public static RecordingYaml of(Map<?, ?> file, Set<String> asked) {
        RecordingYaml root = new RecordingYaml(new Recorder(asked));
        fill(root, file, root.recorder);
        return root;
    }

    private static void fill(ConfigurationSection section, Map<?, ?> map, Recorder recorder) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if (entry.getValue() instanceof Map<?, ?> child) {
                Section created = new Section(section, key, recorder);
                section.set(key, created);
                fill(created, child, recorder);
            } else {
                section.set(key, entry.getValue());
            }
        }
    }

    static Object record(Recorder recorder, String prefix, String path, Getter getter) {
        boolean outer = recorder.depth == 0;
        recorder.depth++;
        try {
            Object value = getter.get();
            if (outer) {
                recorder.asked.add(prefix.isEmpty() ? path : prefix + "." + path);
            }
            return value;
        } finally {
            recorder.depth--;
        }
    }

    @FunctionalInterface
    interface Getter {
        Object get();
    }

    @Override
    public Object get(String path, Object def) {
        return record(recorder, "", path, () -> super.get(path, def));
    }

    /** A section below the root that records too. */
    private static final class Section extends MemorySection {
        private final Recorder recorder;

        Section(ConfigurationSection parent, String path, Recorder recorder) {
            super(parent, path);
            this.recorder = recorder;
        }

        @Override
        public Object get(String path, Object def) {
            return record(recorder, getCurrentPath(), path, () -> super.get(path, def));
        }
    }
}
