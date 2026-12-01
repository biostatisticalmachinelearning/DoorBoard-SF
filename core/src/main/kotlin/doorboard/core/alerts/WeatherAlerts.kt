package doorboard.core.alerts

import doorboard.core.model.Banner
import doorboard.core.model.Severity
import doorboard.core.net.ParseException
import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseInstant
import doorboard.core.net.parseTree
import doorboard.core.net.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import kotlin.math.roundToInt

/** One active alert from the US National Weather Service (`api.weather.gov/alerts/active`). */
data class NwsAlert(
    val id: String,
    val event: String,
    /** NWS severity: Extreme, Severe, Moderate, Minor or Unknown. */
    val severity: String,
    val urgency: String,
    val headline: String,
    val description: String,
    val instruction: String,
    val onset: Instant?,
    val ends: Instant?,
    val status: String,
)

data class NwsSplit(val banners: List<Banner>, val cardItems: List<Banner>)

object NwsAlertsParser {
    /** NWS wraps text at ~70 columns; join lines within a paragraph, keep blank-line breaks. */
    internal fun unwrap(text: String): String =
        text.replace("\r\n", "\n").trim()
            .split(Regex("""\n\s*\n"""))
            .joinToString("\n\n") { para -> para.lines().joinToString(" ") { it.trim() }.replace(Regex(" {2,}"), " ") }

    fun parse(body: String): List<NwsAlert> {
        val root = parseTree(body) as? JsonObject ?: throw ParseException("not an object")
        if (root["features"] == null) throw ParseException("no features")
        return root.listAt("features").mapNotNull { f ->
            val p = f.obj("properties") ?: return@mapNotNull null
            if (p.str("messageType").equals("Cancel", ignoreCase = true)) return@mapNotNull null
            NwsAlert(
                id = p.str("id") ?: p.str("@id").orEmpty(),
                event = p.str("event").orEmpty(),
                severity = p.str("severity").orEmpty(),
                urgency = p.str("urgency").orEmpty(),
                headline = p.str("headline").orEmpty(),
                description = unwrap(p.str("description").orEmpty()),
                instruction = unwrap(p.str("instruction").orEmpty()),
                onset = parseInstant(p.str("onset")) ?: parseInstant(p.str("effective")),
                ends = parseInstant(p.str("ends")) ?: parseInstant(p.str("expires")),
                status = p.str("status").orEmpty(),
            )
        }
    }
}

object NwsAlerts {
    /**
     * Severe and Extreme alerts (tsunami, hurricane, tornado, flash flood, red flag, evacuation…)
     * become red banners; everything else goes behind the weather card's icon.
     */
    fun split(alerts: List<NwsAlert>, now: Instant): NwsSplit {
        val live = alerts.filter { it.status.equals("Actual", ignoreCase = true) && (it.ends == null || it.ends.isAfter(now)) }
            .distinctBy { it.event to it.ends }
        val (serious, other) = live.partition { it.severity.equals("Extreme", true) || it.severity.equals("Severe", true) }
        return NwsSplit(
            banners = serious.map { Banner(Severity.WARNING, it.event, it.instruction.ifBlank { it.description }.ifBlank { null }) },
            cardItems = other.map { a ->
                Banner(Severity.ADVISORY, a.event, listOf(a.description, a.instruction).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { null })
            },
        )
    }
}

data class AirQuality(val usAqi: Int?, val uvIndex: Double?) {
    /** An amber banner when the US AQI reaches [threshold], named with the EPA category. */
    fun banner(threshold: Int): Banner? {
        val aqi = usAqi ?: return null
        if (aqi < threshold) return null
        val category = when {
            aqi <= 50 -> "good"
            aqi <= 100 -> "moderate"
            aqi <= 150 -> "unhealthy for sensitive groups"
            aqi <= 200 -> "unhealthy"
            aqi <= 300 -> "very unhealthy"
            else -> "hazardous"
        }
        return Banner(Severity.ADVISORY, "Air quality: AQI $aqi, $category", "US AQI from Open-Meteo. Consider a mask or limiting time outdoors.")
    }
}

object AirQualityParser {
    fun parse(body: String): AirQuality {
        val current = parseTree(body).obj("current") ?: throw ParseException("no current block")
        fun num(k: String) = (current[k] as? JsonPrimitive)?.doubleOrNull
        return AirQuality(num("us_aqi")?.roundToInt(), num("uv_index"))
    }
}
