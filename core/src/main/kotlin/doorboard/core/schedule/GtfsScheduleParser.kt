package doorboard.core.schedule

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Instant
import java.util.zip.ZipInputStream

/**
 * Cuts the user's stops out of an agency's GTFS zip (511 `transit/datafeeds`; ~9 MB for Muni with a
 * ~94 MB stop_times.txt), reading it as a stream so memory stays small. Files may come in any order.
 * Stops are matched by GTFS stop_id (511's stop codes; for Muni they are equal) or by stop_code.
 */
object GtfsScheduleParser {
    private data class Trip(val route: String, val service: String)
    private data class Row(val stopId: String, val trip: String, val seconds: Int)

    fun parse(zip: InputStream, agency: String, stopCodes: Set<String>, fetchedAt: Instant): StopSchedule {
        val calendar = mutableMapOf<String, ScheduleService>()
        val exceptions = mutableListOf<Triple<String, Int, Boolean>>()
        val trips = mutableMapOf<String, Trip>()
        val shortNames = mutableMapOf<String, String>()
        val codeOf = mutableMapOf<String, String>() // stop_id -> the user's stop code
        val rows = mutableListOf<Row>()
        var feed = Triple(0, 99999999, "")

        ZipInputStream(zip).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                val reader = BufferedReader(InputStreamReader(z, Charsets.UTF_8), 1 shl 16)
                when (entry.name.substringAfterLast('/')) {
                    "calendar.txt" -> rows(reader) { r ->
                        val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday").joinToString("") { r[it] ?: "0" }
                        calendar[r["service_id"]!!] = ScheduleService(days, r["start_date"]!!.toInt(), r["end_date"]!!.toInt())
                    }
                    "calendar_dates.txt" -> rows(reader) { r -> exceptions += Triple(r["service_id"]!!, r["date"]!!.toInt(), r["exception_type"] == "1") }
                    "feed_info.txt" -> rows(reader) { r ->
                        feed = Triple(r["feed_start_date"]?.toIntOrNull() ?: 0, r["feed_end_date"]?.toIntOrNull() ?: 99999999, r["feed_version"].orEmpty())
                    }
                    "routes.txt" -> rows(reader) { r -> r["route_short_name"]?.takeIf { it.isNotBlank() }?.let { shortNames[r["route_id"]!!] = it } }
                    "trips.txt" -> rows(reader) { r -> trips[r["trip_id"]!!] = Trip(r["route_id"]!!, r["service_id"]!!) }
                    "stops.txt" -> rows(reader) { r ->
                        val id = r["stop_id"]!!
                        when {
                            id in stopCodes -> codeOf[id] = id
                            r["stop_code"] in stopCodes -> codeOf[id] = r["stop_code"]!!
                        }
                    }
                    "stop_times.txt" -> rows(reader) { r ->
                        if (r["pickup_type"] == "1") return@rows
                        val stop = r["stop_id"]!!
                        if (stop !in stopCodes && stop !in codeOf) return@rows
                        val time = (r["departure_time"] ?: r["arrival_time"])?.takeIf { it.isNotBlank() } ?: return@rows
                        rows += Row(stop, r["trip_id"]!!, seconds(time))
                    }
                }
            }
        }

        // Services that only appear in calendar_dates still count.
        for ((id, _, _) in exceptions) calendar.getOrPut(id) { ScheduleService("0000000", 0, 0) }
        val byService = exceptions.groupBy { it.first }
        val serviceIds = calendar.keys.sorted()
        val services = serviceIds.map { id ->
            val ex = byService[id].orEmpty()
            calendar[id]!!.copy(add = ex.filter { it.third }.map { it.second }.sorted(), remove = ex.filterNot { it.third }.map { it.second }.sorted())
        }
        val serviceIndex = serviceIds.withIndex().associate { (i, id) -> id to i }
        require(services.size < 4096) { "too many services to pack" }

        val departures = mutableMapOf<String, MutableSet<Int>>()
        for (row in rows) {
            val trip = trips[row.trip] ?: continue
            val svc = serviceIndex[trip.service] ?: continue
            val code = codeOf[row.stopId] ?: row.stopId
            val packed = (row.seconds shl 12) or svc
            val names = setOfNotNull(trip.route, shortNames[trip.route])
            for (name in names) departures.getOrPut(StopSchedule.key(code, name)) { sortedSetOf() } += packed
        }
        return StopSchedule(
            agency = agency,
            feedStart = feed.first,
            feedEnd = feed.second,
            feedVersion = feed.third,
            fetchedAtMillis = fetchedAt.toEpochMilli(),
            stopCodes = stopCodes.sorted(),
            services = services,
            departures = departures.mapValues { (_, v) -> v.sorted() },
        )
    }

    private fun seconds(t: String): Int {
        val p = t.trim().split(':')
        return p[0].toInt() * 3600 + p[1].toInt() * 60 + (p.getOrNull(2)?.toInt() ?: 0)
    }

    /** Calls [onRow] with each CSV row as header -> value. */
    private inline fun rows(reader: BufferedReader, onRow: (Map<String, String>) -> Unit) {
        val header = reader.readLine()?.removePrefix("﻿")?.let(::split) ?: return
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) continue
            val f = split(line)
            onRow(header.indices.associate { header[it] to (f.getOrNull(it) ?: "") })
        }
    }

    private fun split(line: String): List<String> {
        if ('"' !in line) return line.split(',')
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }
}
