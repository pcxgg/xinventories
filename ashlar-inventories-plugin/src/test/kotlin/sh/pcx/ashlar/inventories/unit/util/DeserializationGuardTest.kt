package sh.pcx.ashlar.inventories.unit.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Every Java-deserialization read in the shipped code goes through
 * [sh.pcx.ashlar.inventories.internal.util.SafeObjectInput].
 *
 * Scans the production sources (main, the Paper source set and the Velocity companion): only
 * SafeObjectInput.kt may construct or name an `ObjectInputStream` (which covers
 * `BukkitObjectInputStream`) or any other Java object decoder, and every file that calls
 * `readObject`/`readUnshared` must obtain its stream from `SafeObjectInput.bukkitInput`. A new reader
 * that opens its own stream fails this test.
 */
@DisplayName("No unfiltered Java deserialization in production code")
class DeserializationGuardTest {

    private val roots = listOf("src/main", "src/paper", "velocity-companion/src/main").map(::File)

    private val sources: List<File> by lazy {
        roots.filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList() }
    }

    private val forbidden = listOf(
        Regex("""\bObjectInputStream\b"""),
        Regex("""\bBukkitObjectInputStream\b"""),
        Regex("""\bXMLDecoder\b"""),
        Regex("""\bObjectInputFilter\.Config\b"""),
    )

    private val reads = Regex("""\.(readObject|readUnshared)\s*\(""")

    @Test
    @DisplayName("the scan sees the production sources")
    fun scanFindsSources() {
        assertTrue(File("src/main/kotlin").isDirectory, "run from the project directory")
        val names = sources.map { it.name }.toSet()
        listOf("SafeObjectInput.kt", "InventorySerializer.kt", "MpdbImportSource.kt", "PwiImportSource.kt")
            .forEach { assertTrue(it in names, "expected $it among the scanned sources") }
    }

    @Test
    @DisplayName("only SafeObjectInput opens an object input stream")
    fun onlySafeObjectInputOpensStreams() {
        val offenders = sources.filter { it.name != "SafeObjectInput.kt" }.flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (forbidden.any { it.containsMatchIn(line) }) "${file.path}:${i + 1}: ${line.trim()}" else null
            }
        }
        assertEquals(emptyList<String>(), offenders, "Java deserialization outside util/SafeObjectInput")
    }

    @Test
    @DisplayName("every readObject call reads from a SafeObjectInput stream")
    fun everyReadIsFiltered() {
        val readers = sources.filter { it.name != "SafeObjectInput.kt" && reads.containsMatchIn(it.readText()) }
        assertTrue(readers.isNotEmpty(), "the known readers are found")
        val unfiltered = readers.filterNot { it.readText().contains("SafeObjectInput.bukkitInput(") }.map { it.path }
        assertEquals(emptyList<String>(), unfiltered, "files calling readObject without SafeObjectInput.bukkitInput")
    }
}
