package doorboard.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import doorboard.core.ratelimit.ThrottleState
import doorboard.core.repo.CachedBody
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreStoresTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store by lazy { PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("test.preferences_pb").also { it.delete() } } }

    @After fun tearDown() = scope.cancel()

    @Test fun `throttle state round-trips`() = runBlocking {
        val throttle = DataStoreThrottleStore(store)
        assertEquals(ThrottleState(), throttle.load())
        val state = ThrottleState(recent = listOf(41, 38, 12), strikes = 1, pausedUntilMillis = 1_764_604_800_000)
        throttle.save(state)
        assertEquals(state, throttle.load())
    }

    @Test fun `body cache round-trips and misses cleanly`() = runBlocking {
        val cache = DataStoreBodyCache(store)
        assertNull(cache.get("511:sm:SF:1"))
        val body = CachedBody("{\"a\":\"ü\"}", 1_764_604_800_000)
        cache.put("511:sm:SF:1", body)
        assertEquals(body, cache.get("511:sm:SF:1"))
    }
}
