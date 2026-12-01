package doorboard.core

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

object Fixtures {
    /** Reads a fixture as UTF-8, keeping any byte-order mark exactly as served. */
    fun read(path: String): String {
        val stream = requireNotNull(javaClass.classLoader.getResourceAsStream("fixtures/$path")) { "missing fixture $path" }
        return stream.use { String(it.readBytes(), Charsets.UTF_8) }
    }
}

/** A clock the test moves by hand. */
class TestClock(var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = TestClock(now, zone)
    override fun instant(): Instant = now
    fun advanceSeconds(seconds: Long) { now = now.plusSeconds(seconds) }
}
