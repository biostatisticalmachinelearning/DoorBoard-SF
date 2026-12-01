package doorboard.core.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CutoutSplitTest {
    @Test fun `a centred waterdrop splits the strip around it`() {
        // A20e-like: 720 px wide, notch about 310..410 px, strip 58 px tall.
        val split = CutoutSplit.compute(screenWidth = 720, cutoutLeft = 310, cutoutRight = 410, cutoutTop = 0, cutoutBottom = 58)!!
        assertEquals(310, split.leftWidth)
        assertEquals(100, split.gap)
        assertEquals(310, split.rightWidth)
        assertEquals(58, split.height)
    }

    @Test fun `no cutout means no split`() = assertNull(CutoutSplit.compute(720, null, null, null, null))

    @Test fun `a cutout not on the top edge is ignored`() = assertNull(CutoutSplit.compute(720, 310, 410, 40, 98))

    @Test fun `a corner hole that leaves one side too narrow is ignored`() {
        assertNull(CutoutSplit.compute(720, 20, 90, 0, 58))
    }

    @Test fun `an off-centre punch hole still splits when both sides have room`() {
        val split = CutoutSplit.compute(1080, 700, 780, 0, 80)!!
        assertEquals(700, split.leftWidth)
        assertEquals(300, split.rightWidth)
    }
}
