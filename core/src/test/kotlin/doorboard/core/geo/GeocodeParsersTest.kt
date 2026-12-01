package doorboard.core.geo

import doorboard.core.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeocodeParsersTest {
    @Test fun `census address match`() {
        val r = CensusGeocodeParser.parse(Fixtures.read("census/geocode_city_hall.json"))
        assertEquals(1, r.size)
        assertEquals("1 DR CARLTON P GOODLETT PL, SAN FRANCISCO, CA, 94102", r.single().label)
        assertEquals(37.778536095745, r.single().latitude, 1e-9)
        assertEquals(-122.41831039539, r.single().longitude, 1e-9)
    }

    @Test fun `census with no match`() {
        assertTrue(CensusGeocodeParser.parse("""{"result":{"input":{},"addressMatches":[]}}""").isEmpty())
    }

    @Test fun `open-meteo place search labels with region and country`() {
        val r = OpenMeteoGeocodeParser.parse(Fixtures.read("openmeteo/geocode_name.json"))
        assertTrue(r.isNotEmpty())
        assertEquals("San Francisco, California, US", r.first().label)
        assertEquals(37.77493, r.first().latitude, 1e-6)
    }

    @Test fun `open-meteo with no results`() = assertTrue(OpenMeteoGeocodeParser.parse("""{"generationtime_ms":0.1}""").isEmpty())
}
