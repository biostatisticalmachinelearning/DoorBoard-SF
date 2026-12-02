package doorboard.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import doorboard.core.net.DoorJson
import doorboard.core.ratelimit.ThrottleState
import doorboard.core.ratelimit.ThrottleStore
import doorboard.core.repo.BodyCache
import doorboard.core.repo.CachedBody
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursStorage
import kotlinx.coroutines.flow.first

/** Persists the 511 throttle (recent RateLimit-Remaining counts, 429 strikes, pause) across wakes. */
class DataStoreThrottleStore(private val store: DataStore<Preferences>) : ThrottleStore {
    private val key = stringPreferencesKey("sf511_throttle")

    override suspend fun load(): ThrottleState =
        store.data.first()[key]?.let { runCatching { DoorJson.decodeFromString(ThrottleState.serializer(), it) }.getOrNull() } ?: ThrottleState()

    override suspend fun save(state: ThrottleState) {
        store.edit { it[key] = DoorJson.encodeToString(ThrottleState.serializer(), state) }
    }
}

/** Caches raw response bodies so the board can show the last data within a frame of waking. */
class DataStoreBodyCache(private val store: DataStore<Preferences>) : BodyCache {
    private fun keyFor(name: String) = stringPreferencesKey("cache:$name")

    override suspend fun get(key: String): CachedBody? =
        store.data.first()[keyFor(key)]?.let { runCatching { DoorJson.decodeFromString(CachedBody.serializer(), it) }.getOrNull() }

    override suspend fun put(key: String, value: CachedBody) {
        store.edit { it[keyFor(key)] = DoorJson.encodeToString(CachedBody.serializer(), value) }
    }
}

/** Learned last/first trips per line, as one small JSON document. */
class DataStoreServiceHours(private val store: DataStore<Preferences>) : ServiceHoursStorage {
    private val key = stringPreferencesKey("service_hours")
    override suspend fun load(): ServiceHours = ServiceHours.decode(store.data.first()[key])
    override suspend fun save(hours: ServiceHours) {
        store.edit { it[key] = hours.encode() }
    }
}

/** The line colours of recent BART trains per station and destination (see BartColourHistory). */
class DataStoreBartColourStore(private val store: DataStore<Preferences>) : doorboard.core.bart.BartColourStore {
    private val key = stringPreferencesKey("bart_colour_history")
    override suspend fun load() = doorboard.core.bart.BartColourHistory.decode(store.data.first()[key])
    override suspend fun save(history: doorboard.core.bart.BartColourHistory) {
        store.edit { it[key] = history.encode() }
    }
}
