package sh.pcx.ashlar.inventories.unit.pcxapi

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import sh.pcx.ashlar.inventories.internal.pcxapi.ErrorReport
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceClient
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceException
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** The PCX service client against a local HTTP server standing in for api.pcx.sh. */
@DisplayName("PCX service client")
class ServiceClientTest {

    private lateinit var server: HttpServer
    private val status = AtomicInteger(200)
    private val body = AtomicReference(PluginInfoTest.EXAMPLE)
    private val headers = AtomicReference<Map<String, String>>(emptyMap())
    private val requests = CopyOnWriteArrayList<String>()
    private val requestBodies = CopyOnWriteArrayList<String>()
    private val requestHeaders = CopyOnWriteArrayList<Map<String, List<String>>>()
    private val ifNoneMatch = CopyOnWriteArrayList<String>()
    private val debug = CopyOnWriteArrayList<String>()

    /** When set, the server waits on it before answering (a slow service). */
    private val hold = AtomicReference<CountDownLatch?>(null)
    private lateinit var client: ServiceClient

    @BeforeEach
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { answer(it) }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
        client = ServiceClient(base(), "1.3.0") { debug += it }
    }

    @AfterEach
    fun stop() {
        hold.get()?.countDown()
        client.close()
        server.stop(0)
    }

    private fun base() = "http://127.0.0.1:${server.address.port}"

    private fun answer(exchange: HttpExchange) {
        requests += "${exchange.requestMethod} ${exchange.requestURI} ${exchange.requestHeaders.getFirst("User-Agent")}"
        requestBodies += String(exchange.requestBody.readAllBytes(), Charsets.UTF_8)
        requestHeaders += exchange.requestHeaders.toMap()
        hold.get()?.await(30, TimeUnit.SECONDS)
        val etag = exchange.requestHeaders.getFirst("If-None-Match")
        if (etag != null) ifNoneMatch += etag
        headers.get().forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
        if (etag == "\"v1\"") {
            exchange.sendResponseHeaders(304, -1)
            exchange.close()
            return
        }
        val bytes = body.get().toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(status.get(), if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
        exchange.close()
    }

    private fun <T> await(future: CompletableFuture<T>): T = future.get(10, TimeUnit.SECONDS)

    private fun failure(future: CompletableFuture<*>): ServiceException {
        val error = assertThrows<ExecutionException> { future.get(10, TimeUnit.SECONDS) }
        return assertInstanceOf(ServiceException::class.java, error.cause)
    }

    private fun report() = ErrorReport.of("xinventories", "1.3.0", "Paper", "26.3", "21", "boom", "", "")

    // ------------------------------------------------------------------ the plugin record

    @Test
    fun `the record is one anonymous GET and is remembered`() {
        val info = await(client.fetch())!!
        assertEquals("1.2.0", info.latest)
        assertEquals(info, client.info())
        assertEquals(listOf("GET /v1/plugins/xinventories xInventories/1.3.0"), requests)
        assertEquals("", requestBodies[0], "a GET sends nothing about the server")
        val sent = requestHeaders[0].keys.map { it.lowercase() }.toSet()
        assertEquals(emptySet<String>(), sent - setOf("user-agent", "host", "connection", "content-length", "upgrade", "http2-settings"),
            "no header beyond what the HTTP client itself sends")
    }

    @Test
    fun `an unchanged record is asked for with its ETag and kept`() {
        headers.set(mapOf("ETag" to "\"v1\""))
        val first = await(client.fetch())
        val second = await(client.fetch())
        assertNotNull(first)
        assertEquals(first, second)
        assertEquals(listOf("\"v1\""), ifNoneMatch)
    }

    @Test
    fun `a 304 without an earlier answer is an empty result`() {
        status.set(304)
        body.set("")
        assertNull(await(client.fetch()))
    }

    @Test
    fun `every failure is an empty result and keeps the last answer`() {
        assertNotNull(await(client.fetch()))
        for (code in listOf(404, 503, 500, 400, 429, 302)) {
            status.set(code)
            body.set("""{"error":{"code":"x","message":"y","requestId":"req_1"}}""")
            assertNull(await(client.fetch()), "HTTP $code")
        }
        status.set(200)
        body.set("<html>not json</html>")
        assertNull(await(client.fetch()))
        body.set("""{"name": "X"}""")
        assertNull(await(client.fetch()), "no latest")
        body.set("[]")
        assertNull(await(client.fetch()), "not an object")
        body.set("")
        assertNull(await(client.fetch()), "no body")
        body.set("""{"latest": """ + "\"" + "x".repeat((1 shl 20) + 1) + "\"}")
        assertNull(await(client.fetch()), "too large")
        assertEquals("1.2.0", client.info()!!.latest, "the last good answer stays")
        assertTrue(debug.isNotEmpty() && debug.all { it.startsWith("PCX service") }, debug.toString())
    }

    @Test
    fun `an unreachable service is an empty result not an error`() {
        ServiceClient("http://127.0.0.1:1", "1.0.0").use { offline ->
            assertNull(await(offline.fetch()))
            assertNull(offline.info())
        }
    }

    @Test
    fun `a malformed base URL is an empty result not an error`() {
        ServiceClient("not a url", "1.0.0").use { broken ->
            // URI.create throws before anything is sent; that must not reach the caller either.
            assertNull(await(broken.fetch()))
            assertEquals(ServiceException.Kind.UNREACHABLE, failure(broken.translation("de")).kind)
            assertEquals(ServiceException.Kind.UNREACHABLE, failure(broken.report(report())).kind)
        }
    }

    @Test
    fun `fetch never blocks its caller, even when the service is slow`() {
        val latch = CountDownLatch(1)
        hold.set(latch)
        val started = System.nanoTime()
        val pending = client.fetch()
        val took = Duration.ofNanos(System.nanoTime() - started)
        assertTrue(took < Duration.ofSeconds(1), "fetch() returned after $took")
        assertTrue(!pending.isDone)
        latch.countDown()
        assertNotNull(await(pending))
    }

    @Test
    fun `a service that never answers ends empty after the timeout`() {
        hold.set(CountDownLatch(1))
        val started = System.nanoTime()
        assertNull(client.fetch().get(20, TimeUnit.SECONDS))
        val took = Duration.ofNanos(System.nanoTime() - started)
        assertTrue(took >= Duration.ofSeconds(4) && took < Duration.ofSeconds(15), "took $took")
    }

    @Test
    fun `the system property points the client elsewhere`() {
        // The unit-test JVM sets it (build.gradle), so no test reaches api.pcx.sh.
        assertEquals("http://127.0.0.1:1", ServiceClient.configuredUrl())
    }

    // ------------------------------------------------------------------ translations

    @Test
    fun `a translation is checked against its SHA-256`() {
        val yaml = "messages:\n  no-permission: \"<red>Keine Berechtigung.\"\n"
        body.set(yaml)
        headers.set(mapOf("X-Pcx-Sha256" to ServiceClient.sha256(yaml.toByteArray()), "X-Pcx-Plugin-Version" to "1.3.0"))
        val translation = await(client.translation("DE"))
        assertEquals("de", translation.code)
        assertEquals(yaml, translation.text)
        assertEquals("1.3.0", translation.pluginVersion)
        assertTrue(requests[0].startsWith("GET /v1/plugins/xinventories/translations/de "))
    }

    @Test
    fun `a translation that does not match its checksum is refused`() {
        body.set("messages:\n  no-permission: \"tampered\"\n")
        headers.set(mapOf("X-Pcx-Sha256" to "0".repeat(64)))
        assertEquals(ServiceException.Kind.BAD_ANSWER, failure(client.translation("de")).kind)
        headers.set(emptyMap())
        assertEquals(ServiceException.Kind.BAD_ANSWER, failure(client.translation("de")).kind, "no checksum")
    }

    @Test
    fun `a missing or oversized translation or a bad code is said`() {
        status.set(404)
        body.set("{}")
        assertEquals(ServiceException.Kind.NOT_FOUND, failure(client.translation("xx")).kind)

        status.set(400)
        assertEquals(ServiceException.Kind.REFUSED, failure(client.translation("xx")).kind)

        status.set(503)
        headers.set(mapOf("X-Request-Id" to "req_abc"))
        val unavailable = failure(client.translation("xx"))
        assertEquals(ServiceException.Kind.UNREACHABLE, unavailable.kind)
        assertTrue(unavailable.message!!.contains("req_abc"), unavailable.message)

        status.set(200)
        val big = "a: \"" + "x".repeat(ServiceClient.MAX_TRANSLATION_BYTES) + "\"\n"
        body.set(big)
        headers.set(mapOf("X-Pcx-Sha256" to ServiceClient.sha256(big.toByteArray())))
        assertEquals(ServiceException.Kind.BAD_ANSWER, failure(client.translation("de")).kind)

        val asked = requests.size
        assertEquals(ServiceException.Kind.INVALID, failure(client.translation("../config")).kind)
        assertEquals(ServiceException.Kind.INVALID, failure(client.translation(null)).kind)
        assertEquals(asked, requests.size, "a malformed code is never sent")
    }

    @Test
    fun `a translation from an unreachable service fails plainly`() {
        ServiceClient("http://127.0.0.1:1", "1.0.0").use { offline ->
            assertEquals(ServiceException.Kind.UNREACHABLE, failure(offline.translation("de")).kind)
        }
    }

    // ------------------------------------------------------------------ reports

    @Test
    fun `a confirmed report is posted and answers its link`() {
        status.set(201)
        body.set("""{"id":"abc","url":"https://paste.pcx.sh/abc","expires":"2027-01-06T12:00:00.000Z"}""")
        val report = report()

        val submitted = await(client.report(report))

        assertEquals("https://paste.pcx.sh/abc", submitted.url)
        assertEquals("abc", submitted.id)
        assertTrue(requests[0].startsWith("POST /v1/reports "))
        assertEquals(report.toJson(), requestBodies[0])
        assertEquals("application/json", requestHeaders[0].entries.first { it.key.equals("Content-Type", true) }.value[0])
    }

    @Test
    fun `a report answer without a link is a bad answer`() {
        status.set(201)
        for (answer in listOf("""{"id":"abc"}""", "not json", "[]", """{"url": 5}""")) {
            body.set(answer)
            assertEquals(ServiceException.Kind.BAD_ANSWER, failure(client.report(report())).kind, answer)
        }
    }

    @Test
    fun `a rate-limited report says how long to wait and is not retried`() {
        status.set(429)
        headers.set(mapOf("Retry-After" to "42"))
        body.set("""{"error":{"code":"rate_limited"}}""")

        val failure = failure(client.report(report()))

        assertEquals(ServiceException.Kind.RATE_LIMITED, failure.kind)
        assertEquals(42, failure.retryAfterSeconds)
        assertEquals(1, requests.size)

        headers.set(mapOf("Retry-After" to "soon"))
        assertEquals(60, failure(client.report(report())).retryAfterSeconds, "an unreadable wait is a minute")
    }

    @Test
    fun `a refused report says so`() {
        for (code in listOf(400, 404, 413, 415)) {
            status.set(code)
            body.set("{}")
            assertEquals(ServiceException.Kind.REFUSED, failure(client.report(report())).kind, "HTTP $code")
        }
    }

    @Test
    fun `a report to an unreachable service fails plainly`() {
        ServiceClient("http://127.0.0.1:1", "1.0.0").use { offline ->
            assertEquals(ServiceException.Kind.UNREACHABLE, failure(offline.report(report())).kind)
        }
        status.set(500)
        body.set("{}")
        assertEquals(ServiceException.Kind.UNREACHABLE, failure(client.report(report())).kind)
    }

    @Test
    fun `closing stops the client and later calls end quietly`() {
        client.close()
        assertTrue(client.http.awaitTermination(Duration.ofSeconds(5)))
        assertNull(await(client.fetch()))
        assertNull(client.info())
    }
}
