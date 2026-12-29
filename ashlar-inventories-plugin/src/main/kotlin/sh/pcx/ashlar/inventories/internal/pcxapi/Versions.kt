package sh.pcx.ashlar.inventories.internal.pcxapi

/**
 * Version comparison and the two version patterns the PCX service sends: unsafe-version ranges
 * (`>=1.1.0 <1.1.3`) and Minecraft compatibility keys (`26.3`, `1.20.5-1.21.11`). Stateless; any
 * thread.
 */
object Versions {

    private val COMPARATOR = Regex("(>=|<=|>|<|=)?(\\S+)")
    private val NUMERIC = Regex("[0-9]+(\\.[0-9]+)*")

    /**
     * Compares dotted versions: numeric parts as numbers, a missing part as zero, anything else as
     * text. A version with a suffix (`1.1.0-beta`) sorts before the plain one; null sorts first.
     */
    fun compare(a: String?, b: String?): Int {
        if (a == b) return 0
        if (a == null) return -1
        if (b == null) return 1
        val aRelease = a.trim().split("-", limit = 2)
        val bRelease = b.trim().split("-", limit = 2)
        val ap = aRelease[0].split(".").dropLastWhile { it.isEmpty() }
        val bp = bRelease[0].split(".").dropLastWhile { it.isEmpty() }
        for (i in 0 until maxOf(ap.size, bp.size)) {
            val ai = ap.getOrElse(i) { "0" }
            val bi = bp.getOrElse(i) { "0" }
            val an = ai.toLongOrNull()
            val bn = bi.toLongOrNull()
            val cmp = if (an != null && bn != null) an.compareTo(bn) else ai.compareTo(bi)
            if (cmp != 0) return cmp
        }
        val aPre = aRelease.size > 1
        val bPre = bRelease.size > 1
        if (aPre != bPre) return if (aPre) -1 else 1
        return if (aPre) aRelease[1].compareTo(bRelease[1]) else 0
    }

    /**
     * Whether [version] is inside [range]: space-separated comparators (`>=a`, `<=a`, `>a`, `<a`,
     * `=a` or a bare `a`), all of which must hold. A blank or unreadable range matches nothing.
     */
    fun inRange(version: String?, range: String?): Boolean {
        if (version == null || range.isNullOrBlank()) return false
        for (part in range.trim().split(Regex("\\s+"))) {
            val match = COMPARATOR.matchEntire(part) ?: return false
            val cmp = compare(version, match.groupValues[2])
            val holds = when (match.groupValues[1].ifEmpty { "=" }) {
                ">=" -> cmp >= 0
                "<=" -> cmp <= 0
                ">" -> cmp > 0
                "<" -> cmp < 0
                else -> cmp == 0
            }
            if (!holds) return false
        }
        return true
    }

    /**
     * Whether the running Minecraft version is covered by a compatibility key: an inclusive range
     * `1.20.5-1.21.11`, or one version, which also covers its patch releases (`26.3` covers `26.3`
     * and `26.3.1`).
     */
    fun minecraftMatches(minecraft: String?, key: String?): Boolean {
        if (minecraft == null || key.isNullOrBlank()) return false
        val k = key.trim()
        val dash = k.indexOf('-')
        if (dash > 0) {
            val low = k.substring(0, dash)
            val high = k.substring(dash + 1)
            if (NUMERIC.matches(low) && NUMERIC.matches(high)) {
                return compare(minecraft, low) >= 0 && compare(minecraft, high) <= 0
            }
        }
        return compare(minecraft, k) == 0 || minecraft.startsWith("$k.")
    }

    /** [bukkitVersion] without the `-R0.1-SNAPSHOT` style suffix Bukkit adds: `26.3`. */
    fun minecraftOf(bukkitVersion: String?): String {
        if (bukkitVersion == null) return ""
        // The leading run of numbers: Paper 26.x answers "26.3.build.273-stable".
        Regex("^\\d+(?:\\.\\d+)*").find(bukkitVersion)?.let { return it.value }
        val dash = bukkitVersion.indexOf('-')
        return if (dash < 0) bukkitVersion else bukkitVersion.substring(0, dash)
    }
}
