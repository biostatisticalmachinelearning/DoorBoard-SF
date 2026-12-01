package doorboard.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import doorboard.core.net.DoorJson
import doorboard.core.ratelimit.RequestLogStore
import doorboard.core.repo.BodyCache
import doorboard.core.repo.CachedBody
import doorboard.core.transit.ServiceHours
import doorboard.core.transit.ServiceHoursStorage
import kotlinx.coroutines.flow.first
import java.time.Instant

/** Persists the 511 request log so the hourly count survives the app being killed. */
class DataStoreRequestLog(private val store: DataStore<Preferences>) : RequestLogStore {
    private val key = stringPreferencesKey("sf511_request_log")

    override suspend fun read(): List<Instant> =
        store.data.first()[key].orEmpty().split(',').mapNotNull { it.toLongOrNull()?.let(Instant::ofEpochMilli) }

    override suspend fun write(times: List<Instant>) {
        store.edit { it[key] = times.joinToString(",") { t -> t.toEpochMilli().toString() } }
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
