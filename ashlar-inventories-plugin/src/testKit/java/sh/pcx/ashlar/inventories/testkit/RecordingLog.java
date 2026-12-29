package sh.pcx.ashlar.inventories.testkit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * Test kit: a log that keeps every line as {@code "INFO ..."}, {@code "WARN ..."},
 * {@code "ERROR ..."} or {@code "DEBUG ..."}.
 *
 * <p>Ported from the PCX template's kit: xInventories logs through {@code java.util.logging} (its
 * {@code Logging} object) rather than the template's {@code PluginLog}, so this is a logging
 * handler; SEVERE is ERROR, WARNING is WARN, and an INFO line starting {@code [DEBUG]} is DEBUG.
 */
public final class RecordingLog extends Handler {

    public final List<String> lines = new CopyOnWriteArrayList<>();

    @Override
    public void publish(LogRecord record) {
        String message = record.getMessage();
        Throwable error = record.getThrown();
        if (record.getLevel().intValue() >= Level.SEVERE.intValue()) {
            lines.add("ERROR " + message + (error == null ? "" : " (" + error + ")"));
        } else if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
            lines.add("WARN " + message);
        } else if (message != null && message.startsWith("[DEBUG] ")) {
            lines.add("DEBUG " + message.substring("[DEBUG] ".length()));
        } else {
            lines.add("INFO " + message);
        }
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }

    /** Whether a line starts with {@code start}. */
    public boolean has(String start) {
        return lines.stream().anyMatch(line -> line.startsWith(start));
    }

    public long count(String start) {
        return lines.stream().filter(line -> line.startsWith(start)).count();
    }

    @Override
    public String toString() {
        return String.join("\n", lines);
    }
}
