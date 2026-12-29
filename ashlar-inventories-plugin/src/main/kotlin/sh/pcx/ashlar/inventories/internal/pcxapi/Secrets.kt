package sh.pcx.ashlar.inventories.internal.pcxapi

import java.util.Locale

/**
 * Takes secrets out of a YAML config before it leaves the server in an error report. The PCX
 * service redacts again on arrival, but the plugin is the first line of defence, and the admin
 * sees the stripped text before anything is sent. Line-based and deliberately greedy: a value is
 * replaced by [STRIPPED] when its key names a secret, an address, an account or a link
 * (`password`, `token`, `url`, `host`, `username`, ...), or when the value itself holds a link or
 * an IP address. Comment and blank lines are dropped. Stateless; any thread.
 */
object Secrets {

    /** What a stripped value becomes. */
    const val STRIPPED = "'[stripped]'"

    /** Words in a key that mark its value as private. */
    private val PRIVATE_WORDS = setOf(
        "password", "passwd", "pass", "pwd", "secret", "token", "key", "apikey", "webhook", "url", "uri",
        "username", "user", "login", "host", "hostname", "address", "ip", "credential", "credentials", "auth",
        "dsn", "jdbc", "email", "mail"
    )

    /** Fragments that mark a key as private wherever they appear in it. */
    private val PRIVATE_FRAGMENTS = listOf("password", "secret", "token", "credential", "apikey")
    private val KEY_LINE = Regex("^(\\s*(?:-\\s+)?)([^\\s:#'\"][^:#]*?|'[^']*'|\"[^\"]*\")\\s*:(?:\\s+(.*)|\\s*)$")
    private val LIST_ITEM = Regex("^(\\s*-\\s+)(.+)$")
    private val IPV4 = Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b")
    private val IPV6 = Regex("\\b[0-9a-fA-F]{1,4}(:[0-9a-fA-F]{0,4}){2,7}\\b")

    /** [yaml] with every private value replaced, comments and blank lines removed. */
    fun strip(yaml: String?): String {
        if (yaml.isNullOrEmpty()) return ""
        val out = mutableListOf<String>()
        // Inside a private key's block scalar or list: lines indented deeper than this are dropped.
        var skipDeeperThan = -1
        for (line in yaml.split(Regex("\r?\n"))) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = line.length - line.trimStart().length
            if (skipDeeperThan >= 0) {
                if (indent > skipDeeperThan || (indent == skipDeeperThan && trimmed.startsWith("- "))) continue
                skipDeeperThan = -1
            }
            val key = KEY_LINE.matchEntire(line)
            if (key != null) {
                val prefix = key.groupValues[1]
                val name = key.groupValues[2]
                val value = key.groups[3]?.value?.trim() ?: ""
                val privateKey = isPrivateKey(name)
                if (value.isEmpty() || value.startsWith("#")) {
                    // A section, or a list or block on the following lines.
                    if (privateKey) {
                        out += "$prefix$name: $STRIPPED"
                        skipDeeperThan = indent
                    } else {
                        out += line.trimEnd()
                    }
                    continue
                }
                if (value.startsWith("|") || value.startsWith(">")) {
                    // Block text is never needed to understand an error, and may hold anything.
                    out += "$prefix$name: $STRIPPED"
                    skipDeeperThan = indent
                    continue
                }
                out += if (privateKey || isPrivateValue(value)) "$prefix$name: $STRIPPED" else line.trimEnd()
                continue
            }
            val item = LIST_ITEM.matchEntire(line)
            if (item != null && isPrivateValue(item.groupValues[2])) {
                out += item.groupValues[1] + STRIPPED
                continue
            }
            out += line.trimEnd()
        }
        return out.joinToString("\n") + "\n"
    }

    /** Whether a key's name says its value is private. */
    fun isPrivateKey(key: String): Boolean {
        // camelCase keys split into words too: sslKey is "ssl key".
        val lower = key.replace("'", "").replace("\"", "")
            .replace(Regex("([a-z0-9])([A-Z])"), "$1-$2")
            .lowercase(Locale.ROOT)
        if (PRIVATE_FRAGMENTS.any { lower.contains(it) }) return true
        return lower.split(Regex("[-_.\\s]+")).any { it in PRIVATE_WORDS }
    }

    /** Whether a value holds a link or an address, whatever its key. */
    fun isPrivateValue(value: String): Boolean {
        if (value.contains("://") || value.contains("@")) return true
        if (IPV4.findAll(value).any { !it.value.startsWith("127.") }) return true
        return IPV6.findAll(value).any { match -> match.value.count { it == ':' } >= 2 && match.value != "::1" }
    }
}
