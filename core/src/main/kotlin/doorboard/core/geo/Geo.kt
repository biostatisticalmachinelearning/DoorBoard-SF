package doorboard.core.geo

import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import doorboard.core.sf511.StopPrediction
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode

/** What the person typed into the weather location box. */
sealed interface LocationQuery {
    data class Coordinates(val latitude: Double, val longitude: Double) : LocationQuery
    /** A US street address, for the Census geocoder. */
    data class Address(val text: String) : LocationQuery
    /** A place name or postal code, for Open-Meteo's place search. */
    data class Place(val text: String) : LocationQuery
}

object LocationInput {
    private const val NUM = """(-?\d{1,3}(?:\.\d+)?)"""
    private val patterns = listOf(
        Regex("""@$NUM,\s*$NUM"""),                         // google.com/maps/@lat,lon,17z
        Regex("""[?&](?:q|ll|query)=$NUM,\s*$NUM"""),         // ?q=lat,lon  ?ll=lat,lon
        Regex("""^geo:$NUM,\s*$NUM"""),                       // geo:lat,lon
        Regex("""^$NUM\s*[, ]\s*$NUM$"""),                    // "lat, lon" or "lat lon"
    )
    private val streetAddress = Regex("""^\d+[A-Za-z]?\s+\S+.*""")

    fun classify(text: String): LocationQuery? {
        val t = text.trim()
        if (t.isEmpty()) return null
        for (p in patterns) {
            val m = p.find(t) ?: continue
            val lat = m.groupValues[1].toDouble()
            val lon = m.groupValues[2].toDouble()
            return if (lat in -90.0..90.0 && lon in -180.0..180.0) LocationQuery.Coordinates(lat, lon) else null
        }
        if (Regex("""^-?\d+(\.\d+)?\s*[, ]\s*-?\d+(\.\d+)?$""").matches(t)) return null
        return if (streetAddress.matches(t) && !t.all { it.isDigit() }) LocationQuery.Address(t) else LocationQuery.Place(t)
    }

    /**
     * The label saved with the weather location. Never keeps a street address: for an address
     * match it keeps only the city and state ("San Francisco, CA").
     */
    fun storedLabel(label: String): String {
        if (classify(label) is LocationQuery.Coordinates) return "Weather location"
        val parts = label.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "Weather location"
        val isAddress = parts.first().firstOrNull()?.isDigit() == true
        val kept = if (isAddress) parts.drop(1).take(2) else parts.take(2)
        return kept.joinToString(", ") { part -> if (part.length > 2 && part == part.uppercase()) titleCase(part) else part }
            .ifBlank { "Weather location" }
    }

    private fun titleCase(s: String) = s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    /** Two decimals is about 1 km: plenty for weather, and doesn't pinpoint a home. */
    fun round2(x: Double): Double = BigDecimal(x).setScale(2, RoundingMode.HALF_UP).toDouble()
}

data class GeocodeResult(val label: String, val latitude: Double, val longitude: Double)

private fun JsonObject.double(key: String): Double? = runCatching { this[key]?.jsonPrimitive?.doubleOrNull }.getOrNull()

/** US Census one-line address geocoder. */
object CensusGeocodeParser {
    fun parse(body: String): List<GeocodeResult> =
        parseTree(body).obj("result").listAt("addressMatches").mapNotNull { m ->
            val c = m.obj("coordinates") ?: return@mapNotNull null
            val lon = c.double("x") ?: return@mapNotNull null
            val lat = c.double("y") ?: return@mapNotNull null
            GeocodeResult(m.str("matchedAddress").orEmpty(), lat, lon)
        }
}

/** Open-Meteo place / postal-code search. */
object OpenMeteoGeocodeParser {
    fun parse(body: String): List<GeocodeResult> =
        parseTree(body).listAt("results").mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val lat = o.double("latitude") ?: return@mapNotNull null
            val lon = o.double("longitude") ?: return@mapNotNull null
            val label = listOfNotNull(r.str("name"), r.str("admin1"), r.str("country_code")).filter { it.isNotBlank() }.joinToString(", ")
            GeocodeResult(label, lat, lon)
        }
}

data class Operator(val id: String, val name: String)

/** 511 operators, for the agency picker: tracked public agencies only. */
object OperatorsParser {
    fun parse(body: String): List<Operator> =
        parseTree(body).let { root -> (root as? kotlinx.serialization.json.JsonArray) ?: root.listAt("Operators") }
            .filter { it.str("Monitored").equals("true", ignoreCase = true) }
            .mapNotNull { o ->
                val id = o.str("Id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (id.startsWith("5") || id == "RG") return@mapNotNull null
                Operator(id, o.str("ShortName")?.takeIf { it.isNotBlank() } ?: o.str("Name").orEmpty())
            }
            .sortedBy { it.name.lowercase() }
}

data class BartStation(val abbr: String, val name: String)

object BartStationsParser {
    fun parse(body: String): List<BartStation> =
        parseTree(body).obj("root").obj("stations").listAt("station").mapNotNull { s ->
            val abbr = s.str("abbr") ?: return@mapNotNull null
            BartStation(abbr, s.str("name").orEmpty())
        }
}

data class LineOption(val lineRef: String, val routeName: String, val destination: String)

/** What a live call to a stop tells us: its name and the lines currently serving it. */
data class StopLookup(val stopName: String?, val lines: List<LineOption>) {
    companion object {
        fun from(predictions: List<StopPrediction>): StopLookup {
            val lines = predictions.sortedBy { it.arrival }
                .distinctBy { it.lineRef }
                .map { LineOption(it.lineRef, it.routeName, it.destination) }
                .sortedWith(compareBy<LineOption>({ it.lineRef.takeWhile(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }, { it.lineRef }))
            return StopLookup(predictions.firstNotNullOfOrNull { it.stopName }, lines)
        }
    }
}
