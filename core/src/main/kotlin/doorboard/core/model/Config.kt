package doorboard.core.model

import kotlinx.serialization.Serializable

/** One configured stop. Entered by the person on the phone; never shipped in the code. */
@Serializable
data class StopConfig(
    val id: String,
    /** 511 operator id, e.g. "SF" for Muni, "AC" for AC Transit. */
    val agency: String,
    val stopCode: String,
    val title: String,
    val subtitle: String = "",
    /** Lines to show; empty means all lines at the stop. */
    val lines: List<String> = emptyList(),
    val walkMinutes: Int = 0,
)

@Serializable
data class BartConfig(
    /** BART station abbreviation, e.g. "EMBR". */
    val station: String,
    val stationName: String,
    val walkMinutes: Int = 0,
)
