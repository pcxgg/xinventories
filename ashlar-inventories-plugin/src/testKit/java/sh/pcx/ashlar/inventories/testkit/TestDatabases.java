package sh.pcx.ashlar.inventories.testkit;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Test kit: the databases tests run on. SQLite is a file in the test's data folder; MySQL/MariaDB
 * is a real server named by an environment variable ({@code mysql://user:password@host:port/database}),
 * with a table prefix of its own per call so tests on one database never meet.
 *
 * <p>Ported from the PCX template's kit: xInventories has no {@code StorageSettings}, so this
 * hands out the connection details and the subclass builds the plugin's own config from them.
 */
public final class TestDatabases {

    /** The environment variable that names the MySQL/MariaDB server for tests. */
    public static final String MYSQL_URL = "XINVENTORIES_TEST_MYSQL_URL";

    /** A MySQL/MariaDB server for a test, with a table prefix nothing else uses. */
    public record Server(String host, int port, String database, String user, String password, String prefix) {
    }

    private TestDatabases() {
    }

    /** A table prefix of its own, for a test on a shared database. */
    public static String freshPrefix() {
        return "t" + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x10000, 0xfffff)) + "_";
    }

    /** The server {@link #MYSQL_URL} names, with a fresh table prefix; fails when it is unset. */
    public static Server mysql() {
        String url = System.getenv(MYSQL_URL);
        if (url == null || url.isBlank()) {
            throw new IllegalStateException(MYSQL_URL + " is not set; guard the test with "
                    + "@EnabledIfEnvironmentVariable(named = \"" + MYSQL_URL + "\", matches = \".+\")");
        }
        return mysql(url);
    }

    /** The server {@code url} names ({@code mysql://user:password@host:port/database}). */
    public static Server mysql(String url) {
        URI uri = URI.create(url);
        String user = "root";
        String password = "";
        if (uri.getRawUserInfo() != null) {
            String[] parts = uri.getRawUserInfo().split(":", 2);
            user = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            password = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
        }
        String database = uri.getPath() == null || uri.getPath().length() <= 1 ? "xinventories_test"
                : uri.getPath().substring(1);
        return new Server(uri.getHost(), uri.getPort() < 0 ? 3306 : uri.getPort(), database, user, password,
                freshPrefix());
    }
}
