package doorboard.core.settings

import doorboard.core.model.BartConfig
import doorboard.core.model.StopConfig
import doorboard.core.model.UnitSystem
import doorboard.core.net.ParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {
    private val full = Settings(
        sf511Key = "secret-key",
        stops = listOf(StopConfig("a", "SF", "12345", "Main & 3rd", "Northbound", listOf("22"), 3)),
        bart = BartConfig("EMBR", "Embarcadero", 5),
        location = WeatherLocation(37.79, -122.40, "Downtown"),
        units = UnitSystem.METRIC,
        pinnedNote = "Keys!",
        setupComplete = true,
    )

    @Test fun `fresh settings need setup and contain nothing personal`() {
        val s = Settings()
        assertTrue(s.needsSetup)
        assertTrue(s.stops.isEmpty())
        assertEquals(null, s.bart)
        assertEquals(null, s.location)
        assertEquals("", s.sf511Key)
        assertEquals(Settings.PUBLIC_BART_KEY, s.bartKey)
    }

    @Test fun `demo mode skips setup`() = assertFalse(Settings(demoMode = true).needsSetup)

    @Test fun `round-trips through storage form`() {
        assertEquals(full, SettingsCodec.decodeStored(SettingsCodec.encodeStored(full)))
    }

    @Test fun `stored form tolerates unknown and missing fields`() {
        val s = SettingsCodec.decodeStored("""{"sf511Key":"k","futureField":42}""")
        assertEquals("k", s.sf511Key)
        assertEquals(12, s.hoursShown)
    }

    @Test fun `corrupt storage falls back to defaults`() = assertEquals(Settings(), SettingsCodec.decodeStored("{not json"))

    @Test fun `export leaves out the 511 key by default`() {
        val text = SettingsCodec.export(full, includeKey = false)
        assertFalse(text.contains("secret-key"))
        assertTrue(text.contains("doorboard-settings"))
        assertTrue(SettingsCodec.export(full, includeKey = true).contains("secret-key"))
    }

    @Test fun `import keeps the current key when the file has none`() {
        val text = SettingsCodec.export(full, includeKey = false)
        val imported = SettingsCodec.import(text, current = Settings(sf511Key = "phone-key"))
        assertEquals("phone-key", imported.sf511Key)
        assertEquals(full.stops, imported.stops)
        assertEquals(full.location, imported.location)
        assertTrue(imported.setupComplete)
    }

    @Test fun `import clamps silly values`() {
        val text = """{"format":"doorboard-settings","version":1,"settings":{"hoursShown":99,"rainJacketPercent":-5,
            "location":{"latitude":95.0,"longitude":-122.4,"label":"x"},
            "stops":[{"id":"a","agency":"SF","stopCode":"  ","title":"bad"},{"id":"b","agency":"SF","stopCode":"15643","title":"ok"}]}}"""
        val s = SettingsCodec.import(text, Settings())
        assertEquals(24, s.hoursShown)
        assertEquals(0, s.rainJacketPercent)
        assertEquals(null, s.location)
        assertEquals(listOf("b"), s.stops.map { it.id })
    }

    @Test fun `import rejects files that are not DoorBoard settings`() {
        assertThrows(ParseException::class.java) { SettingsCodec.import("""{"hello":1}""", Settings()) }
        assertThrows(ParseException::class.java) { SettingsCodec.import("nope", Settings()) }
    }
}
