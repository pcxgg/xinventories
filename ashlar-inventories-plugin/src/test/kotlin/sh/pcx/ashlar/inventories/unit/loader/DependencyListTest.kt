package sh.pcx.ashlar.inventories.unit.loader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.loader.Dependency
import sh.pcx.ashlar.inventories.loader.RuntimeDependencies

/**
 * The Kotlin [Dependency] list must say what build.gradle says: RuntimeDependencies is generated
 * from build.gradle's runtimeDeps at build time, so any drift in a version or checksum fails here.
 */
class DependencyListTest {

    private fun Dependency.row() = listOf(groupId, artifactId, version, sha256)

    @Test
    fun `Dependency enum matches build gradle runtimeDeps`() {
        val gradle = RuntimeDependencies.DEPENDENCIES.map { it.toList() }.sortedBy { it[0] + ":" + it[1] }
        val kotlin = Dependency.ALL_DEPENDENCIES.map { it.row() }.sortedBy { it[0] + ":" + it[1] }
        assertEquals(gradle, kotlin)
    }
}
