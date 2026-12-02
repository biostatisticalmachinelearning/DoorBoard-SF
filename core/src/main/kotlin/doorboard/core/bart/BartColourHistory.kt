package doorboard.core.bart

import doorboard.core.net.DoorJson
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/** One train's line colour and when it was expected to leave. */
@Serializable
data class TrainColour(val hex: String, val departsAtMillis: Long)

/**
 * The line colours of the last [KEEP] trains seen per station, direction and destination, so a train
 * that BART reports as WHITE can be painted the colour that destination usually has.
 *
 * BART's departures carry no train IDs and the board refreshes every minute, so sightings with the
 * same colour leaving within [SAME_TRAIN] of each other count as one train (trains on one line are
 * normally 10+ minutes apart). White trains are never recorded.
 */
@Serializable
data class BartColourHistory(val stations: Map<String, Map<String, List<TrainColour>>> = emptyMap()) {

    fun trains(station: String, direction: String, destination: String): List<TrainColour> =
        stations[station.uppercase()]?.get(key(direction, destination)).orEmpty()

    /** The most common colour of the recorded trains (ties: the one seen most recently), or null. */
    fun usualColour(station: String, direction: String, destination: String): String? {
        val trains = trains(station, direction, destination)
        if (trains.isEmpty()) return null
        val counts = trains.groupingBy { it.hex }.eachCount()
        val best = counts.values.max()
        return trains.last { counts[it.hex] == best }.hex
    }

    fun observe(station: String, etd: BartEtd, fetchedAt: Instant): BartColourHistory {
        val st = station.uppercase()
        val byKey = stations[st].orEmpty().toMutableMap()
        for (e in etd.estimates) {
            val hex = e.hexColor?.trim()?.lowercase() ?: continue
            if (BartColours.isWhite(hex)) continue
            val k = key(e.direction, e.abbreviation.ifBlank { e.destination })
            val departs = fetchedAt.toEpochMilli() + e.minutes * 60_000L
            val list = byKey[k].orEmpty().toMutableList()
            val same = list.indexOfLast { it.hex == hex && abs(it.departsAtMillis - departs) <= SAME_TRAIN.toMillis() }
            if (same >= 0) list[same] = TrainColour(hex, departs) else list += TrainColour(hex, departs)
            byKey[k] = list.takeLast(KEEP)
        }
        return copy(stations = stations + (st to byKey))
    }

    fun encode(): String = DoorJson.encodeToString(serializer(), this)

    companion object {
        const val KEEP = 12
        val SAME_TRAIN: Duration = Duration.ofMinutes(3)
        private fun key(direction: String, destination: String) = "${direction.lowercase()}|${destination.uppercase()}"

        fun decode(text: String?): BartColourHistory =
            text?.let { runCatching { DoorJson.decodeFromString(serializer(), it) }.getOrNull() } ?: BartColourHistory()
    }
}

interface BartColourStore {
    suspend fun load(): BartColourHistory
    suspend fun save(history: BartColourHistory)
}

class InMemoryBartColourStore : BartColourStore {
    var history = BartColourHistory()
        private set
    override suspend fun load() = history
    override suspend fun save(history: BartColourHistory) { this.history = history }
}
