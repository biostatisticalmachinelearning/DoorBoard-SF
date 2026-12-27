package doorboard.core.alerts

import doorboard.core.model.Banner
import doorboard.core.model.BartConfig
import doorboard.core.model.Severity
import doorboard.core.model.StopConfig
import doorboard.core.net.ParseException
import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/** Who an alert is about. Null fields mean "not specified". */
data class InformedEntity(val agency: String?, val route: String?, val stop: String?)

data class ActivePeriod(val start: Instant?, val end: Instant?)

data class TransitAlert(
    val id: String,
    val header: String,
    val description: String,
    val periods: List<ActivePeriod>,
    val entities: List<InformedEntity>,
) {
    /** No periods means "active until removed from the feed". */
    fun isActive(now: Instant): Boolean = periods.isEmpty() || periods.any { p ->
        (p.start == null || !now.isBefore(p.start)) && (p.end == null || now.isBefore(p.end))
    }
}

/** Parses 511 `servicealerts?format=json` (GTFS-Realtime alerts as JSON). */
object TransitAlertsParser {
    fun parse(body: String): List<TransitAlert> {
        val root = parseTree(body) as? JsonObject ?: throw ParseException("not an object")
        if (root["Entities"] == null) throw ParseException("no Entities")
        return root.listAt("Entities").mapNotNull { e ->
            val alert = e.obj("Alert") ?: return@mapNotNull null
            val header = text(alert.obj("HeaderText"))
            if (header.isBlank()) return@mapNotNull null
            TransitAlert(
                id = e.str("Id").orEmpty(),
                header = header,
                description = text(alert.obj("DescriptionText")),
                periods = alert.listAt("ActivePeriods").map { p ->
                    ActivePeriod(epoch(p.str("Start")), epoch(p.str("End")))
                },
                entities = alert.listAt("InformedEntities").map { ie ->
                    InformedEntity(ie.str("AgencyId").blankToNull(), ie.str("RouteId").blankToNull(), ie.str("StopId").blankToNull())
                },
            )
        }
    }

    /** English translation if present, else the first one. */
    private fun text(t: JsonElement?): String {
        val translations = t.listAt("Translations")
        val chosen = translations.firstOrNull { it.str("Language").let { l -> l == null || l.startsWith("en") } } ?: translations.firstOrNull()
        return chosen.str("Text").orEmpty().trim()
    }

    private fun epoch(s: String?): Instant? = s?.toLongOrNull()?.takeIf { it > 0 }?.let(Instant::ofEpochSecond)
    private fun String?.blankToNull() = this?.takeIf { it.isNotBlank() }
}

/** Picks the alerts that matter for the configured stops and turns them into red banners. */
object AlertMatcher {
    /**
     * Advisories for one stop's card: those naming the stop or one of its lines (red), then the
     * agency-wide notices (amber) below them. Agency-wide notices alone never show the icon.
     */
    fun forStop(alerts: List<TransitAlert>, stop: StopConfig, now: Instant): List<Banner> {
        val pertinent = banners(alerts, listOf(stop), now)
        if (pertinent.isEmpty()) return emptyList()
        val agencyWide = alerts.asSequence()
            .filter { it.isActive(now) && it.entities.isNotEmpty() }
            .filter { a -> a.entities.all { e -> e.route == null && e.stop == null && (e.agency == null || e.agency.equals(stop.agency, ignoreCase = true)) } }
            .map { Banner(Severity.ADVISORY, it.header, it.description.takeIf { d -> d.isNotBlank() && d != it.header }) }
            .toList()
        return (pertinent + agencyWide).distinct()
    }

    fun banners(alerts: List<TransitAlert>, stops: List<StopConfig>, now: Instant): List<Banner> =
        alerts.asSequence()
            .filter { it.isActive(now) }
            .mapNotNull { alert ->
                val hit = stops.asSequence().mapNotNull { stop -> alert.entities.firstOrNull { matches(it, stop) }?.let { stop to it } }.firstOrNull()
                    ?: return@mapNotNull null
                val (stop, entity) = hit
                val badge = entity.route ?: alert.entities.firstOrNull { e -> e.route != null && stop.lines.any { it.equals(e.route, ignoreCase = true) } }?.route
                Banner(
                    severity = Severity.WARNING,
                    title = alert.header,
                    detail = alert.description.takeIf { it.isNotBlank() && it != alert.header },
                    badge = badge,
                )
            }
            .distinct()
            .toList()

    /**
     * A stop-level entity matches your stop number. A route-wide entity (no stop) matches only stops
     * where you chose that line; with "all lines" we can't tell which routes you take. Agency-wide
     * notices are too broad for a door board and never match.
     */
    private fun matches(e: InformedEntity, stop: StopConfig): Boolean {
        if (e.agency != null && !e.agency.equals(stop.agency, ignoreCase = true)) return false
        return when {
            e.stop != null -> e.stop == stop.stopCode
            e.route != null -> stop.lines.any { it.equals(e.route, ignoreCase = true) }
            else -> false
        }
    }
}

data class BartAdvisory(val id: String, val station: String, val type: String, val description: String)

/** Parses BART `bsa.aspx?cmd=bsa&json=y`. BART only publishes system-wide advisories. */
object BartAdvisoryParser {
    fun parse(body: String): List<BartAdvisory> {
        val root = parseTree(body).obj("root") ?: throw ParseException("no root")
        return root.listAt("bsa").mapNotNull { a ->
            val description = cdata(a, "description")
            if (description.isBlank() || NOTHING.containsMatchIn(description)) return@mapNotNull null
            BartAdvisory(a.str("@id").orEmpty(), a.str("station").orEmpty(), a.str("type").orEmpty(), description)
        }
    }

    /**
     * BART's "nothing to report" entry, worded variously: "No delays reported.", "No advisories issued.",
     * "No advisories found.". Only at the start, so a real advisory that mentions "no trains" is kept.
     */
    private val NOTHING = Regex("^\\s*no\\s+(delays?|advisor(y|ies))\\b", RegexOption.IGNORE_CASE)

    private fun cdata(o: JsonElement, key: String): String =
        ((o as? JsonObject)?.get(key) as? JsonPrimitive)?.content?.trim()
            ?: o.obj(key).str("#cdata-section").orEmpty().trim()
}

object BartAdvisories {
    /** For the BART card's ⓘ: emergencies and your-station advisories first. */
    fun forCard(advisories: List<BartAdvisory>, bart: BartConfig): List<Banner> = advisories.map { a ->
        val serious = a.type.equals("EMERGENCY", ignoreCase = true) || a.station.equals(bart.station, ignoreCase = true)
        Banner(if (serious) Severity.WARNING else Severity.ADVISORY, a.description)
    }.sortedBy { it.severity.ordinal }

    /** Amber for system-wide delays; red for emergencies or advisories naming your station. */
    fun banners(advisories: List<BartAdvisory>, bart: BartConfig?): List<Banner> {
        if (bart == null) return emptyList()
        return advisories.map { a ->
            val serious = a.type.equals("EMERGENCY", ignoreCase = true) || a.station.equals(bart.station, ignoreCase = true)
            Banner(if (serious) Severity.WARNING else Severity.ADVISORY, "BART: ${a.description}")
        }
    }
}
