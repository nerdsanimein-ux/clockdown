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
 * The sessions and the saved login are in the Keychain (IosKeychain), not here.
 */
object IosStore {
    private val d get() = NSUserDefaults.standardUserDefaults

    private fun str(key: String) = d.stringForKey(key)
    private fun put(key: String, value: String?) { if (value == null) d.removeObjectForKey(key) else d.setObject(value, key) }

    // ---- secrets: in the Keychain
    var cookies: String?
        get() = IosKeychain.get("cookies")
        set(v) = IosKeychain.set("cookies", v)
    var userAgent: String?
        get() = str("ua")
        set(v) = put("ua", v)
    /** The LMS (Moodle) session: its address, cookie and semester label. */
    var lmsBase: String?
        get() = str("lmsBase")
        set(v) = put("lmsBase", v)
    var lmsCookie: String?
        get() = IosKeychain.get("lmsCookie")
        set(v) = IosKeychain.set("lmsCookie", v)
    var lmsLabel: String?
        get() = str("lmsLabel")
        set(v) = put("lmsLabel", v)
    /** The saved Amizone login, for signing in again by itself. Only ever what the student typed on Amizone's page. */
    var loginId: String?
        get() = IosKeychain.get("loginId")
        set(v) = IosKeychain.set("loginId", v)
    var loginPassword: String?
        get() = IosKeychain.get("loginPw")
        set(v) = IosKeychain.set("loginPw", v)

    var expired: Boolean
        get() = d.boolForKey("expired")
        set(v) = d.setBool(v, "expired")
    var lastSync: Long
        get() = d.doubleForKey("lastSync").toLong()
        set(v) = d.setDouble(v.toDouble(), "lastSync")

    // ---- settings
    var attTarget: Int
        get() = d.integerForKey("attTarget").toInt().takeIf { it > 0 } ?: 75
        set(v) = d.setInteger(v.toLong(), "attTarget")
    /** Minutes before a class its reminder comes; 0 = no class reminders. */
    var classMinutes: Int
        get() = if (d.objectForKey("classMinutes") == null) 10 else d.integerForKey("classMinutes").toInt()
        set(v) = d.setInteger(v.toLong(), "classMinutes")
    /** Ring as a real alarm (AlarmKit, iOS 26) instead of a notification. */
    var loudAlarms: Boolean
        get() = d.objectForKey("loudAlarms") == null || d.boolForKey("loudAlarms")
        set(v) = d.setBool(v, "loudAlarms")
    var theme: String
        get() = str("theme") ?: "system"
        set(v) = put("theme", v)

    private fun flag(key: String) = d.objectForKey(key) == null || d.boolForKey(key) // all of these are on by default
    private fun optInt(key: String) = if (d.objectForKey(key) == null) null else d.integerForKey(key).toInt()
    private fun setOptInt(key: String, v: Int?) { if (v == null) d.removeObjectForKey(key) else d.setInteger(v.toLong(), key) }

    var classAlarms: Boolean
        get() = flag("classAlarms")
        set(v) = d.setBool(v, "classAlarms")
    /** The class default look (null = automatic), as on Android's Settings → Class timers. */
    var classColor: Int?
        get() = optInt("classColor")
        set(v) = setOptInt("classColor", v)
    var classProgress: Int?
        get() = optInt("classProgress")
        set(v) = setOptInt("classProgress", v)
    /** The colour lines: green above, yellow from. */
    var attGreen: Int
        get() = optInt("attGreen") ?: 85
        set(v) = d.setInteger(v.toLong(), "attGreen")
    var attYellow: Int
        get() = optInt("attYellow") ?: 75
        set(v) = d.setInteger(v.toLong(), "attYellow")
    var attNotifyMarks: Boolean
        get() = flag("attNotifyMarks")
        set(v) = d.setBool(v, "attNotifyMarks")
    var attNotifyZone: Boolean
        get() = flag("attNotifyZone")
        set(v) = d.setBool(v, "attNotifyZone")
    var attNotifyDontSkip: Boolean
        get() = flag("attNotifyDontSkip")
        set(v) = d.setBool(v, "attNotifyDontSkip")
    /** The class and timer alert sound, as on Android: chime, bell, pulse, marimba or rise. */
    var alertSound: String
        get() = str("alertSound")?.takeIf { it in ALERT_SOUNDS } ?: "chime"
        set(v) = put("alertSound", v)
    val alertSoundFile get() = "alarm_$alertSound.wav"
    var lmsReminders: Boolean
        get() = flag("lmsReminders")
        set(v) = d.setBool(v, "lmsReminders")

    /** Live rooms: the chat pass from the chat server, and whether the student agreed to the rooms notice. */
    var chatToken: String?
        get() = str("chatToken")
        set(v) = put("chatToken", v)
    var chatConsent: Boolean
        get() = d.boolForKey("chatConsent") // off until the student agrees (unlike the settings above)
        set(v) = d.setBool(v, "chatConsent")

    /** The student's Amizone profile (see IosProfile). */
    var profile: StudentProfile?
        get() = str("profile")?.let(Profile::fromJson)
        set(v) = put("profile", v?.let(Profile::toJson))

    /** Community: the campus the student picked, and the posts already shown or announced (null = never checked). */
    var communityCampus: String?
        get() = str("communityCampus")
        set(v) = put("communityCampus", v)
    var communitySeen: Set<String>?
        get() = str("communitySeen")?.split(',')?.filter { it.isNotEmpty() }?.toSet()
        set(v) = put("communitySeen", v?.joinToString(","))

    fun signOut() {
        listOf("ua", "expired", "lastSync", "attendance", "holidays", "lms", "lmsBase", "lmsLabel", "profile", "chatToken").forEach { d.removeObjectForKey(it) }
        cookies = null; lmsCookie = null
        saveEvents(events().filter { it.source == MANUAL })
    }

    fun forgetLogin() { loginId = null; loginPassword = null }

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

    // ---- snoozed alerts ("Snooze 5 min"), until they've rung
    class Snooze(val title: String, val body: String, val at: Long)

    fun snoozes(): List<Snooze> = try {
        str("snoozes")?.let { Json.parseToJsonElement(it).jsonArray.map { e -> e.jsonObject.let { o -> Snooze(o.s("t").orEmpty(), o.s("b").orEmpty(), o.l("at") ?: 0) } } }.orEmpty()
    } catch (e: Exception) { emptyList() }

    fun saveSnoozes(list: List<Snooze>) = put("snoozes", buildJsonArray { list.forEach { z -> add(buildJsonObject { put("t", z.title); put("b", z.body); put("at", z.at) }) } }.toString())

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

/** The alert sounds (files iosApp/iosApp/Sounds/alarm_<id>.wav, the same sounds as Android's res/raw). */
val ALERT_SOUNDS = listOf("chime", "bell", "pulse", "marimba", "rise")
