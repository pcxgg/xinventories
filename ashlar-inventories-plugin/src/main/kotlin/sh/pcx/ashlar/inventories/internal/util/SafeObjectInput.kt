package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.util.io.BukkitObjectInputStream
import java.io.InputStream
import java.io.ObjectInputFilter

/**
 * Java deserialization restricted to what a Bukkit item stream holds.
 *
 * Bukkit's object streams (the plugin's own `bukkit` item format, MySQLPlayerDataBridge data read
 * without MPDB) are Java serialization, which can instantiate any serializable class on the
 * classpath. Stored data and other plugins' databases are not trusted input, so every such read
 * goes through [bukkitInput], which installs [FILTER]:
 *
 * - allowed: `org.bukkit.**` (ItemStack's `Wrapper` and Bukkit's serializable types), the Guava
 *   immutable collections Bukkit's configuration serialization writes the wrapped maps with, the
 *   value types configuration serialization produces (`java.lang` boxes and `String`, the common
 *   `java.util` lists, sets and maps, `UUID`), and arrays of those or of primitives;
 * - rejected: every other class, nesting deeper than [MAX_DEPTH], arrays longer than
 *   [MAX_ARRAY_LENGTH], more than [MAX_REFERENCES] objects or [MAX_STREAM_BYTES] bytes.
 *
 * A rejected class fails that `readObject` with an `InvalidClassException` (naming the class), which
 * the readers log and treat as an unreadable item.
 */
object SafeObjectInput {

    const val MAX_DEPTH = 100L
    const val MAX_ARRAY_LENGTH = 100_000L
    const val MAX_REFERENCES = 1_000_000L
    const val MAX_STREAM_BYTES = 64L * 1024 * 1024

    private val JAVA_LANG = setOf(
        "java.lang.String", "java.lang.Number", "java.lang.Boolean", "java.lang.Character",
        "java.lang.Byte", "java.lang.Short", "java.lang.Integer", "java.lang.Long",
        "java.lang.Float", "java.lang.Double", "java.lang.Enum", "java.lang.Object"
    )

    private val JAVA_UTIL = setOf(
        "java.util.ArrayList", "java.util.LinkedList", "java.util.Arrays\$ArrayList",
        "java.util.HashMap", "java.util.LinkedHashMap", "java.util.TreeMap",
        "java.util.HashSet", "java.util.LinkedHashSet", "java.util.TreeSet",
        "java.util.UUID", "java.util.CollSer", "java.util.Map\$Entry"
    )

    // java.util.Collections wrappers: unmodifiable, empty and singleton lists, sets and maps.
    private val COLLECTIONS_PREFIXES = listOf(
        "java.util.Collections\$Unmodifiable", "java.util.Collections\$Empty", "java.util.Collections\$Singleton",
        "java.util.ImmutableCollections\$"
    )

    // The serialized forms Guava's immutable collections write themselves as.
    private val GUAVA_PREFIXES = listOf(
        "Immutable", "RegularImmutable", "SingletonImmutable", "EmptyImmutable", "JdkBackedImmutable"
    ).map { "com.google.common.collect.$it" }

    /** True when a class of this name may be deserialized from a Bukkit item stream. */
    fun isAllowed(className: String): Boolean =
        className.startsWith("org.bukkit.") ||
            className in JAVA_LANG ||
            className in JAVA_UTIL ||
            COLLECTIONS_PREFIXES.any { className.startsWith(it) } ||
            (GUAVA_PREFIXES.any { className.startsWith(it) } && className.lastIndexOf('.') == "com.google.common.collect".length) ||
            extraAllowedPrefixes.any { className.startsWith(it) }

    /**
     * Further allowed class name prefixes. Empty on a server; the unit tests add MockBukkit's item
     * classes, which (unlike the server's) Java-serialize themselves instead of going through
     * Bukkit's configuration serialization.
     */
    internal val extraAllowedPrefixes: MutableSet<String> = java.util.concurrent.CopyOnWriteArraySet()

    val FILTER: ObjectInputFilter = ObjectInputFilter { info ->
        when {
            info.depth() > MAX_DEPTH -> ObjectInputFilter.Status.REJECTED
            info.arrayLength() > MAX_ARRAY_LENGTH -> ObjectInputFilter.Status.REJECTED
            info.references() > MAX_REFERENCES -> ObjectInputFilter.Status.REJECTED
            info.streamBytes() > MAX_STREAM_BYTES -> ObjectInputFilter.Status.REJECTED
            else -> {
                var type = info.serialClass()
                while (type != null && type.isArray) type = type.componentType
                when {
                    type == null -> ObjectInputFilter.Status.UNDECIDED // a limits-only check, passed above
                    type.isPrimitive || isAllowed(type.name) -> ObjectInputFilter.Status.ALLOWED
                    else -> ObjectInputFilter.Status.REJECTED
                }
            }
        }
    }

    /** A [BukkitObjectInputStream] over [input] with [FILTER] installed. */
    @Suppress("DEPRECATION") // BukkitObjectInputStream: the only stream format Spigot has
    fun bukkitInput(input: InputStream): BukkitObjectInputStream =
        BukkitObjectInputStream(input).also { it.setObjectInputFilter(FILTER) }
}
