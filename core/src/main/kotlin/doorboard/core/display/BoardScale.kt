package doorboard.core.display

/**
 * One uniform zoom for the board so bigger (or smaller) screens look like the reference phone
 * (360 × 780 dp, a Galaxy A20e), just larger. Taking the smaller of the width and height ratios
 * means the board always gets at least the reference width and height in its own units, so no
 * line can wrap that doesn't wrap on the reference phone; extra room only adds slack.
 */
object BoardScale {
    const val REFERENCE_WIDTH_DP = 360f
    const val REFERENCE_HEIGHT_DP = 780f
    /** Without a usable camera notch the status line takes its own row (about 25 dp more). */
    const val REFERENCE_HEIGHT_NO_NOTCH_DP = 805f
    /** The board below the status strip on the reference phone (780 − its 29 dp notch strip). */
    const val BODY_HEIGHT_DP = 751f
    const val MIN = 0.6f

    /** Reference height when the status line sits in a notch strip [stripDp] tall. */
    fun referenceHeightForStrip(stripDp: Float): Float = BODY_HEIGHT_DP + stripDp
    const val MAX = 3f
    /**
     * Scales from 0.995 to 1.03 become exactly 1, so the reference phone is never nudged by
     * rounding. Only a hair below 1 snaps up: a screen clearly smaller than the reference must
     * shrink, or its rows would have less room than the reference and could wrap.
     */
    private const val SNAP_BELOW = 0.005f
    private const val SNAP_ABOVE = 0.03f

    fun factor(widthDp: Float, heightDp: Float, referenceHeightDp: Float = REFERENCE_HEIGHT_DP): Float {
        val f = minOf(widthDp / REFERENCE_WIDTH_DP, heightDp / referenceHeightDp)
        if (f >= 1f - SNAP_BELOW && f <= 1f + SNAP_ABOVE) return 1f
        return f.coerceIn(MIN, MAX)
    }
}
