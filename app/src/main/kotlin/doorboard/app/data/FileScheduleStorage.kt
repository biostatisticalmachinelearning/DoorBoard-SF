package doorboard.app.data

import doorboard.core.net.DoorJson
import doorboard.core.schedule.ScheduleStorage
import doorboard.core.schedule.StopSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Timetables cut to the user's stops, one small JSON file per agency in the app's private storage. */
class FileScheduleStorage(private val dir: File) : ScheduleStorage {
    private val serializer = ListSerializer(StopSchedule.serializer())
    private fun file(agency: String) = File(dir, "schedule-${agency.filter { it.isLetterOrDigit() }}.json")

    override suspend fun load(agency: String): List<StopSchedule> = withContext(Dispatchers.IO) {
        runCatching { DoorJson.decodeFromString(serializer, file(agency).readText()) }.getOrDefault(emptyList())
    }

    override suspend fun save(agency: String, schedules: List<StopSchedule>) = withContext(Dispatchers.IO) {
        val target = file(agency)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(DoorJson.encodeToString(serializer, schedules))
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        Unit
    }
}

/** Today's BART schedule for the station, as one small JSON file in the app's private storage. */
class FileBartScheduleStorage(private val dir: File) : doorboard.core.bart.BartScheduleStorage {
    private val file get() = File(dir, "bart-schedule.json")
    override suspend fun load(): doorboard.core.bart.BartStationSchedule? = withContext(Dispatchers.IO) {
        doorboard.core.bart.BartStationSchedule.decode(runCatching { file.readText() }.getOrNull())
    }
    override suspend fun save(schedule: doorboard.core.bart.BartStationSchedule) = withContext(Dispatchers.IO) {
        val tmp = File(dir, "bart-schedule.json.tmp")
        tmp.writeText(schedule.encode())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        Unit
    }
}
