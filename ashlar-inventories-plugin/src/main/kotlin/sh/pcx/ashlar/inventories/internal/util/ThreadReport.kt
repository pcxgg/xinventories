package sh.pcx.ashlar.inventories.internal.util

/**
 * Where threads stand, for a shutdown that waited too long: the stacks of the server's main thread
 * and of every thread running the plugin's code, so a hang in the log shows what blocks it.
 */
object ThreadReport {

    private const val PLUGIN_PACKAGE = "sh.pcx.ashlar.inventories."
    private const val MAX_FRAMES = 40

    /** The main thread and every thread with one of the plugin's frames on its stack. */
    fun ofPlugin(): String = render(
        Thread.getAllStackTraces().filter { (thread, stack) ->
            thread.name == "Server thread" || stack.any { it.className.startsWith(PLUGIN_PACKAGE) }
        }
    )

    internal fun render(stacks: Map<Thread, Array<StackTraceElement>>): String {
        if (stacks.isEmpty()) return "  (no thread runs the plugin's code: what is in flight is suspended, waiting for a task)"
        return stacks.entries.sortedBy { it.key.name }.joinToString("\n") { (thread, stack) ->
            buildString {
                append("  \"").append(thread.name).append("\" ").append(thread.state)
                stack.take(MAX_FRAMES).forEach { append("\n      ").append(it) }
                if (stack.size > MAX_FRAMES) append("\n      ... ").append(stack.size - MAX_FRAMES).append(" more")
            }
        }
    }
}
