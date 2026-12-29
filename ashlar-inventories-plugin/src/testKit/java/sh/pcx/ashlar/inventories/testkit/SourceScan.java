package sh.pcx.ashlar.inventories.testkit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Test kit: the plugin's own source files, for the checks that read code (permissions checked,
 * message keys sent, text written straight into a class). Tests run in the project folder, so the
 * paths are relative to it.
 *
 * <p>xInventories is Kotlin with a Java loader: the shipped source sets are {@code src/main/kotlin},
 * {@code src/paper/kotlin} and {@code src/main/java}, and both {@code .kt} and {@code .java} files count.
 */
public final class SourceScan {

    /** The source sets that end up in the plugin jar. */
    public static final List<Path> SHIPPED = List.of(Path.of("src/main/kotlin"), Path.of("src/paper/kotlin"),
            Path.of("src/main/java"));

    /** One line of a source file. */
    public record Line(Path file, int number, String text) {

        @Override
        public String toString() {
            return file + ":" + number + ": " + text.strip();
        }
    }

    private SourceScan() {
    }

    /** Every line of every .kt and .java file under {@code roots} that exist. */
    public static List<Line> lines(List<Path> roots) {
        List<Line> out = new ArrayList<>();
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".kt") || p.toString().endsWith(".java"))
                        .sorted().toList()) {
                    List<String> text = Files.readAllLines(file, StandardCharsets.UTF_8);
                    for (int i = 0; i < text.size(); i++) {
                        out.add(new Line(file, i + 1, text.get(i)));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    /** {@link #lines(List)} of the shipped source sets, without comment lines. */
    public static List<Line> shippedCode() {
        return lines(SHIPPED).stream().filter(line -> !isComment(line.text())).toList();
    }

    static boolean isComment(String text) {
        String t = text.strip();
        return t.startsWith("//") || t.startsWith("*") || t.startsWith("/*");
    }
}
