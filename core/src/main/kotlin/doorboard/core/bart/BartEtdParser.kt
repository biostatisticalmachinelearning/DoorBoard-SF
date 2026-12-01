package doorboard.core.bart

import doorboard.core.net.listAt
import doorboard.core.net.obj
import doorboard.core.net.parseTree
import doorboard.core.net.str
import doorboard.core.net.ParseException

data class BartEstimate(
    val destination: String,
    val abbreviation: String,
    /** "North" or "South". */
    val direction: String,
    /** Minutes until departure; "Leaving" is 0. */
    val minutes: Int,
    val hexColor: String?,
    val platform: String?,
    val cars: Int?,
)

data class BartEtd(val stationName: String, val stationAbbr: String, val estimates: List<BartEstimate>)

/** Parses the BART legacy API `etd.aspx?cmd=etd&json=y` response. */
object BartEtdParser {
    fun parse(body: String): BartEtd {
        val root = parseTree(body).obj("root") ?: throw ParseException("no root")
        val station = root.listAt("station").firstOrNull() ?: throw ParseException("no station")
        val estimates = station.listAt("etd").flatMap { etd ->
            val destination = etd.str("destination").orEmpty()
            val abbr = etd.str("abbreviation").orEmpty()
            etd.listAt("estimate").mapNotNull { e ->
                if (e.str("cancelflag") == "1") return@mapNotNull null
                val raw = e.str("minutes") ?: return@mapNotNull null
                val minutes = if (raw.equals("Leaving", ignoreCase = true)) 0 else raw.toIntOrNull() ?: return@mapNotNull null
                BartEstimate(
                    destination = destination,
                    abbreviation = abbr,
                    direction = e.str("direction").orEmpty(),
                    minutes = minutes,
                    hexColor = e.str("hexcolor"),
                    platform = e.str("platform"),
                    cars = e.str("length")?.toIntOrNull(),
                )
            }
        }
        return BartEtd(station.str("name").orEmpty(), station.str("abbr").orEmpty(), estimates)
    }
}
