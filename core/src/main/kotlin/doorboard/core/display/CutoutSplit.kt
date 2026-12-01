package doorboard.core.display

/**
 * How to lay the status line out around a camera cutout at the top of the screen: a left part,
 * the cutout gap, and a right part, all in pixels. Null when there's no top cutout, or when it
 * leaves either side under a quarter of the width (then the status line gets its own row).
 */
data class CutoutSplit(val leftWidth: Int, val gap: Int, val rightWidth: Int, val height: Int) {
    companion object {
        private const val MIN_SIDE_FRACTION = 0.25

        fun compute(screenWidth: Int, cutoutLeft: Int?, cutoutRight: Int?, cutoutTop: Int?, cutoutBottom: Int?): CutoutSplit? {
            if (cutoutLeft == null || cutoutRight == null || cutoutTop == null || cutoutBottom == null) return null
            if (cutoutTop > 0 || cutoutBottom <= 0 || cutoutRight <= cutoutLeft) return null
            val left = cutoutLeft.coerceAtLeast(0)
            val right = (screenWidth - cutoutRight).coerceAtLeast(0)
            val minSide = (screenWidth * MIN_SIDE_FRACTION).toInt()
            if (left < minSide || right < minSide) return null
            return CutoutSplit(left, cutoutRight - cutoutLeft, right, cutoutBottom)
        }
    }
}
