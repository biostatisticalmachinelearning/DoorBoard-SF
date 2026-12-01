package doorboard.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import doorboard.core.settings.Settings
import doorboard.core.settings.SettingsCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Settings live as one JSON document in app-private DataStore. Never logged. */
class SettingsStore(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("settings_json")

    val settings: Flow<Settings> = store.data.map { SettingsCodec.decodeStored(it[key]) }.distinctUntilChanged()

    suspend fun current(): Settings = settings.first()

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs -> prefs[key] = SettingsCodec.encodeStored(transform(SettingsCodec.decodeStored(prefs[key]))) }
    }
}
