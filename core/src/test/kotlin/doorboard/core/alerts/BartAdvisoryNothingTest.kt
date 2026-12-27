package doorboard.core.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** BART sends one "advisory" saying there's nothing to report, in varying words; none of them is an advisory. */
class BartAdvisoryNothingTest {
    private fun bsa(text: String) = """{"root":{"bsa":[{"station":"","description":{"#cdata-section":"$text"},"sms_text":{"#cdata-section":"$text"}}]}}"""

    @Test fun `every 'nothing to report' wording is ignored`() {
        listOf("No delays reported.", "No advisories issued.", "No advisories found.", "No advisory at this time", "NO DELAYS REPORTED")
            .forEach { assertTrue(it, BartAdvisoryParser.parse(bsa(it)).isEmpty()) }
    }

    @Test fun `real advisories are kept, even ones that mention 'no'`() {
        val real = """{"root":{"bsa":[{"@id":"1","station":"BART","type":"DELAY","description":{"#cdata-section":"There is a 10-minute delay at 24th St. in the SFO direction. No trains to Millbrae."}}]}}"""
        assertEquals(1, BartAdvisoryParser.parse(real).size)
    }
}
