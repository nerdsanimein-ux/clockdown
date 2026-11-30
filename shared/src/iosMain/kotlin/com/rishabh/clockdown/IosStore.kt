package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import platform.Foundation.NSUserDefaults

/**
 * What the iPhone app keeps between launches, in the app's own NSUserDefaults (as JSON). Timers, the timetable, attendance,
 * holidays and the Amizone session. Any problem reading one of them just means "nothing saved" for it.
 *
 * ponytail: the session cookie sits in NSUserDefaults for this first test build; move it to the Keychain before TestFlight.
 */
object IosStore {
    private val d get() = NSUserDefaults.standardUserDefaults

    private fun str(key: String) = d.stringForKey(key)
    private fun put(key: String, value: String?) { if (value == null) d.removeObjectForKey(key) else d.setObject(value, key) }

    // ---- the Amizone session
    var cookies: String?
        get() = str("cookies")
        set(v) = put("cookies", v)
    var userAgent: String?
        get() = str("ua")
        set(v) = put("ua", v)
    var expired: Boolean
        get() = d.boolForKey("expired")
        set(v) = d.setBool(v, "expired")
    var lastSync: Long
        get() = d.doubleForKey("lastSync").toLong()
        set(v) = d.setDouble(v.toDouble(), "lastSync")
    var attTarget: Int
        get() = d.integerForKey("attTarget").toInt().takeIf { it > 0 } ?: 75
        set(v) = d.setInteger(v.toLong(), "attTarget")

    fun signOut() {
        listOf("cookies", "ua", "expired", "lastSync", "attendance", "holidays").forEach { d.removeObjectForKey(it) }
        saveEvents(events().filter { it.source == MANUAL })
    }

    // ---- events (timers and classes)
    fun events(): List<Event> = try {
        str("events")?.let { Json.parseToJsonElement(it).jsonArray.map { e -> eventOf(e.jsonObject) } }.orEmpty()
    } catch (e: Exception) { emptyList() }

    fun saveEvents(list: List<Event>) = put("events", buildJsonArray { list.forEach { add(jsonOf(it)) } }.toString())

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
    private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull

    private fun jsonOf(e: Event) = buildJsonObject {
        put("id", e.id); put("name", e.name); put("start", e.startMillis); put("alarm", e.alarmMinutes); put("source", e.source)
        e.amizoneId?.let { put("aid", it) }; e.courseCode?.let { put("code", it) }; e.faculty?.let { put("faculty", it) }
        e.room?.let { put("room", it) }; e.endMillis?.let { put("end", it) }; e.emoji?.let { put("emoji", it) }
        e.colorIdx?.let { put("color", it) }; e.progressStyle?.let { put("progress", it) }; e.widgetStyle?.let { put("widget", it) }
        e.amizoneMark?.let { put("mark", it) }
    }

    private fun eventOf(o: JsonObject) = Event(
        id = o.i("id") ?: 0, name = o.s("name").orEmpty(), startMillis = o.l("start") ?: 0, alarmMinutes = o.i("alarm") ?: 0,
        source = o.s("source") ?: MANUAL, amizoneId = o.l("aid"), courseCode = o.s("code"), faculty = o.s("faculty"), room = o.s("room"),
        endMillis = o.l("end"), emoji = o.s("emoji"), colorIdx = o.i("color"), progressStyle = o.i("progress"), widgetStyle = o.s("widget"),
        amizoneMark = o.s("mark"),
    )

    // ---- attendance
    fun attendance(): AttSnapshot? = try {
        str("attendance")?.let { text ->
            val o = Json.parseToJsonElement(text).jsonObject
            AttSnapshot(
                o["courses"]!!.jsonArray.map { it.jsonObject }.map { c ->
                    CourseAtt(
                        c.s("code")!!, c.s("name")!!, c.s("cid"), c.s("sgid"), c.b("tracked") ?: true, c.i("a") ?: 0, c.i("t") ?: 0,
                        c["records"]!!.jsonArray.map { it.jsonObject }.map { r ->
                            ClassRecord(LocalDate.parse(r.s("d")!!), r["s"]!!.jsonArray.map { (it as JsonPrimitive).content }, r.i("p") ?: 0, r.i("x") ?: 0, r.b("od") ?: false)
                        },
                        c.s("via") ?: AttendanceParse.VIA_MY_COURSES,
                    )
                },
                o.l("at") ?: 0,
            )
        }
    } catch (e: Exception) { null }

    fun saveAttendance(s: AttSnapshot) = put("attendance", buildJsonObject {
        put("at", s.updatedAt)
        put("courses", buildJsonArray {
            s.courses.forEach { c ->
                add(buildJsonObject {
                    put("code", c.code); put("name", c.name); c.cid?.let { put("cid", it) }; c.sgid?.let { put("sgid", it) }
                    put("tracked", c.tracked); put("a", c.attended); put("t", c.total); put("via", c.via)
                    put("records", buildJsonArray {
                        c.records.forEach { r ->
                            add(buildJsonObject {
                                put("d", r.date.toString()); put("s", JsonArray(r.slots.map { JsonPrimitive(it) }))
                                put("p", r.present); put("x", r.absent); put("od", r.od)
                            })
                        }
                    })
                })
            }
        })
    }.toString())

    // ---- holidays
    fun holidays(): List<Holiday> = try {
        str("holidays")?.let { Json.parseToJsonElement(it).jsonArray.map { h -> h.jsonObject.let { o -> Holiday(LocalDate.parse(o.s("d")!!), o.s("n")!!) } } }.orEmpty()
    } catch (e: Exception) { emptyList() }

    fun saveHolidays(list: List<Holiday>) =
        put("holidays", buildJsonArray { list.forEach { h -> add(buildJsonObject { put("d", h.date.toString()); put("n", h.name) }) } }.toString())
}
