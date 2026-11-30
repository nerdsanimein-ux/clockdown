@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

// Amizone's calendar feed (GetDiaryEvents): classes and holidays. Shared by both apps.

/** Amizone's own time zone: every time it sends is Indian time. */
val AMIZONE_TZ: TimeZone = TimeZone.of("Asia/Kolkata")

private val feedTime = Regex("""(\d{4})/(\d{1,2})/(\d{1,2}) (\d{1,2}):(\d{2}):(\d{2}) ([AaPp][Mm])""")

/** "2026/10/06 09:30:00 AM", the feed's only time format. Throws on anything else. */
internal fun parseFeedTime(s: String): LocalDateTime {
    val m = feedTime.matchEntire(s.trim()) ?: throw IllegalArgumentException("bad time")
    val (y, mo, d, h, mi, sec, ampm) = m.destructured
    val h12 = h.toInt().also { require(it in 1..12) } % 12
    return LocalDateTime(y.toInt(), mo.toInt(), d.toInt(), if (ampm.uppercase() == "PM") h12 + 12 else h12, mi.toInt(), sec.toInt())
}

private fun rows(json: String) = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject }
private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.trim()?.ifBlank { null }
private fun JsonObject.req(key: String) = str(key) ?: throw IllegalArgumentException("missing $key")
/** The raw text, blank allowed (like org.json's getString). */
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content ?: throw IllegalArgumentException("missing $key")

/** Turns the GetDiaryEvents array into events sorted by start time. Throws on any malformed row. Holidays (sType "H", id 0) are not classes; see [parseHolidays]. */
fun parseClasses(json: String): List<Event> = rows(json).filter { it.str("sType") != "H" }.map { o ->
    val title = o.text("title")
    val given = o.str("CourseCode")
    val code = given ?: title.substringBefore(" - ")
    // Most campuses title a class "XY101 - NAME"; Gwalior's title is the name alone, which can itself hold " - " ("STUDIES - I").
    val name = if (given == null || title.startsWith("$given - ")) title.substringAfter(" - ", title) else title
    fun millis(key: String) = parseFeedTime(o.req(key)).toInstant(AMIZONE_TZ).toEpochMilliseconds()
    Event(
        name = name.replace(Regex("\\s+"), " ").trim(),
        startMillis = millis("start"),
        endMillis = millis("end"),
        alarmMinutes = 0,
        source = AMIZONE,
        amizoneId = (o["id"] as? JsonPrimitive ?: throw IllegalArgumentException("missing id")).long,
        courseCode = code,
        // FacultyName is HTML like "<b>Dr X (12345)</b> </br>Group/Sec - ..." at most campuses, plain "Dr X[12345],Dr Y[678]"
        // at Gwalior: keep just the names.
        faculty = o.str("FacultyName")?.let { Regex("<b>(.*?)</b>").find(it)?.groupValues?.get(1) ?: it.takeIf { '<' !in it } }
            ?.split(",")?.map { it.replace(Regex("\\s*[(\\[]\\d+[)\\]]\\s*$"), "").replace(Regex("\\s+"), " ").trim() }
            ?.filter { it.isNotEmpty() }?.joinToString(", ")?.ifBlank { null },
        room = o.str("RoomNo"),
        amizoneMark = markOf(o.str("AttndColor")),
    )
}.sortedBy { it.startMillis }

/**
 * The coloured dot Amizone's own timetable shows per class: green "#4FCC4F" present, red "#F00" absent; anything else
 * (blue "#3A87AD" = not marked yet, empty = not tracked) is null. Per class, so a double period with one absence is right.
 */
fun markOf(color: String?): String? = when (color?.trim()?.uppercase()) {
    "#4FCC4F" -> "P"
    "#F00", "#FF0000", "RED" -> "A"
    else -> null
}

/** One holiday as Amizone lists it (its calendar feed marks them sType "H"). */
data class Holiday(val date: LocalDate, val name: String)

/** The holidays in a GetDiaryEvents array, one per day (a multi-day entry is spread over its days), sorted. Throws on a malformed holiday row. */
fun parseHolidays(json: String): List<Holiday> = rows(json).filter { it.str("sType") == "H" }.flatMap { o ->
    val name = o.text("title").replace(Regex("\\s+"), " ").trim()
    val from = parseFeedTime(o.req("start")).date
    val to = parseFeedTime(o.req("end")).date.coerceIn(from, from.plus(DatePeriod(days = 30)))
    generateSequence(from) { it.plus(DatePeriod(days = 1)) }.takeWhile { it <= to }.map { Holiday(it, name) }.toList()
}.distinct().sortedWith(compareBy({ it.date }, { it.name }))
