package sh.pcx.ashlar.inventories.unit.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.io.File
import java.io.InputStream

/**
 * Fails when compiled main code calls `getOfflinePlayer(String)` on Bukkit or Server. That call
 * blocks on a web request for a name the server does not know and invents a UUID when it fails;
 * look players up with `PlayerLookup` instead.
 *
 * Reads the constant pools of the classes in the main output (system property set by the test
 * task), so comments and the by-UUID overload do not count.
 */
@DisplayName("No by-name getOfflinePlayer in main code")
class NoNameLookupTest {

    @Test
    fun `main classes never call getOfflinePlayer(String)`() {
        val mainPath = System.getProperty("apiCheck.mainClasses")
        assumeTrue(mainPath != null, "run through Gradle's test task")

        val classes = mainPath!!.split(File.pathSeparator).map(::File).filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "class" }.toList() }
        assertTrue(classes.size > 100, "main classes not found in $mainPath")

        val offenders = classes.mapNotNull { file ->
            val refs = file.inputStream().use { methodRefs(it) }
            val bad = refs.filter { it in FORBIDDEN }
            if (bad.isEmpty()) null else "${file.name}: ${bad.joinToString()}"
        }
        assertEquals(emptyList<String>(), offenders, "use PlayerLookup instead of getOfflinePlayer(String)")
    }

    @Test
    fun `the check recognises the call`() {
        val refs = Offender::class.java.getResourceAsStream("NoNameLookupTest\$Offender.class")!!.use { methodRefs(it) }
        assertTrue(refs.any { it in FORBIDDEN }, refs.toString())
    }

    /** Compiled only so [`the check recognises the call`] has a class that makes the call. */
    @Suppress("unused", "DEPRECATION")
    private class Offender {
        fun lookup(name: String) = org.bukkit.Bukkit.getOfflinePlayer(name)
    }

    private companion object {
        val FORBIDDEN = setOf(
            "org/bukkit/Bukkit.getOfflinePlayer(Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;",
            "org/bukkit/Server.getOfflinePlayer(Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;"
        )

        /** Every method reference in a class file, as owner.name+descriptor. */
        fun methodRefs(input: InputStream): Set<String> {
            val data = DataInputStream(input.buffered())
            if (data.readInt() != 0xCAFEBABE.toInt()) return emptySet()
            data.readUnsignedShort()
            data.readUnsignedShort()
            val count = data.readUnsignedShort()
            val utf8 = arrayOfNulls<String>(count)
            val classNameIndex = IntArray(count)
            val nameAndType = arrayOfNulls<IntArray>(count)
            val methodRefs = ArrayList<IntArray>()
            var i = 1
            while (i < count) {
                when (data.readUnsignedByte()) {
                    1 -> utf8[i] = data.readUTF()
                    7 -> classNameIndex[i] = data.readUnsignedShort()
                    8, 16, 19, 20 -> data.readUnsignedShort()
                    3, 4 -> data.readInt()
                    5, 6 -> { data.readLong(); i++ }
                    9 -> { data.readUnsignedShort(); data.readUnsignedShort() }
                    10, 11 -> methodRefs += intArrayOf(data.readUnsignedShort(), data.readUnsignedShort())
                    12 -> nameAndType[i] = intArrayOf(data.readUnsignedShort(), data.readUnsignedShort())
                    15 -> { data.readUnsignedByte(); data.readUnsignedShort() }
                    17, 18 -> { data.readUnsignedShort(); data.readUnsignedShort() }
                    else -> return emptySet()
                }
                i++
            }
            return methodRefs.mapNotNull { (cls, nat) ->
                val owner = utf8[classNameIndex[cls]] ?: return@mapNotNull null
                val (name, desc) = nameAndType[nat] ?: return@mapNotNull null
                "$owner.${utf8[name]}${utf8[desc]}"
            }.toSet()
        }
    }
}
