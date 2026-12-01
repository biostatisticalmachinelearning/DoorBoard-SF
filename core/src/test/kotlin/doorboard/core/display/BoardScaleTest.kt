package doorboard.core.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardScaleTest {
    @Test fun `the A20e reference screen is exactly 1`() {
        assertEquals(1f, BoardScale.factor(360f, 780f), 0f)
    }

    @Test fun `rounding and up to 3 percent larger snap to exactly 1`() {
        assertEquals(1f, BoardScale.factor(359.5f, 779.2f), 0f)
        assertEquals(1f, BoardScale.factor(370f, 800f), 0f)
    }

    @Test fun `a clearly smaller screen shrinks instead of snapping, so rows keep their room`() {
        val f = BoardScale.factor(353f, 765f)
        assertTrue(f < 1f)
        assertTrue(353f / f >= 359.9f)
    }

    @Test fun `a tall narrow big phone is limited by width`() {
        // 1440x3168 at 560 dpi ≈ 411 x 905 dp
        assertEquals(411f / 360f, BoardScale.factor(411f, 905f), 0.001f)
    }

    @Test fun `a wide tablet is limited by height`() {
        // 7-inch 600x1024 dp: width allows 1.67, height only 1.31
        assertEquals(1024f / 780f, BoardScale.factor(600f, 1024f), 0.001f)
    }

    @Test fun `the board always gets at least the reference width and height`() {
        listOf(600f to 1024f, 900f to 1440f, 411f to 905f, 800f to 1280f, 320f to 640f).forEach { (w, h) ->
            val f = BoardScale.factor(w, h)
            if (f >= BoardScale.MIN) {
                assertTrue("width for $w x $h", w / f >= 359.9f)
                assertTrue("height for $w x $h", h / f >= 779.9f)
            }
        }
    }

    @Test fun `small screens shrink, but not below the minimum`() {
        assertEquals(640f / 780f, BoardScale.factor(320f, 640f), 0.001f)
        assertEquals(568f / 780f, BoardScale.factor(320f, 568f), 0.001f)
        assertEquals(BoardScale.MIN, BoardScale.factor(150f, 300f), 0f)
    }

    @Test fun `without a notch strip the status line needs its own row, so the reference is taller`() {
        // Same big phone: with a notch it's limited by width, without one by the taller reference.
        val noNotch = BoardScale.factor(411f, 891f, referenceHeightDp = BoardScale.REFERENCE_HEIGHT_NO_NOTCH_DP)
        assertEquals(891f / 805f, noNotch, 0.001f)
        assertTrue(891f / noNotch >= 804.9f)
        // The A20e itself (which has the notch) stays exactly 1.
        assertEquals(1f, BoardScale.factor(360f, 780f, referenceHeightDp = BoardScale.REFERENCE_HEIGHT_DP), 0f)
    }

    @Test fun `huge screens are capped`() = assertEquals(BoardScale.MAX, BoardScale.factor(4000f, 8000f), 0f)

    @Test fun `the reference height follows the real notch strip`() {
        // A20e: 29 dp strip → 780 dp reference → exactly 1.
        assertEquals(780f, BoardScale.referenceHeightForStrip(29f), 0f)
        assertEquals(1f, BoardScale.factor(360f, 780f, BoardScale.referenceHeightForStrip(29f)), 0f)
        // A taller 48 dp notch needs more room, so the same screen shrinks slightly.
        val f = BoardScale.factor(360f, 780f, BoardScale.referenceHeightForStrip(48f))
        assertEquals(780f / 799f, f, 0.001f)
    }
}
