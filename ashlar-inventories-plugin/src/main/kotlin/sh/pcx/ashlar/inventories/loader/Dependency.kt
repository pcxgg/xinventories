package sh.pcx.ashlar.inventories.loader

/**
 * Defines all runtime dependencies required by xInventories.
 *
 * IMPORTANT: Keep these versions in sync with build.gradle runtimeDeps (and jdbcDriverJars)!
 * The Java loader (XInventoriesLoader.java) uses RuntimeDependencies.java, which is generated
 * from build.gradle; this enum is used by [DependencyManager] (JDBC drivers) and by tests.
 * DependencyListTest fails when [ALL_DEPENDENCIES] and runtimeDeps differ.
 *
 * @property groupId Maven group ID
 * @property artifactId Maven artifact ID
 * @property version Artifact version
 * @property sha256 Base64-encoded SHA-256 checksum for verification
 */
enum class Dependency(
    val groupId: String,
    val artifactId: String,
    val version: String,
    val sha256: String
) {
    // Keep versions in sync with build.gradle ext.runtimeDeps!

    KOTLIN_STDLIB(
        "org.jetbrains.kotlin",
        "kotlin-stdlib",
        "2.5.0",
        "YWPN1+Y10Bv58DKfm05/Z7tGRUSXwjXoLRKf7kcBg6c="
    ),

    KOTLINX_COROUTINES_CORE(
        "org.jetbrains.kotlinx",
        "kotlinx-coroutines-core-jvm",
        "1.11.0",
        "0ddaoB3/u00cUg5n5MTn9fYXRxjny0YyQSUD8vDmBPo="
    ),

    KOTLINX_SERIALIZATION_CORE(
        "org.jetbrains.kotlinx",
        "kotlinx-serialization-core-jvm",
        "1.13.0",
        "2y65j1haQIlwznJq+d+6zL3+XfSYzNnbqZGNIIl0MC0="
    ),

    KOTLINX_SERIALIZATION_JSON(
        "org.jetbrains.kotlinx",
        "kotlinx-serialization-json-jvm",
        "1.13.0",
        "OJsN2bS5UtuInBYKJHixy+VGgIBPUxV1YQg4nb6d8lE="
    ),

    CAFFEINE(
        "com.github.ben-manes.caffeine",
        "caffeine",
        "3.3.1",
        "H5FtBSo/jAwQlR80PwQ/F2/y08L544DhXwvmc8XmfEg="
    ),

    HIKARICP(
        "com.zaxxer",
        "HikariCP",
        "7.1.0",
        "K+RcZBuEHoHfhykuGB8sIDUAxfDpoWdvE1knOH889As="
    ),

    SLF4J_API(
        "org.slf4j",
        "slf4j-api",
        "2.0.20",
        "fhRGSZs1lnXYqr5q8t6GuF5yrooqkywLQNDlulcJdDk="
    ),

    JEDIS(
        "redis.clients",
        "jedis",
        "8.1.0",
        "HTS2lKJIHK+Rh8sJY1tcY58COJPuZvyoY4FVo3MgUZY="
    ),

    // Jedis 5 and later need it at runtime (JedisPubSub's base class refers to its Token).
    REDIS_AUTHX_CORE(
        "redis.clients.authentication",
        "redis-authx-core",
        "0.2.0",
        "Z4dc/rn/noMlBFuayB1wnrYme0dcuCc/25E5VjRYBW0="
    ),

    COMMONS_POOL2(
        "org.apache.commons",
        "commons-pool2",
        "2.13.1",
        "93pQYNaTapFEAjWEIy+d4/Ikjxq/4Vbp0xeV8YdwZ08="
    ),

    GSON(
        "com.google.code.gson",
        "gson",
        "2.15.0",
        "ltPdhD3CkR3gHNq81QBky56GA1MQKgp4yW/YM9OW/H0="
    ),

    // JDBC drivers the server does not ship (it ships MySQL's and SQLite's). Downloaded by
    // JdbcDrivers when storage.type selects the database, not at startup.

    MARIADB_JDBC(
        "org.mariadb.jdbc",
        "mariadb-java-client",
        "4.0.0",
        "uxIR2sWe9MVLeorUdVqRPTbS6Bs0yh1Muf+p1WM98B8="
    ),

    POSTGRESQL_JDBC(
        "org.postgresql",
        "postgresql",
        "42.7.15",
        "l3b8pi38hPMS1cGv+Xkfbzz1bVGKjspKOo3KepXviIE="
    );

    val mavenPath: String
        get() = "${groupId.replace('.', '/')}/$artifactId/$version/$artifactId-$version.jar"

    val fileName: String
        get() = "$artifactId-$version.jar"

    val mavenCentralUrl: String
        get() = "https://repo1.maven.org/maven2/$mavenPath"

    companion object {
        val CORE_DEPENDENCIES = listOf(
            KOTLIN_STDLIB,
            KOTLINX_COROUTINES_CORE,
            KOTLINX_SERIALIZATION_CORE,
            KOTLINX_SERIALIZATION_JSON,
            CAFFEINE,
            HIKARICP,
            SLF4J_API
        )

        val REDIS_DEPENDENCIES = listOf(
            JEDIS,
            REDIS_AUTHX_CORE,
            COMMONS_POOL2,
            GSON
        )

        val ALL_DEPENDENCIES = CORE_DEPENDENCIES + REDIS_DEPENDENCIES

        /** Database drivers, each loaded on its own when its database is used. */
        val JDBC_DRIVERS = listOf(MARIADB_JDBC, POSTGRESQL_JDBC)
    }
}
