package doorboard.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationInputTest {
    private fun coords(text: String) = LocationInput.classify(text) as? LocationQuery.Coordinates

    @Test fun `plain coordinates with comma or space`() {
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("37.7793, -122.4193"))
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("  37.7793 -122.4193 "))
    }

    @Test fun `map links`() {
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("https://www.google.com/maps/@37.7793,-122.4193,17z"))
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("https://maps.google.com/?q=37.7793,-122.4193"))
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("geo:37.7793,-122.4193"))
        assertEquals(LocationQuery.Coordinates(37.7793, -122.4193), coords("https://maps.apple.com/?ll=37.7793,-122.4193"))
    }

    @Test fun `out of range coordinates are rejected`() {
        assertNull(LocationInput.classify("95, 10"))
        assertNull(LocationInput.classify("37, 200"))
    }

    @Test fun `street addresses go to the address geocoder`() {
        assertEquals(LocationQuery.Address("1 Dr Carlton B Goodlett Pl, San Francisco"), LocationInput.classify("1 Dr Carlton B Goodlett Pl, San Francisco"))
        assertEquals(LocationQuery.Address("500 Main St"), LocationInput.classify("500 Main St"))
    }

    @Test fun `zip codes and names go to the place search`() {
        assertEquals(LocationQuery.Place("94102"), LocationInput.classify("94102"))
        assertEquals(LocationQuery.Place("Oakland"), LocationInput.classify(" Oakland "))
    }

    @Test fun `blank is nothing`() = assertNull(LocationInput.classify("   "))

    @Test fun `rounds to two decimals, about a kilometre`() {
        assertEquals(37.78, LocationInput.round2(37.77854), 0.0)
        assertEquals(-122.42, LocationInput.round2(-122.41831), 0.0)
        assertEquals(-122.4, LocationInput.round2(-122.40), 0.0)
    }
}

class StoredLabelTest {
    @Test fun `street addresses keep only the city`() {
        org.junit.Assert.assertEquals("San Francisco, CA", LocationInput.storedLabel("1 DR CARLTON P GOODLETT PL, SAN FRANCISCO, CA, 94102"))
    }

    @Test fun `place names keep their first two parts`() {
        org.junit.Assert.assertEquals("San Francisco, California", LocationInput.storedLabel("San Francisco, California, US"))
    }

    @Test fun `coordinates become a neutral label`() {
        org.junit.Assert.assertEquals("Weather location", LocationInput.storedLabel("37.7793, -122.4193"))
    }
}
