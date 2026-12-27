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
    private val perEvent = Regex("""For the ((?:[A-Z][\w-]*\s)+?(?:Advisory|Warning|Watch|Statement|Emergency|Outlook|Message)),\s*""")

    /**
     * NWS sometimes issues one bulletin for several hazards and repeats the whole text on each
     * alert, with sections like "For the Beach Hazards Statement, … For the Coastal Flood
     * Advisory, …". Keep only the parts for [event]; sections without such parts stay as they are.
     */
    internal fun focusOn(text: String, event: String): String =
        text.split("\n\n").joinToString("\n\n") { para ->
            val matches = perEvent.findAll(para).toList()
            if (matches.isEmpty()) return@joinToString para
            val own = matches.indexOfFirst { it.groupValues[1].trim().equals(event, ignoreCase = true) }
            if (own < 0) return@joinToString para
            val start = matches[own].range.last + 1
            val end = matches.getOrNull(own + 1)?.range?.first ?: para.length
            val body = para.substring(start, end).trim().replaceFirstChar { it.uppercase() }
            para.substring(0, matches.first().range.first) + body
        }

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
                description = focusOn(unwrap(p.str("description").orEmpty()), p.str("event").orEmpty()),
                instruction = focusOn(unwrap(p.str("instruction").orEmpty()), p.str("event").orEmpty()),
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
     * become red banners; every alert (serious ones first) is also listed behind the weather card's icon.
     */
    fun split(alerts: List<NwsAlert>, now: Instant): NwsSplit {
        val live = alerts.filter { it.status.equals("Actual", ignoreCase = true) && (it.ends == null || it.ends.isAfter(now)) }
            .distinctBy { it.event to it.ends }
        val (serious, other) = live.partition { it.severity.equals("Extreme", true) || it.severity.equals("Severe", true) }
        val full = { a: NwsAlert -> listOf(a.description, a.instruction).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { null } }
        return NwsSplit(
            // Same full text as on the weather card (WHAT / WHERE / WHEN / IMPACTS, then what to do).
            banners = serious.map { Banner(Severity.WARNING, it.event, full(it)) },
            // Every alert behind the weather card, serious first, so the card is the one place to find them all.
            cardItems = serious.map { Banner(Severity.WARNING, it.event, full(it)) } + other.map { Banner(Severity.ADVISORY, it.event, full(it)) },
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
