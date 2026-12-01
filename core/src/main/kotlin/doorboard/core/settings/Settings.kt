package doorboard.core.settings

import doorboard.core.model.BartConfig
import doorboard.core.model.StopConfig
import doorboard.core.model.UnitSystem
import doorboard.core.net.DoorJson
import doorboard.core.net.ParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Weather location, stored rounded to ~1 km. */
@Serializable
data class WeatherLocation(val latitude: Double, val longitude: Double, val label: String)

/**
 * Everything the person configures. Defaults contain nothing personal: no stops, station or
 * location. New fields must have defaults so older stored/exported settings still load.
 */
@Serializable
data class Settings(
    val sf511Key: String = "",
    val bartKey: String = PUBLIC_BART_KEY,
    val stops: List<StopConfig> = emptyList(),
    val bart: BartConfig? = null,
    val location: WeatherLocation? = null,
    val units: UnitSystem = UnitSystem.IMPERIAL,
    val hoursShown: Int = 12,
    val rainJacketPercent: Int = 30,
    /** In the configured speed unit. */
    val windyGust: Double = 25.0,
    val aqiThreshold: Int = 100,
    val uvThreshold: Int = 6,
    val weatherAlerts: Boolean = true,
    val transitAlerts: Boolean = true,
    val pinnedNote: String = "",
    /** Screen brightness (%) in the middle of the day, and in the morning / at night. */
    val dayBrightness: Int = 90,
    val nightBrightness: Int = 60,
    val demoMode: Boolean = false,
    /** BART card shows one merged, line-coloured row of times per direction plus a legend. */
    val compactBart: Boolean = false,
    val setupComplete: Boolean = false,
) {
    val needsSetup: Boolean get() = !setupComplete && !demoMode

    companion object {
        /** BART's published public key; safe to ship. */
        const val PUBLIC_BART_KEY = "MW9S-E7SL-26DU-VV8V"
    }
}

@Serializable
private data class ExportFile(val format: String, val version: Int, val settings: Settings)

object SettingsCodec {
    private const val FORMAT = "doorboard-settings"
    private val pretty = Json(DoorJson) { prettyPrint = true; encodeDefaults = true }
    private val compact = Json(DoorJson) { encodeDefaults = true }

    fun encodeStored(s: Settings): String = compact.encodeToString(Settings.serializer(), s)

    /** Never throws: a corrupt store yields defaults (which sends the person to setup). */
    fun decodeStored(text: String?): Settings =
        text?.let { runCatching { DoorJson.decodeFromString(Settings.serializer(), it) }.getOrNull() } ?: Settings()

    /** A shareable backup. The 511 key is blanked unless [includeKey]. */
    fun export(s: Settings, includeKey: Boolean): String {
        val out = if (includeKey) s else s.copy(sf511Key = "")
        return pretty.encodeToString(ExportFile.serializer(), ExportFile(FORMAT, 1, out))
    }

    /** Reads a backup, validating and clamping values; keeps [current]'s key when the file has none. */
    fun import(text: String, current: Settings): Settings {
        val file = try {
            DoorJson.decodeFromString(ExportFile.serializer(), text)
        } catch (e: Exception) {
            throw ParseException("not a DoorBoard settings file", e)
        }
        if (file.format != FORMAT) throw ParseException("not a DoorBoard settings file")
        val s = file.settings
        val location = s.location?.takeIf { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
        val stops = s.stops.filter { it.stopCode.isNotBlank() && it.agency.isNotBlank() }
            .map { it.copy(walkMinutes = it.walkMinutes.coerceIn(0, 60)) }
        return s.copy(
            sf511Key = s.sf511Key.ifBlank { current.sf511Key },
            bartKey = s.bartKey.ifBlank { Settings.PUBLIC_BART_KEY },
            stops = stops,
            location = location,
            hoursShown = s.hoursShown.coerceIn(6, 24),
            rainJacketPercent = s.rainJacketPercent.coerceIn(0, 100),
            aqiThreshold = s.aqiThreshold.coerceIn(0, 500),
            uvThreshold = s.uvThreshold.coerceIn(0, 15),
            windyGust = s.windyGust.coerceIn(0.0, 200.0),
            dayBrightness = s.dayBrightness.coerceIn(5, 100),
            nightBrightness = s.nightBrightness.coerceIn(5, 100),
            setupComplete = s.setupComplete || stops.isNotEmpty() || location != null,
        )
    }
}
