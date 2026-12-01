package doorboard.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import java.time.Instant

class DataStoreStoresTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store by lazy { PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("test.preferences_pb").also { it.delete() } } }

    @After fun tearDown() = scope.cancel()

    @Test fun `request log round-trips`() = runBlocking {
        val log = DataStoreRequestLog(store)
        assertEquals(emptyList<Instant>(), log.read())
        val times = listOf(Instant.parse("2026-12-01T16:00:00Z"), Instant.parse("2026-12-01T16:00:30.250Z"))
        log.write(times)
        assertEquals(times, log.read())
    }

    @Test fun `body cache round-trips and misses cleanly`() = runBlocking {
        val cache = DataStoreBodyCache(store)
        assertNull(cache.get("511:sm:SF:1"))
        val body = CachedBody("{\"a\":\"ü\"}", 1_764_604_800_000)
        cache.put("511:sm:SF:1", body)
        assertEquals(body, cache.get("511:sm:SF:1"))
    }
}
