package sh.pcx.xinventories.loader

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
        "2.3.0",
        "iHWHyRcTJQrVL+FK2RZtBCwzg1BJiQ6UN/NV/8WhlbE="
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
        "1.11.0",
        "9KgBxkfUNRMnzZ4axBE+K+nqN6ZKsKuuJpwlpS4o810="
    ),

    KOTLINX_SERIALIZATION_JSON(
        "org.jetbrains.kotlinx",
        "kotlinx-serialization-json-jvm",
        "1.11.0",
        "VjoltOtckSiunCR589GlxE3NF2ESuRzwNoLpBuulyTU="
    ),

    CAFFEINE(
        "com.github.ben-manes.caffeine",
        "caffeine",
        "3.2.4",
        "nZ0s/Wgf2Sct7T0nyZMNsS+J9zI0WXWqET68Iju/EiQ="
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
        "2.0.16",
        "oSV43eG6AL2bgW04iguHmSjQC6s8g8JA9wE79BlsV5o="
    ),

    JEDIS(
        "redis.clients",
        "jedis",
        "7.5.2",
        "/FoLQ33g4g9JTHfDaBFECZ8hsRq+jX6HNhx26DTwbyQ="
    ),

    COMMONS_POOL2(
        "org.apache.commons",
        "commons-pool2",
        "2.12.0",
        "bTvRjfhBDz4xsDGspYLMEJNCNYpionWevQxM3zDQb4s="
    ),

    GSON(
        "com.google.code.gson",
        "gson",
        "2.12.1",
        "6+4T1ft0d81/HMAQ4MNW34yoBwlxUkjal/eeNcy0++w="
    ),

    // JDBC drivers the server does not ship (it ships MySQL's and SQLite's). Downloaded by
    // JdbcDrivers when storage.type selects the database, not at startup.

    MARIADB_JDBC(
        "org.mariadb.jdbc",
        "mariadb-java-client",
        "3.5.11",
        "QmBBeLnlfsCO4ANQeZYVFvCG5FXQFB8LIsbv8p+y//Q="
    ),

    POSTGRESQL_JDBC(
        "org.postgresql",
        "postgresql",
        "42.7.14",
        "c5FFJzBaQMzlBLDT2QsjyvVlE2kS1geuiufFiVUSMyw="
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
            COMMONS_POOL2,
            GSON
        )

        val ALL_DEPENDENCIES = CORE_DEPENDENCIES + REDIS_DEPENDENCIES

        /** Database drivers, each loaded on its own when its database is used. */
        val JDBC_DRIVERS = listOf(MARIADB_JDBC, POSTGRESQL_JDBC)
    }
}
