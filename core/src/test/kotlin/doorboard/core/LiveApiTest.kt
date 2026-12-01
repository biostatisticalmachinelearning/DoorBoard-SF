package doorboard.core

import doorboard.core.net.OkHttpFetcher
import doorboard.core.ratelimit.InMemoryThrottleStore
import doorboard.core.ratelimit.Sf511Throttle
import doorboard.core.repo.BartRepository
import doorboard.core.repo.FetchStatus
import doorboard.core.repo.InMemoryBodyCache
import doorboard.core.repo.TransitRepository
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock

/**
 * Talks to the real APIs. Opt-in, because each run spends 511 quota:
 *   DOORBOARD_LIVE_TESTS=1 SF511_API_KEY=... ./gradlew :core:test --tests '*LiveApiTest*'
 * Uses a public downtown stop and station only.
 */
class LiveApiTest {
    private val key = System.getenv("SF511_API_KEY").orEmpty()
    private val fetcher = OkHttpFetcher(OkHttpClient(), { _, _ -> }, Clock.systemUTC())

    @Before fun optIn() = assumeTrue("set DOORBOARD_LIVE_TESTS=1 to run", System.getenv("DOORBOARD_LIVE_TESTS") == "1")

    @Test fun `511 stop monitoring parses live`() = runBlocking {
        assumeTrue("SF511_API_KEY not set", key.isNotBlank())
        val repo = TransitRepository(fetcher, Sf511Throttle(InMemoryThrottleStore(), Clock.systemUTC()), InMemoryBodyCache(), Clock.systemUTC(), apiKey = { key })
        val r = repo.stop("SF", "15643") // Market St & 4th St
        assertEquals(FetchStatus.FRESH, r.status)
    }

    @Test fun `BART departures parse live`() = runBlocking {
        val repo = BartRepository(fetcher, InMemoryBodyCache(), Clock.systemUTC(), apiKey = { "MW9S-E7SL-26DU-VV8V" })
        assertEquals(FetchStatus.FRESH, repo.departures("EMBR").status)
    }
}
