package doorboard.core.bart

/**
 * BART sometimes reports a train's line colour as WHITE (#ffffff), seemingly when the train isn't
 * assigned to its regular line (seen on delayed trains). Drawn as-is, it shows as a white time and
 * an extra legend entry for a destination that already has a colour. Such a train takes, in order:
 * the usual colour recorded for that destination at this station ([BartColourHistory]); the most
 * common colour of other trains to the same destination and direction in this response; or no
 * colour (drawn grey).
 */
object BartColours {
    fun isWhite(hex: String?) = hex?.trim()?.lowercase() in setOf("#ffffff", "#fff", "ffffff")

    fun resolve(
        estimates: List<BartEstimate>,
        usual: (direction: String, destination: String) -> String? = { _, _ -> null },
    ): List<BartEstimate> {
        if (estimates.none { isWhite(it.hexColor) }) return estimates
        val key = { e: BartEstimate -> e.direction.lowercase() to e.abbreviation.ifBlank { e.destination }.lowercase() }
        val inResponse = estimates.filter { it.hexColor != null && !isWhite(it.hexColor) }
            .groupBy(key)
            .mapValues { (_, es) -> es.groupingBy { it.hexColor!!.lowercase() }.eachCount().maxBy { it.value }.key }
        return estimates.map { e ->
            if (!isWhite(e.hexColor)) e
            else e.copy(hexColor = usual(e.direction, e.abbreviation.ifBlank { e.destination }) ?: inResponse[key(e)])
        }
    }
}
