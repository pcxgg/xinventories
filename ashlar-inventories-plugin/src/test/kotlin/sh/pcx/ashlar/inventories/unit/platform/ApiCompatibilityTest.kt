package sh.pcx.ashlar.inventories.unit.platform

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Checks the compiled main classes (the code every server runs) against the APIs of the servers
 * the jar claims to support: every method and field they use on Bukkit, Adventure or BungeeCord
 * chat types must exist there, called the right way (a type that is an interface on one version
 * and a class or enum on another needs an interface call on one and a class call on the other;
 * see ApiShapeCompat).
 *
 * The API jars come from the apiCheck* configurations in build.gradle (system properties set by
 * the test task). The Paper-only source set is not checked: it is only loaded on Paper.
 */
@DisplayName("API compatibility of the main classes")
class ApiCompatibilityTest {

    @Test
    fun `runs on the oldest supported Spigot (1_20_6)`() =
        check("apiCheck.spigotOldest", listOf("org/bukkit/", "net/kyori/", "net/md_5/"))

    @Test
    fun `runs on the oldest supported Paper (1_20_6, Adventure 4_17)`() =
        check("apiCheck.paperOldest", listOf("org/bukkit/", "net/kyori/"))

    @Test
    fun `runs on the newest Paper (26_3)`() = check("apiCheck.paperNewest", listOf("org/bukkit/"))

    @Test
    fun `the Adventure checked against is the Adventure the loader downloads on Spigot`() {
        val apiPath = System.getProperty("apiCheck.spigotOldest")
        assumeTrue(apiPath != null, "run through Gradle's test task")
        val checked = apiPath!!.split(File.pathSeparator).map { File(it).name }.filter { it.startsWith("adventure") || it.startsWith("examination") }
        val downloaded = sh.pcx.ashlar.inventories.loader.RuntimeDependencies.ADVENTURE.map { "${it[1]}-${it[2]}.jar" }
        assertEquals(downloaded.sorted(), checked.sorted())
    }

    @Test
    fun `the Adventure the loader downloads on Spigot has the checksums of the jars checked against`() {
        val apiPath = System.getProperty("apiCheck.spigotOldest")
        assumeTrue(apiPath != null, "run through Gradle's test task")
        val jars = apiPath!!.split(File.pathSeparator).map(::File).associateBy { it.name }
        sh.pcx.ashlar.inventories.loader.RuntimeDependencies.ADVENTURE.forEach { (_, artifact, version, sha256) ->
            val jar = jars["$artifact-$version.jar"]
            assertTrue(jar != null, "$artifact-$version.jar is not in apiCheck.spigotOldest")
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(jar!!.readBytes())
            assertEquals(java.util.Base64.getEncoder().encodeToString(digest), sha256, "checksum of $artifact $version")
        }
    }

    @Test
    fun `the oldest Paper is checked against the Adventure 4_17_0 it ships`() {
        val apiPath = System.getProperty("apiCheck.paperOldest")
        assumeTrue(apiPath != null, "run through Gradle's test task")
        val adventure = apiPath!!.split(File.pathSeparator).map { File(it).name }.filter { it.startsWith("adventure") }
        assertTrue(adventure.isNotEmpty(), "no Adventure jars in apiCheck.paperOldest")
        adventure.forEach { assertTrue(it.endsWith("-4.17.0.jar"), "$it is not Adventure 4.17.0") }
    }

    private fun check(property: String, owners: List<String>) {
        val apiPath = System.getProperty(property)
        val mainPath = System.getProperty("apiCheck.mainClasses")
        assumeTrue(apiPath != null && mainPath != null, "run through Gradle's test task")

        val api = HashMap<String, ClassInfo>()
        apiPath!!.split(File.pathSeparator).filter { it.endsWith(".jar") }.forEach { jar ->
            ZipFile(jar).use { zip ->
                zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
                    zip.getInputStream(entry).use { parse(it) }?.let { api[it.name] = it }
                }
            }
        }

        val problems = sortedSetOf<String>()
        mainPath!!.split(File.pathSeparator).map(::File).filter { it.isDirectory }.forEach { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "class" }.forEach { file ->
                val cls = file.inputStream().use { parse(it) } ?: return@forEach
                for (ref in cls.refs) {
                    if (owners.none { ref.owner.startsWith(it) }) continue
                    val owner = api[ref.owner]
                    if (owner == null) {
                        problems += "${cls.name}: ${ref.owner} does not exist"
                        continue
                    }
                    if (ref.kind != Ref.Kind.FIELD && owner.isInterface != (ref.kind == Ref.Kind.INTERFACE_METHOD)) {
                        problems += "${cls.name}: ${ref.owner}.${ref.name} is called as " +
                            (if (owner.isInterface) "a class" else "an interface") + " method"
                    }
                    if (find(api, ref.owner, ref.name, ref.descriptor) == false &&
                        (ref.name to ref.descriptor) !in OBJECT_METHODS
                    ) {
                        problems += "${cls.name}: ${ref.owner}.${ref.name}${ref.descriptor} does not exist"
                    }
                }
            }
        }
        assertTrue(problems.isEmpty(), "Against $property:\n" + problems.joinToString("\n"))
    }

    /** True if found, false if not, null if the hierarchy leaves the API jars (JDK types). */
    private fun find(api: Map<String, ClassInfo>, owner: String, name: String, descriptor: String): Boolean? {
        val cls = api[owner] ?: return null
        if ((name to descriptor) in cls.members) return true
        var unknown = false
        for (parent in listOfNotNull(cls.superName) + cls.interfaces) {
            when (find(api, parent, name, descriptor)) {
                true -> return true
                null -> unknown = true
                false -> {}
            }
        }
        return if (unknown) null else false
    }

    private class Ref(val kind: Kind, val owner: String, val name: String, val descriptor: String) {
        enum class Kind { FIELD, METHOD, INTERFACE_METHOD }
    }

    private class ClassInfo(
        val name: String,
        val superName: String?,
        val interfaces: List<String>,
        val isInterface: Boolean,
        val members: Set<Pair<String, String>>,
        val refs: List<Ref>
    )

    /** Reads just what the check needs from a class file: header, members, member references. */
    private fun parse(input: InputStream): ClassInfo? {
        val data = DataInputStream(input.buffered())
        if (data.readInt() != MAGIC) return null
        data.readUnsignedShort()
        data.readUnsignedShort()
        val count = data.readUnsignedShort()
        val utf8 = arrayOfNulls<String>(count)
        val classIndex = IntArray(count)
        val refs = ArrayList<IntArray>()
        val nameAndType = HashMap<Int, IntArray>()
        var i = 1
        while (i < count) {
            when (val tag = data.readUnsignedByte()) {
                1 -> utf8[i] = data.readUTF()
                3, 4 -> data.readInt()
                5, 6 -> { data.readLong(); i++ }
                7 -> classIndex[i] = data.readUnsignedShort()
                8, 16, 19, 20 -> data.readUnsignedShort()
                9, 10, 11 -> refs += intArrayOf(tag, data.readUnsignedShort(), data.readUnsignedShort())
                12 -> nameAndType[i] = intArrayOf(data.readUnsignedShort(), data.readUnsignedShort())
                15 -> { data.readUnsignedByte(); data.readUnsignedShort() }
                17, 18 -> data.readInt()
                else -> error("constant pool tag $tag")
            }
            i++
        }
        fun className(index: Int) = utf8[classIndex[index]]!!
        val access = data.readUnsignedShort()
        val name = className(data.readUnsignedShort())
        val superIndex = data.readUnsignedShort()
        val interfaces = List(data.readUnsignedShort()) { className(data.readUnsignedShort()) }
        val members = HashSet<Pair<String, String>>()
        repeat(2) {
            repeat(data.readUnsignedShort()) {
                data.readUnsignedShort()
                members += utf8[data.readUnsignedShort()]!! to utf8[data.readUnsignedShort()]!!
                repeat(data.readUnsignedShort()) {
                    data.readUnsignedShort()
                    data.skipNBytes(data.readInt().toLong())
                }
            }
        }
        val resolved = refs.map { (tag, owner, nat) ->
            val (n, d) = nameAndType.getValue(nat)
            val kind = when (tag) {
                9 -> Ref.Kind.FIELD
                10 -> Ref.Kind.METHOD
                else -> Ref.Kind.INTERFACE_METHOD
            }
            Ref(kind, className(owner), utf8[n]!!, utf8[d]!!)
        }
        return ClassInfo(
            name, if (superIndex == 0) null else className(superIndex), interfaces,
            access and ACC_INTERFACE != 0, members, resolved
        )
    }

    private companion object {
        const val MAGIC = 0xCAFEBABE.toInt()
        const val ACC_INTERFACE = 0x200
        val OBJECT_METHODS = setOf(
            "hashCode" to "()I", "equals" to "(Ljava/lang/Object;)Z", "toString" to "()Ljava/lang/String;"
        )
    }
}
