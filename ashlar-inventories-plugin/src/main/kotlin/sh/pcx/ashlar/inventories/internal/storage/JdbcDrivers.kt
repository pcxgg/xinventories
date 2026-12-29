package sh.pcx.ashlar.inventories.internal.storage

import java.sql.Driver

/**
 * Which JDBC driver to use. MySQL's is the server's own; MariaDB's and PostgreSQL's are feature
 * sets of the plugin (build.gradle), fetched by [sh.pcx.ashlar.inventories.PluginContext.driverLoader].
 */
object JdbcDrivers {

    /**
     * The MySQL-protocol drivers a server may ship, in the order they are tried: Connector/J 8+,
     * MariaDB Connector/J, Connector/J 5. Spigot, Paper and Folia ship Connector/J in their
     * `libraries`, but do not register it where [java.sql.DriverManager] finds it for a plugin, so
     * the class is named to HikariCP explicitly (see [findDriver]).
     */
    val SERVER_MYSQL_DRIVERS = listOf("com.mysql.cj.jdbc.Driver", "org.mariadb.jdbc.Driver", "com.mysql.jdbc.Driver")

    /** MariaDB Connector/J's driver class: it takes `jdbc:mariadb:` URLs and its own parameters. */
    const val MARIADB_DRIVER = "org.mariadb.jdbc.Driver"

    /**
     * The first of [candidates] that [loader] can load and that is a JDBC driver, or null when it
     * has none of them. Classes are not initialized here.
     */
    fun findDriver(candidates: List<String>, loader: ClassLoader): String? = candidates.firstOrNull { name ->
        try {
            Driver::class.java.isAssignableFrom(loader.loadClass(name))
        } catch (e: ClassNotFoundException) {
            false
        } catch (e: LinkageError) {
            false
        }
    }

    /** What to tell the owner when the server has none of [SERVER_MYSQL_DRIVERS]. */
    fun noMysqlDriverMessage(): String =
        "this server ships no MySQL JDBC driver (looked for ${SERVER_MYSQL_DRIVERS.joinToString()}). " +
            "Set storage.type to mariadb in config.yml (Ashlar Inventories then downloads MariaDB's driver, which " +
            "also talks to MySQL) and run /ashinv reload; until then Ashlar Inventories stays in protected mode"

    /**
     * Runs [block] with [loader] as the thread's context class loader: HikariCP looks a driver class
     * up there before its own loader, which cannot see a driver in a separate jar.
     */
    fun <T> withContextClassLoader(loader: ClassLoader?, block: () -> T): T {
        if (loader == null) return block()
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        thread.contextClassLoader = loader
        try {
            return block()
        } finally {
            thread.contextClassLoader = previous
        }
    }
}
