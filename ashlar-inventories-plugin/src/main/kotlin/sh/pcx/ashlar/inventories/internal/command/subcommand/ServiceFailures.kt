package sh.pcx.ashlar.inventories.internal.command.subcommand

import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException

/** Turning a failed request to the PCX service into text for the admin who asked. */
internal object ServiceFailures {

    /** The real cause behind the wrappers a future adds. */
    fun unwrap(error: Throwable): Throwable {
        var cause = error
        while ((cause is CompletionException || cause is ExecutionException) && cause.cause != null) cause = cause.cause!!
        return cause
    }

    /** The failure as one plain line: its message, or its type when it has none. */
    fun describe(error: Throwable): String {
        val cause = unwrap(error)
        return cause.message ?: cause.toString()
    }

    /** [text]'s lines the way Java's `String.lines()` counts them: no trailing empty line. */
    fun lines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val lines = text.split(Regex("\r\n|\r|\n"))
        return if (lines.last().isEmpty()) lines.dropLast(1) else lines
    }
}
