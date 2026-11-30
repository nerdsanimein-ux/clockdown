@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

// Text and time helpers for the shared screens. Dates are written in English, the way the app always shows them.

/** The phone's own time zone, for showing times. */
val here: TimeZone get() = TimeZone.currentSystemDefault()

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
fun todayHere(): LocalDate = Clock.System.todayIn(here)
fun localTime(millis: Long): LocalDateTime = Instant.fromEpochMilliseconds(millis).toLocalDateTime(here)

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "Fri 4 Dec". */
fun shortDay(d: LocalDate) = "${DAYS[d.dayOfWeek.ordinal]} ${d.day} ${MONTHS[d.month.ordinal]}"
/** "Fri 4". */
fun dayNum(d: LocalDate) = "${DAYS[d.dayOfWeek.ordinal]} ${d.day}"
/** "4 Dec". */
fun dayMonth(d: LocalDate) = "${d.day} ${MONTHS[d.month.ordinal]}"
/** "2:01 pm". */
fun clock(t: LocalDateTime): String {
    val h = (t.hour % 12).let { if (it == 0) 12 else it }
    return "$h:${t.minute.toString().padStart(2, '0')} ${if (t.hour < 12) "am" else "pm"}"
}

/** "11:41 am" or "26 Nov, 6:02 pm": when the numbers on screen were last confirmed. */
fun updatedText(millis: Long): String {
    if (millis == 0L) return "never"
    val at = localTime(millis)
    return (if (at.date == todayHere()) "" else dayMonth(at.date) + ", ") + clock(at)
}

private val SMALL_WORDS = setOf("and", "or", "of", "in", "on", "for", "to", "the", "a", "an", "at", "by", "with")
private val ROMAN = Regex("^(I|II|III|IV|V|VI|VII|VIII|IX|X)$")

/**
 * "GOAL SETTING AND TIME MANAGEMENT-I (VAC-III)" -> "Goal Setting and Time Management-I (VAC-III)".
 * Only ALL-CAPS text is converted (anything already mixed-case is left alone); Roman numerals and short tags
 * inside brackets keep their capitals.
 */
fun titleCase(s: String): String {
    if (s.any { it.isLowerCase() }) return s
    val out = StringBuilder()
    var depth = 0
    var first = true
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '(') depth++ else if (c == ')') depth = maxOf(0, depth - 1)
        if (!c.isLetter()) { out.append(c); i++; continue }
        var j = i
        while (j < s.length && s[j].isLetter()) j++
        val w = s.substring(i, j)
        out.append(
            when {
                ROMAN.matches(w) -> w
                depth > 0 && w.length <= 4 -> w
                !first && w.lowercase() in SMALL_WORDS -> w.lowercase()
                else -> w.lowercase().replaceFirstChar { it.uppercase() }
            },
        )
        first = false
        i = j
    }
    return out.toString()
}

