package com.rishabh.clockdown

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.datetime.toJavaLocalDate

/** The holiday's date as java.time, for the screens below (Holiday itself is shared with the iPhone app). */
val Holiday.jdate: LocalDate get() = date.toJavaLocalDate()

/** The last synced holidays, kept in the ordinary prefs so they show offline. */
object HolidayStore {
    private const val KEY = "holidays"
    fun load(ctx: Context): List<Holiday> = try {
        val arr = JSONArray(ctx.prefs.getString(KEY, null) ?: "[]")
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { Holiday(kotlinx.datetime.LocalDate.parse(it.getString("d")), it.getString("n")) }
    } catch (e: Exception) { emptyList() }

    fun updatedAt(ctx: Context) = ctx.prefs.getLong("holidaysAt", 0)

    fun save(ctx: Context, list: List<Holiday>) {
        val json = JSONArray(list.map { JSONObject().put("d", it.date.toString()).put("n", it.name) })
        ctx.prefs.edit().putString(KEY, json.toString()).putLong("holidaysAt", System.currentTimeMillis()).apply()
    }

    fun clear(ctx: Context) { ctx.prefs.edit().remove(KEY).remove("holidaysAt").apply() }
}

/** Holidays ride along on the timetable sync: ONE extra request, at most every 6 hours (unless forced). Never touches the timetable. */
object HolidaySync {
    private const val GAP_MS = 6 * 3_600_000L

    /** Quietly keeps what it has on any failure: a dead sign-in is the timetable sync's business, not ours. */
    fun run(ctx: Context, cookies: String, ua: String, force: Boolean) {
        if (!force && System.currentTimeMillis() - HolidayStore.updatedAt(ctx) < GAP_MS) return
        try {
            val first = LocalDate.now(AMIZONE_ZONE).withDayOfMonth(1)
            val r = AmizoneSync.fetch("/Calendar/home/GetDiaryEvents", mapOf("start" to first.toString(), "end" to first.plusMonths(12).toString()), cookies, ua, xhr = true, json = true)
            if (SessionCheck.classify(r.code, r.contentType, r.body) != Verdict.OK) return
            HolidayStore.save(ctx, parseHolidays(SessionCheck.trimBody(r.body)))
        } catch (e: Exception) { /* offline or a changed format: the last synced holidays stay */ }
    }
}

/** "Today", "Tomorrow", "in 12 days". */
fun daysAwayText(from: LocalDate, to: LocalDate): String = when (val d = ChronoUnit.DAYS.between(from, to)) {
    0L -> "Today"; 1L -> "Tomorrow"; else -> "in $d days"
}

/** The next holiday from [today] on, for the Home card's one-liner. */
fun nextHoliday(list: List<Holiday>, today: LocalDate) = list.firstOrNull { !it.jdate.isBefore(today) }

// HolidaysCard (the Home card) is in the shared module: HomeScreen.kt.

// HolidaysScreen (the calendar and the list) is in the shared module too: HolidaysScreen.kt.
