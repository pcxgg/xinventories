package sh.pcx.ashlar.inventories.internal.pcxapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.atomic.AtomicReference

/**
 * The plugin's one client for the PCX service at [BASE_URL] (contract: pcx-api's docs/API.md,
 * version 1). Everything the service says is advisory, so this class never blocks a caller and
 * never lets a failure out where it could affect the plugin:
 *
 * - [fetch] (`GET /v1/plugins/xinventories`) is what runs at start-up and every few hours. Any
 *   failure (offline, DNS, TLS, timeout, an unexpected status, a body that does not parse) is one
 *   debug line and an empty (null) result; the last good answer stays.
 * - [translation] and [report] only run when an admin asks, so their failures are a
 *   [ServiceException] the command shows that admin.
 *
 * Requests carry no information about the server: the GETs say nothing but the plugin's name and
 * version in the User-Agent, and only [report], which an admin confirms, sends anything else. All
 * calls are asynchronous on the HTTP client's own threads (5 second connect and answer timeouts);
 * the futures complete there. [close] on disable.
 *
 * @param baseUrl usually [BASE_URL]; tests point it at a local server
 * @param running the version of this jar
 * @param debug where the start-up check's failures go (a debug line)
 */
class ServiceClient(
    baseUrl: String,
    running: String,
    private val debug: (String) -> Unit = { message -> Logging.debug(message) }
) : AutoCloseable {

    /** A downloaded language file, already checked against its SHA-256. */
    data class Translation(val code: String, val text: String, val sha256: String, val pluginVersion: String)

    /** A stored report: [url] is the only way back to it. */
    data class Submitted(val id: String, val url: String, val expires: String)

    private data class Cached(val info: PluginInfo, val etag: String?)

    private val baseUrl = baseUrl.removeSuffix("/")
    private val userAgent = "xInventories/$running"
    private val last = AtomicReference<Cached?>()

    /** The shared HTTP client. Visible for tests. */
    internal val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(TIMEOUT)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    // ------------------------------------------------------------------ plugin information

    /**
     * Asks for the plugin's record. Never completes exceptionally: a failure is a debug line and a
     * null result. Sends the last ETag, so an unchanged record costs no body.
     */
    fun fetch(): CompletableFuture<PluginInfo?> {
        val cached = last.get()
        val sent = try {
            val request = get("/v1/plugins/$PLUGIN_ID", TIMEOUT)
            cached?.etag?.let { request.header("If-None-Match", it) }
            http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: RuntimeException) {
            debug("PCX service: $e")
            return CompletableFuture.completedFuture(null)
        }
        return sent.handle { response, error ->
            if (error != null) {
                debug("PCX service unreachable: ${unwrap(error)}")
                return@handle null
            }
            if (response.statusCode() == 304 && cached != null) return@handle cached.info
            if (response.statusCode() != 200) {
                debug("PCX service answered HTTP ${response.statusCode()} for the plugin record")
                return@handle null
            }
            if (response.body().size > MAX_INFO_BYTES) {
                debug("PCX service: the plugin record is too large")
                return@handle null
            }
            try {
                val info = PluginInfo.parse(String(response.body(), Charsets.UTF_8))
                last.set(Cached(info, response.headers().firstValue("ETag").orElse(null)))
                info
            } catch (e: RuntimeException) {
                debug("PCX service: the plugin record cannot be read: ${e.message}")
                null
            }
        }
    }

    /** The last record the service sent, if any. Any thread. */
    fun info(): PluginInfo? = last.get()?.info

    // ------------------------------------------------------------------ admin actions

    /**
     * Downloads the language file [code] and checks it against the SHA-256 the service sends.
     * Completes exceptionally with a [ServiceException] the admin can read.
     */
    fun translation(code: String?): CompletableFuture<Translation> {
        val lower = code?.lowercase(Locale.ROOT) ?: ""
        if (!LANGUAGE_CODE.matches(lower)) {
            return CompletableFuture.failedFuture(
                ServiceException(ServiceException.Kind.INVALID, "'$code' is not a language code")
            )
        }
        return send { get("/v1/plugins/$PLUGIN_ID/translations/$lower", ADMIN_TIMEOUT).build() }.thenApply { response ->
            val status = response.statusCode()
            if (status == 404) {
                throw CompletionException(
                    ServiceException(ServiceException.Kind.NOT_FOUND, "there is no '$lower' translation")
                )
            }
            if (status != 200) throw CompletionException(unexpected(status, response))
            val body = response.body()
            if (body.size > MAX_TRANSLATION_BYTES) {
                throw CompletionException(
                    ServiceException(ServiceException.Kind.BAD_ANSWER, "the file is larger than a translation can be")
                )
            }
            val expected = response.headers().firstValue("X-Pcx-Sha256").orElse("").trim().lowercase(Locale.ROOT)
            val actual = sha256(body)
            if (actual != expected) {
                throw CompletionException(
                    ServiceException(
                        ServiceException.Kind.BAD_ANSWER,
                        "the file does not match its checksum; nothing was saved"
                    )
                )
            }
            Translation(
                lower, String(body, Charsets.UTF_8), actual,
                response.headers().firstValue("X-Pcx-Plugin-Version").orElse("")
            )
        }
    }

    /**
     * Sends a report the admin has read and confirmed. Completes exceptionally with a
     * [ServiceException]; on `429` it carries the seconds to wait. Never retried.
     */
    fun report(report: ErrorReport): CompletableFuture<Submitted> {
        return send {
            HttpRequest.newBuilder(URI.create("$baseUrl/v1/reports"))
                .timeout(ADMIN_TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(report.toJson(), Charsets.UTF_8))
                .build()
        }.thenApply { response ->
            val status = response.statusCode()
            if (status == 429) {
                val wait = response.headers().firstValue("Retry-After").map(::seconds).orElse(60L)
                throw CompletionException(
                    ServiceException(ServiceException.Kind.RATE_LIMITED, "too many reports right now", wait)
                )
            }
            if (status != 201 && status != 200) throw CompletionException(unexpected(status, response))
            val answer = try {
                Json.parseToJsonElement(String(response.body(), Charsets.UTF_8)) as? JsonObject
            } catch (e: Exception) {
                null
            }
            val url = answer?.string("url")
                ?: throw CompletionException(
                    ServiceException(ServiceException.Kind.BAD_ANSWER, "the service did not say where the report is")
                )
            Submitted(answer.string("id") ?: "", url, answer.string("expires") ?: "")
        }
    }

    /** Stops the HTTP client; calls still running end empty or with an error. Any thread. */
    override fun close() {
        http.shutdownNow()
    }

    // ------------------------------------------------------------------ helpers

    private fun get(path: String, timeout: Duration): HttpRequest.Builder =
        HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(timeout)
            .header("User-Agent", userAgent)
            .GET()

    /** Sends an admin's request; a failure to connect becomes an UNREACHABLE ServiceException. */
    private fun send(request: () -> HttpRequest): CompletableFuture<HttpResponse<ByteArray>> = try {
        http.sendAsync(request(), HttpResponse.BodyHandlers.ofByteArray())
            .exceptionallyCompose { error ->
                CompletableFuture.failedFuture(
                    ServiceException(
                        ServiceException.Kind.UNREACHABLE,
                        "the PCX service cannot be reached (${unwrap(error)})"
                    )
                )
            }
    } catch (e: RuntimeException) {
        CompletableFuture.failedFuture(
            ServiceException(ServiceException.Kind.UNREACHABLE, "the PCX service cannot be reached ($e)")
        )
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        /** The service. Tests and the e2e servers point the plugin elsewhere with [URL_PROPERTY]. */
        const val BASE_URL = "https://api.pcx.sh"

        /**
         * System property that points the client at another base URL: the unit tests use
         * `http://127.0.0.1:1`, where nothing listens, so no test reaches api.pcx.sh.
         */
        const val URL_PROPERTY = "ashinv.service.url"

        /** The plugin's id on the service: still the old one, until the service knows `ashinv`. */
        const val PLUGIN_ID = "xinventories"

        /** The documentation, for links in messages. */
        const val DOCS_URL = "https://docs.pcx.sh/xinventories/"

        /** The download page (GitHub Releases or SpigotMC), when an update has no link of its own. */
        const val DOWNLOAD_URL = "https://get.pcx.sh/xinventories"

        /** The largest translation file the service serves. */
        const val MAX_TRANSLATION_BYTES = 131_072

        /** A plugin answer larger than this is not what the service sends. */
        private const val MAX_INFO_BYTES = 1 shl 20
        private val TIMEOUT: Duration = Duration.ofSeconds(5)
        private val ADMIN_TIMEOUT: Duration = Duration.ofSeconds(15)

        /** A language code the service serves: `de`, `pt_br`. */
        val LANGUAGE_CODE = Regex("[a-z]{2,3}(?:[_-][a-z0-9]{2,8})?")

        /** The base URL to use: [URL_PROPERTY] when it is set, [BASE_URL] otherwise. */
        fun configuredUrl(): String = System.getProperty(URL_PROPERTY)?.takeIf { it.isNotBlank() } ?: BASE_URL

        /** Lowercase hex SHA-256 of [bytes]. */
        fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

        private fun unexpected(status: Int, response: HttpResponse<ByteArray>): ServiceException {
            val requestId = response.headers().firstValue("X-Request-Id").orElse("")
            return ServiceException(
                if (status >= 500) ServiceException.Kind.UNREACHABLE else ServiceException.Kind.REFUSED,
                "the PCX service answered HTTP $status" + if (requestId.isEmpty()) "" else " ($requestId)"
            )
        }

        private fun seconds(text: String): Long = text.trim().toLongOrNull()?.coerceAtLeast(1) ?: 60

        private fun unwrap(error: Throwable): String {
            var cause = error
            while (cause is CompletionException && cause.cause != null) cause = cause.cause!!
            return cause.message ?: cause.javaClass.simpleName
        }
    }
}
