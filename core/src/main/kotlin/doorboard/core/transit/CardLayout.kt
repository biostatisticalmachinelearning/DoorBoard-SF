package doorboard.core.transit

import doorboard.core.model.DepartureGroup
import doorboard.core.model.TransitCard

/** Arranges transit cards to fit a small screen. */
object CardLayout {
    /**
     * Merges each pair of adjacent single-column cards that share a title and walk time
     * (typically the two directions at one corner) into one card with a column per direction.
     */
    fun mergeSameTitle(cards: List<TransitCard>): List<TransitCard> {
        val result = mutableListOf<TransitCard>()
        var i = 0
        while (i < cards.size) {
            val a = cards[i]
            val b = cards.getOrNull(i + 1)
            if (b != null && canMerge(a, b)) {
                result += merge(a, b)
                i += 2
            } else {
                result += a
                i += 1
            }
        }
        return result
    }

    private fun canMerge(a: TransitCard, b: TransitCard) =
        a.title == b.title && a.walkMinutes == b.walkMinutes && a.groups.size == 1 && b.groups.size == 1

    private fun merge(a: TransitCard, b: TransitCard) = TransitCard(
        id = "${a.id}+${b.id}",
        title = a.title,
        subtitle = null,
        walkMinutes = a.walkMinutes,
        groups = listOf(
            DepartureGroup(a.subtitle, a.groups.single().lines),
            DepartureGroup(b.subtitle, b.groups.single().lines),
        ),
        notice = listOfNotNull(a.notice, b.notice).distinct().joinToString(" · ").ifEmpty { null },
        fetchedAt = listOfNotNull(a.fetchedAt, b.fetchedAt).minOrNull(),
        isStale = a.isStale || b.isStale,
        alerts = (a.alerts + b.alerts).distinct(),
    )
}
