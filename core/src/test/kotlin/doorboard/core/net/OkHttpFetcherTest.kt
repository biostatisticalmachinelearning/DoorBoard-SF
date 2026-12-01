package doorboard.core.net

import doorboard.core.TestClock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class OkHttpFetcherTest {
    private val server = MockWebServer()
    private val logs = mutableListOf<String>()

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun fetcher(scheduler: kotlinx.coroutines.test.TestCoroutineScheduler) = OkHttpFetcher(
        OkHttpClient(), { source, message -> logs += "$source $message" }, TestClock(Instant.parse("2026-12-01T03:55:00Z")),
        StandardTestDispatcher(scheduler),
    )

    @Test fun `returns the body with any byte-order mark removed`() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())).writeUtf8("{\"ok\":1}")))
        val r = fetcher(testScheduler).get(HttpRequest(server.url("/x?api_key=SECRET").toString(), "511"))
        assertEquals(HttpResult.Ok(200, "{\"ok\":1}"), r)
    }

    @Test fun `logs source and outcome but never the query string`() = runTest {
        server.enqueue(MockResponse().setBody("{}"))
        fetcher(testScheduler).get(HttpRequest(server.url("/x?api_key=SECRET&stopcode=12345").toString(), "511"))
        assertEquals(1, logs.size)
        assertTrue(logs.single().startsWith("511 "))
        assertTrue(logs.single().contains("200"))
        assertFalse(logs.single().contains("SECRET"))
        assertFalse(logs.single().contains("12345"))
    }

    @Test fun `captures 511's RateLimit-Remaining header, also on a 429`() = runTest {
        server.enqueue(MockResponse().setBody("{}").addHeader("RateLimit-Limit", "60").addHeader("RateLimit-Remaining", "31"))
        server.enqueue(MockResponse().setResponseCode(429).addHeader("RateLimit-Remaining", "0").setBody("The allowed number of requests 60 per 3600 seconds has been exceeded."))
        assertEquals(HttpResult.Ok(200, "{}", 31), fetcher(testScheduler).get(HttpRequest(server.url("/").toString(), "511")))
        assertEquals(HttpResult.HttpError(429, 0), fetcher(testScheduler).get(HttpRequest(server.url("/").toString(), "511")))
    }

    @Test fun `HTTP errors are reported with their status`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(HttpResult.HttpError(503), fetcher(testScheduler).get(HttpRequest(server.url("/").toString(), "bart")))
    }

    @Test fun `connection failures are network errors`() = runTest {
        val url = server.url("/").toString()
        server.shutdown()
        assertTrue(fetcher(testScheduler).get(HttpRequest(url, "bart")) is HttpResult.NetworkError)
    }

    @Test fun `sends custom headers`() = runTest {
        server.enqueue(MockResponse().setBody("{}"))
        fetcher(testScheduler).get(HttpRequest(server.url("/").toString(), "nws", mapOf("User-Agent" to "DoorBoard (+test)")))
        assertEquals("DoorBoard (+test)", server.takeRequest().getHeader("User-Agent"))
    }
}
