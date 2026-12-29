package sh.pcx.ashlar.inventories.unit.loader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.loader.RuntimeDependencies

/**
 * The loader downloads the libraries xInventories runs with (build.gradle runtimeDeps) into a
 * class loader of their own, where nothing else is: every library they need at runtime must be
 * downloaded too. Jedis 8 needs redis-authx-core, which was missing, so network sync failed to
 * start on every real server with NoClassDefFoundError: redis/clients/authentication/core/Token
 * (found by the e2e proxy environment, Paper and Folia 26.3). build.gradle resolves the libraries
 * with their dependencies (loaderLibraries) and passes the modules in.
 */
class LoaderDependenciesTest {

    /** Needed at compile time only, or never by what xInventories calls; each with its reason. */
    private val notNeeded = mapOf(
        "org.jetbrains:annotations" to "annotations: compile-time only",
        "org.jspecify:jspecify" to "annotations: compile-time only (Caffeine)",
        "com.google.errorprone:error_prone_annotations" to "annotations: compile-time only (Caffeine)",
        "org.json:json" to "only Jedis's RedisJSON commands use it; xInventories uses JedisPool, Jedis and JedisPubSub",
    )

    @Test
    fun `every library the downloaded libraries need at runtime is downloaded`() {
        val resolved = System.getProperty("loaderLibraries.modules").split(',').filter { it.isNotBlank() }
        assertTrue(resolved.any { it.startsWith("redis.clients:jedis:") } && resolved.any { it.startsWith("redis.clients.authentication:") },
            "build.gradle passed the resolved libraries in: $resolved")
        val downloaded = RuntimeDependencies.DEPENDENCIES.associate { "${it[0]}:${it[1]}" to it[2] }
        val missing = resolved.filter { module ->
            val (group, name, _) = module.split(':')
            "$group:$name" !in downloaded && "$group:$name" !in notNeeded
        }
        assertEquals(emptyList<String>(), missing, "libraries the loader does not download")
        val olderThanAsked = resolved.filter { module ->
            val (group, name, version) = module.split(':')
            val ours = downloaded["$group:$name"]
            ours != null && ours != version && name == "redis-authx-core"
        }
        assertEquals(emptyList<String>(), olderThanAsked, "redis-authx-core must be the version Jedis asks for")
    }
}
