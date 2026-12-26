package com.paperscrape.livewallpaper.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * **GitHub's refusal read as what it is, and nothing asked before it lifts** (decision 72), and
 * **one line in the log for every check**.
 *
 * Without credentials GitHub answers 60 requests an hour for the network's public address, which the phone shares with
 * every device behind it; it refuses the rest with 403 and `X-RateLimit-Remaining: 0` and `X-RateLimit-Reset`, or with
 * 429 or 403 and `Retry-After`. Read as "GitHub didn't answer", every one of those would be asked again after 2, 4,
 * 8 minutes -- refused each time -- and the button would say "Try again in a few minutes". Against a real `HttpServer` on a
 * loopback port, as `UpdateCheckOutcomeTest`, because what is pinned is which reply becomes which outcome, what the store
 * keeps, and how many requests reach the server.
 */
class UpdateCheckRateLimitTest {

    private var server: HttpServer? = null
    private val requests = AtomicInteger()
    private val log = mutableListOf<String>()
    private val savedSink = UpdateCheckLog.sink

    init {
        UpdateCheckLog.sink = { log += it }
    }

    @After
    fun tearDown() {
        stopServer()
        UpdateCheckLog.sink = savedSink
    }

    /** Stops the server of the moment, so a test can start another; the log's sink stays this test's. */
    private fun stopServer() {
        server?.stop(0)
        server = null
    }

    /** A server that answers [status] with [headers], and [body], and counts the requests. */
    private fun serve(status: Int, headers: Map<String, String>, body: String = """{"message":"API rate limit exceeded"}"""): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/releases") { exchange ->
            requests.incrementAndGet()
            for ((k, v) in headers) exchange.responseHeaders.add(k, v)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}/releases"
    }

    private class Store : UpdateReplyStore {
        var reply: SavedUpdateReply? = null
        var limitedUntil = 0L
        override suspend fun readReply() = reply
        override suspend fun writeReply(reply: SavedUpdateReply) { this.reply = reply }
        override suspend fun readLimitedUntil() = limitedUntil
        override suspend fun writeLimitedUntil(untilMillis: Long) { limitedUntil = untilMillis }
    }

    private val now = 1_800_000_000_000L

    private fun check(url: String, store: UpdateReplyStore? = null, honourLimit: Boolean = true, at: Long = now) =
        runBlocking { UpdateChecker.checkForUpdate("3.1", store, apiUrl = url, honourLimit = honourLimit, nowMillis = { at }) }

    @Test
    fun `403 with no requests left is the limit, until the reset GitHub gives`() {
        val reset = now / 1000 + 1_500
        val result = check(serve(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "$reset")))
        assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, reset * 1000), result)
    }

    @Test
    fun `403 with no requests left and no reset is the limit, with no moment, and the one run waits GitHub's hour`() {
        // GitHub sends the reset with every refusal; this is the case it does not.
        val result = check(serve(403, mapOf("X-RateLimit-Remaining" to "0")))
        assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, 0L), result)
        assertEquals(UpdateCheckSchedule.Next.AFTER_LIMIT, UpdateCheckSchedule.afterCheck(result))
        assertEquals(UpdateCheckSchedule.UNKNOWN_LIMIT_WAIT_MILLIS, UpdateCheckSchedule.afterLimitDelayMillis(0L, now))
    }

    @Test
    fun `Retry-After counts from now, on a 429 or a 403`() {
        for (status in listOf(429, 403)) {
            val result = check(serve(status, mapOf("Retry-After" to "60")))
            assertEquals("HTTP $status", UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, now + 60_000), result)
            stopServer()
        }
    }

    @Test
    fun `a 403 that is not the limit is not read as one`() {
        val reasons = listOf(
            mapOf<String, String>(),
            mapOf("X-RateLimit-Remaining" to "12", "X-RateLimit-Reset" to "${now / 1000 + 900}"),
        ).map { headers ->
            check(serve(403, headers)).also { stopServer() }
        }
        for (r in reasons) assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.SERVER_ERROR), r)
    }

    @Test
    fun `nothing is asked before the limit lifts, then the next check asks, and an answer clears it`() {
        val store = Store()
        val reset = now / 1000 + 600
        val refused = serve(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "$reset"))
        check(refused, store)
        assertEquals(1, requests.get())
        assertEquals("the store keeps the moment", reset * 1000, store.limitedUntil)
        // Ten minutes not yet gone: the same refusal, and no request.
        val again = check(refused, store, at = now + 300_000)
        assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, reset * 1000), again)
        assertEquals("no request inside the limit", 1, requests.get())
        // The button the user has just pressed asks anyway.
        check(refused, store, honourLimit = false, at = now + 300_000)
        assertEquals(2, requests.get())
        stopServer()
        // Past the moment GitHub gave, the check asks, and GitHub's answer clears the limit.
        val answered = serve(200, emptyMap(), "[]")
        assertEquals(UpdateCheckResult.UpToDate, check(answered, store, at = reset * 1000 + 1))
        assertEquals(0L, store.limitedUntil)
    }

    /**
     * **A phone days behind waits an hour, not those days**: GitHub's reset is a moment of its own clock, three days ahead of
     * this phone's; the limit is kept for the hour it can last at most. A moment stored farther off than that (the clock put
     * back since) is not a limit: the check asks.
     */
    @Test
    fun `a clock days behind waits at most the hour the limit lasts`() {
        val store = Store()
        val hour = 3_600_000L
        val reset = now / 1000 + 3 * 86_400 + 900
        val refused = serve(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "$reset"))
        assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, now + hour), check(refused, store))
        assertEquals(now + hour, store.limitedUntil)
        check(refused, store)
        assertEquals("the whole hour is the limit's", 1, requests.get())
        check(refused, store, at = now + hour)
        assertEquals("then it asks", 2, requests.get())
        store.limitedUntil = now + 3 * 86_400_000L
        check(refused, store)
        assertEquals("a moment days away is a clock put back", 3, requests.get())
        stopServer()
    }

    /** `Retry-After` is a length of time, whatever the phone's clock: it is waited whole, up to a day. */
    @Test
    fun `a Retry-After longer than an hour is waited whole, up to a day`() {
        for ((hours, waited) in listOf(3L to 3L, 24L to 24L, 72L to 24L)) {
            requests.set(0)
            val store = Store()
            val refused = serve(429, mapOf("Retry-After" to "${hours * 3600}"))
            val until = now + waited * 3_600_000L
            assertEquals(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, until), check(refused, store))
            check(refused, store, at = until - 1)
            assertEquals("$hours h: not asked before", 1, requests.get())
            check(refused, store, at = until)
            assertEquals("$hours h: then it asks", 2, requests.get())
            stopServer()
        }
    }

    @Test
    fun `the row says until when, in the time format it is handed`() {
        val result = UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED, now)
        assertEquals(
            "Couldn't check - GitHub is turning away checks from your network for now. Try again after 13:26.",
            result.message { "13:26" },
        )
        assertEquals(
            "Couldn't check - GitHub is turning away checks from your network for now. Try again later.",
            UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.RATE_LIMITED).message { "13:26" },
        )
        assertTrue(UpdateCheckResult.Unreachable(UpdateCheckResult.Unreachable.Reason.SERVER_ERROR).message.contains("didn't answer"))
    }

    @Test
    fun `every check writes one line, with the outcome, the HTTP code and the requests left, and nothing else`() {
        log.clear()
        val url = serve(200, mapOf("X-RateLimit-Remaining" to "57"), "[]")
        check(url)
        assertEquals(listOf("update check: up to date, HTTP 200, 57 requests left"), log)
        stopServer()
        log.clear()
        check(serve(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "${now / 1000}")))
        assertEquals(1, log.size)
        assertTrue(log[0], log[0].startsWith("update check: turned away by GitHub's limit until ") && log[0].endsWith(", HTTP 403, 0 requests left"))
        // No address, no version, no identifier: the line's three facts and its fixed words.
        assertNull(Regex("""127\.0\.0\.1|3\.1|http://|urgali""").find(log[0]))
    }

    @Test
    fun `a check not made because of the limit says so in the log`() {
        val store = Store().apply { limitedUntil = now + 60_000 }
        log.clear()
        check(serve(200, emptyMap(), "[]"), store)
        assertEquals(0, requests.get())
        assertEquals(1, log.size)
        assertTrue(log[0], log[0].startsWith("update check: not made, GitHub's limit until "))
    }
}
