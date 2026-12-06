package sh.pcx.xinventories.internal.storage

import sh.pcx.xinventories.loader.Dependency
import sh.pcx.xinventories.loader.DependencyManager
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * JDBC drivers that servers do not ship (MariaDB's, PostgreSQL's). The jar is downloaded once into
 * the plugin's `libraries` folder by [DependencyManager], which checks its SHA-256 against
 * [Dependency] before it is used, and loaded in a class loader of its own whose parent is the
 * plugin's. One loader per driver for the life of the server, so a reload reuses it.
 */
object JdbcDrivers {

    private val loaders = ConcurrentHashMap<Dependency, ClassLoader>()

    /**
     * The class loader that has [dependency]'s driver classes, downloading the jar if
     * [librariesDir] does not hold a copy with the right checksum.
     *
     * @throws sh.pcx.xinventories.loader.DependencyException when it cannot be downloaded or verified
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
