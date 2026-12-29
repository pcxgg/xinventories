package sh.pcx.ashlar.inventories.internal.storage

import sh.pcx.ashlar.inventories.loader.Dependency
import sh.pcx.ashlar.inventories.loader.DependencyManager
import java.net.URLClassLoader
import java.nio.file.Path
import java.sql.Driver
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * JDBC drivers that servers do not ship (MariaDB's, PostgreSQL's). The jar is downloaded once into
 * the plugin's `libraries` folder by [DependencyManager], which checks its SHA-256 against
 * [Dependency] before it is used, and loaded in a class loader of its own whose parent is the
 * plugin's. One loader per driver for the life of the server, so a reload reuses it.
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
            "Set storage.type to mariadb in config.yml (xInventories then downloads MariaDB's driver, which " +
            "also talks to MySQL) and run /xinv reload; until then xInventories stays in protected mode"

    private val loaders = ConcurrentHashMap<Dependency, ClassLoader>()

    /**
     * The class loader that has [dependency]'s driver classes, downloading the jar if
     * [librariesDir] does not hold a copy with the right checksum.
     *
     * @throws sh.pcx.ashlar.inventories.loader.DependencyException when it cannot be downloaded or verified
     */
    fun classLoader(dependency: Dependency, librariesDir: Path, logger: Logger): ClassLoader =
        loaders[dependency] ?: synchronized(loaders) {
            loaders.getOrPut(dependency) {
                val jar = DependencyManager(librariesDir, logger).loadDependencies(listOf(dependency))
                    .getValue(dependency)
                URLClassLoader(arrayOf(jar.toUri().toURL()), JdbcDrivers::class.java.classLoader)
            }
        }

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
