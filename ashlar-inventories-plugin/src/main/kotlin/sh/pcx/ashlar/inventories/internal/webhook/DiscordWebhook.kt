package sh.pcx.ashlar.inventories.internal.webhook

import sh.pcx.ashlar.inventories.internal.config.WebhookConfig
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/**
 * Posts messages to a Discord webhook. Everything happens on one daemon thread of its own:
 * [send] only queues, so a slow, failing or rate-limited Discord never holds up the game or
 * storage. At most `max-per-minute` messages go out in any minute; more are dropped, and the next
 * message that goes out says how many. A failure is logged once and the message dropped; the only
 * retry is one wait on Discord's own rate limit.
 *
 * Placeholder values are escaped for Discord markdown and messages are posted with mentions
 * switched off, so a player name can neither format a message nor ping anyone.
 *
 * @param transport sends one JSON body to a URL and returns the HTTP status and body; replaced
 *   in tests
 * @param clock milliseconds, for the per-minute limit; replaced in tests
 */
class DiscordWebhook(
    private val transport: Transport = HttpTransport(),
    private val clock: () -> Long = System::currentTimeMillis
) : AutoCloseable {

    /** One HTTP POST: (url, json) -> (status, response body). On the webhook thread. */
    fun interface Transport {
        @Throws(IOException::class, InterruptedException::class)
        fun post(url: String, json: String): Pair<Int, String>
    }

    private val executor = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(QUEUE_SIZE),
        { runnable -> Thread(runnable, "xInventories-webhook").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    // Send times within the last minute, and messages dropped by the limit since the last send.
    private val recentSends = ArrayDeque<Long>()
    private var dropped = 0

    @Volatile
    private var lastLoggedFailure: String? = null

    /**
     * Queues one embed built from [template] and [values]. Any thread; never blocks, never throws.
     * False when nothing was queued (webhooks off, over the limit, queue full).
     */
    fun send(config: WebhookConfig, kind: String, template: WebhookConfig.Template, values: Map<String, String>): Boolean {
        if (!config.active) return false
        val droppedBefore = synchronized(recentSends) {
            val now = clock()
            while (recentSends.isNotEmpty() && now - recentSends.peekFirst() >= MINUTE_MS) recentSends.pollFirst()
            if (recentSends.size >= config.maxPerMinute) {
                dropped++
                Logging.debug { "Dropped the $kind webhook: ${config.maxPerMinute} messages were sent in the last minute" }
                return false
            }
            recentSends.addLast(now)
            dropped.also { dropped = 0 }
        }
        val body = body(config, template, values, droppedBefore)
        return try {
            executor.execute { post(config.url, body, kind) }
            true
        } catch (e: RejectedExecutionException) {
            Logging.debug {
                "Dropped the $kind webhook: " + if (executor.isShutdown) "shutting down" else "$QUEUE_SIZE messages are already waiting"
            }
            false
        }
    }

    /** On the webhook thread. */
    private fun post(url: String, body: String, kind: String) {
        try {
            var (status, response) = transport.post(url, body)
            if (status == HTTP_TOO_MANY_REQUESTS) {
                val wait = retryAfterMs(response)
                if (wait <= MAX_RATE_LIMIT_WAIT_MS) {
                    Thread.sleep(wait)
                    val retry = transport.post(url, body)
                    status = retry.first
                }
            }
            if (status / 100 != 2) {
                failed("Discord answered the $kind webhook with HTTP $status; check webhooks.url in config.yml")
                return
            }
            lastLoggedFailure = null
            Logging.debug { "Sent the $kind webhook" }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: IOException) {
            failed("Could not send the $kind webhook (the message is dropped): $e")
        } catch (e: RuntimeException) {
            failed("Could not send the $kind webhook (the message is dropped): $e")
        }
    }

    /** Warns once per distinct problem; repeats go to debug. */
    private fun failed(message: String) {
        if (message == lastLoggedFailure) {
            Logging.debug { message }
            return
        }
        lastLoggedFailure = message
        Logging.warning(message)
    }

    /** Sends what is queued for up to [waitMs], then drops the rest. */
    fun close(waitMs: Long) {
        executor.shutdown()
        try {
            if (!executor.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) executor.shutdownNow()
        } catch (e: InterruptedException) {
            executor.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }

    override fun close() = close(CLOSE_WAIT_MS)

    /** The JDK's HTTP client; no redirects, short timeouts. */
    class HttpTransport : Transport {
        private val http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()

        override fun post(url: String, json: String): Pair<Int, String> {
            val request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("User-Agent", "xInventories-Webhook")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            return response.statusCode() to (response.body() ?: "")
        }
    }

    companion object {
        /** Messages waiting to be sent; more are dropped. */
        const val QUEUE_SIZE = 100
        private const val MINUTE_MS = 60_000L
        private const val TITLE_LIMIT = 256
        private const val DESCRIPTION_LIMIT = 4096
        private const val USERNAME_LIMIT = 80
        private const val MAX_RATE_LIMIT_WAIT_MS = 10_000L
        private const val CLOSE_WAIT_MS = 2_000L
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val PLACEHOLDER = Regex("\\{([a-z_]+)}")
        private val RETRY_AFTER = Regex("\"retry_after\"\\s*:\\s*([0-9.]+)")
        private const val MARKDOWN = "\\*_~`|>[]()#-<@:"

        /** The JSON Discord expects. */
        fun body(config: WebhookConfig, template: WebhookConfig.Template, values: Map<String, String>, dropped: Int = 0): String {
            val json = StringBuilder(256).append('{')
            if (config.username.isNotBlank()) json.append("\"username\":").append(quote(limit(config.username, USERNAME_LIMIT))).append(',')
            if (config.avatarUrl.isNotBlank()) json.append("\"avatar_url\":").append(quote(config.avatarUrl)).append(',')
            json.append("\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{")
                .append("\"title\":").append(quote(limit(fill(template.title, values), TITLE_LIMIT)))
                .append(",\"description\":").append(quote(limit(fill(template.description, values), DESCRIPTION_LIMIT)))
                .append(",\"color\":").append(template.color)
            if (dropped > 0) {
                json.append(",\"footer\":{\"text\":")
                    .append(quote("$dropped earlier message(s) were not sent (webhooks.max-per-minute)")).append('}')
            }
            return json.append("}]}").toString()
        }

        /** Replaces `{name}` with the escaped value; unknown placeholders stay as written. */
        fun fill(template: String, values: Map<String, String>): String =
            PLACEHOLDER.replace(template) { match ->
                values[match.groupValues[1]]?.let(::escapeMarkdown) ?: match.value
            }

        /** Backslash-escapes Discord markdown and turns line breaks into spaces. */
        fun escapeMarkdown(value: String): String = buildString(value.length + 8) {
            for (c in value) {
                if (c == '\n' || c == '\r') {
                    append(' ')
                    continue
                }
                if (c in MARKDOWN) append('\\')
                append(c)
            }
        }

        /** A JSON string literal. */
        fun quote(text: String): String = buildString(text.length + 2) {
            append('"')
            for (c in text) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
                }
            }
            append('"')
        }

        /** Discord's `retry_after` (seconds) in milliseconds; 1 s when it cannot be read. */
        fun retryAfterMs(body: String?): Long {
            val seconds = RETRY_AFTER.find(body.orEmpty())?.groupValues?.get(1)?.toDoubleOrNull() ?: return 1000
            return ceil(seconds * 1000).toLong()
        }

        private fun limit(text: String, max: Int) = if (text.length <= max) text else text.substring(0, max - 1) + "…"
    }
}
