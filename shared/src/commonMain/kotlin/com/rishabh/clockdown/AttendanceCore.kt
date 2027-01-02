@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

// Attendance types, arithmetic and Amizone's attendance pages: shared by the Android and iPhone apps (pure, no platform calls).

enum class Zone { GREEN, YELLOW, RED }

/** What one class (or a group of back-to-back periods) is marked as. */
enum class Mark { PRESENT, ABSENT, OD }

/** What a timetable class shows on screen: marked, or not marked yet. */
enum class ClassMark { PRESENT, ABSENT, OD, NOT_MARKED }

/**
 * One row of Amizone's attendance history. Back-to-back periods of one course come as ONE row with several time slots and
 * a count above 1 (a double period is present = 2), so counts always come from [present] and [absent], never from rows.
 */
data class ClassRecord(val date: LocalDate, val slots: List<String>, val present: Int, val absent: Int, val od: Boolean) {
    val mark: Mark? get() = when {
        present > 0 -> if (od) Mark.OD else Mark.PRESENT
        absent > 0 -> Mark.ABSENT
        else -> null
    }
    val key get() = "$date ${slots.joinToString(",")}"
}

/**
 * [tracked] is false for a course Amizone shows "NA" for. [cid]/[sgid] are what the history page is asked for, and [via]
 * which history page (see [AttendanceParse.historyRequest]): campuses differ.
 */
data class CourseAtt(
    val code: String, val name: String, val cid: String?, val sgid: String?,
    val tracked: Boolean, val attended: Int, val total: Int, val records: List<ClassRecord>,
    val via: String = AttendanceParse.VIA_MY_COURSES,
)


data class AttSnapshot(val courses: List<CourseAtt>, val updatedAt: Long) {
    val counted get() = courses.filter { it.tracked && it.total > 0 }
    val attended get() = counted.sumOf { it.attended }
    val total get() = counted.sumOf { it.total }

    fun course(code: String?) = courses.firstOrNull { it.code.equals(code, ignoreCase = true) }

    /**
     * null = nothing to say (course not in the list, or not tracked). Today's class with no row yet is [ClassMark.NOT_MARKED].
     * Amizone's per-class timetable mark ([Event.amizoneMark]) wins: a history row covers back-to-back periods together
     * (present 1, absent 1 for a double period), so on its own it can't say WHICH period was missed.
     */
    fun markFor(e: Event): ClassMark? {
        val c = course(e.courseCode)?.takeIf { it.tracked } ?: return null
        val at = Instant.fromEpochMilliseconds(e.startMillis).toLocalDateTime(AMIZONE_TZ)
        val hhmm = at.hour.toString().padStart(2, '0') + ":" + at.minute.toString().padStart(2, '0')
        val r = c.records.firstOrNull { it.date == at.date && it.slots.any { s -> s.startsWith(hhmm) } }
        when (e.amizoneMark) {
            "A" -> return ClassMark.ABSENT
            "P" -> return if (r?.od == true) ClassMark.OD else ClassMark.PRESENT
        }
        if (r == null) return ClassMark.NOT_MARKED
        // A grouped row with both present and absent periods, and no per-class mark yet: don't guess.
        if (r.present > 0 && r.absent > 0 && r.slots.size > 1) return ClassMark.NOT_MARKED
        return when (r.mark) { Mark.PRESENT -> ClassMark.PRESENT; Mark.OD -> ClassMark.OD; Mark.ABSENT -> ClassMark.ABSENT; null -> ClassMark.NOT_MARKED }
    }
}

/** The arithmetic. Whole numbers only, so a course exactly on a threshold lands on the right side of it. */
object AttMath {
    /** Amizone's own chart: green is ABOVE [green], yellow is [yellow] up to and including [green], red is below [yellow]. */
    fun zone(attended: Int, total: Int, green: Int, yellow: Int): Zone = when {
        attended * 100 > green * total -> Zone.GREEN
        attended * 100 >= yellow * total -> Zone.YELLOW
        else -> Zone.RED
    }

    /** Classes to attend in a row to reach [pct]%. 0 when already there. [pct] must be below 100. */
    fun toReach(attended: Int, total: Int, pct: Int): Int {
        val gap = pct * total - 100 * attended
        return if (gap <= 0) 0 else (gap + (100 - pct) - 1) / (100 - pct)
    }

    /** Classes that can be missed while staying at or above [pct]%. */
    fun canMiss(attended: Int, total: Int, pct: Int): Int = ((100 * attended - pct * total) / pct).coerceAtLeast(0)

    /** Percent to one decimal, rounded DOWN so a course just under a line is never shown as being on it. */
    fun percent(attended: Int, total: Int): String =
        if (total == 0) "–" else (attended * 1000 / total).let { "${it / 10}.${it % 10}" } // both are whole numbers >= 0, so / rounds down
}

/** Reads Amizone's two attendance pages. Pure text in, data out; throws [AttendanceFormatException] on anything unexpected. */
object AttendanceParse {
    class AttendanceFormatException(val kind: String) : Exception(kind)

    const val LIST_MARKER = "data-title=\"Course Code\""
    const val HISTORY_MARKER = "Attendance Details"
    const val NO_RECORD = "Record Not Exit" // Amizone's own spelling: a course with no history at all

    private val selectedOption = Regex("<option[^>]*\\bselected\\b[^>]*>\\s*([^<]*?)\\s*</option>", RegexOption.IGNORE_CASE)

    /**
     * My Courses at the start of a semester: Amizone already shows the new semester in its picker, but hasn't listed its
     * courses yet, so there are no course rows. Returns the semester shown ("2", or "" if unreadable), or null when this
     * isn't that page. Not a format change: the app keeps last semester's numbers until the courses appear.
     */
    fun emptySemester(html: String): String? {
        if (html.contains(LIST_MARKER) || !html.contains("id=\"CurrentSemesterInfo\"")) return null
        return selectedOption.find(html)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: ""
    }

    // [\\s\\S] rather than DOT_MATCHES_ALL, which isn't available on iOS: matches across line breaks everywhere.
    private val rowRx = Regex("<tr[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
    private val cellRx = Regex("<td[^>]*data-title=\"([^\"]*)\"[^>]*>([\\s\\S]*?)</td>", RegexOption.IGNORE_CASE)
    private val tagRx = Regex("<[^>]*>")
    private val fraction = Regex("(\\d+)\\s*/\\s*(\\d+)")
    // Which history a course's Attendance button opens. Most campuses (Gurugram, Noida) have the My Courses page; Gwalior's
    // My Courses redirects to a "Flexi Courses" page, whose regular courses take one id and whose group subjects take two.
    const val VIA_MY_COURSES = "foo"
    const val VIA_FLEXI_ONE = "id"
    const val VIA_FLEXI_GROUP = "flaxi"
    private val ids = Regex("Fnattendance2\\('(\\d+)'\\s*,\\s*'(\\d+)'\\)")
    private val flexiGroupIds = Regex("FnattendanceFlaxi\\('(\\d+)'\\s*,\\s*'(\\d+)'\\)")
    private val flexiOneId = Regex("FnAttendance\\('(\\d+)'\\)")

    /** The address and query that the course's own Attendance button asks for. */
    fun historyRequest(c: CourseAtt): Pair<String, Map<String, String>> = when (c.via) {
        VIA_FLEXI_ONE -> "/Academics/FlaxiCourses/_Attendance" to mapOf("id" to c.cid.orEmpty())
        VIA_FLEXI_GROUP -> "/Academics/FlaxiCourses/_AttendanceDetailsFlaxi" to mapOf("cid" to c.cid.orEmpty(), "sgid" to c.sgid.orEmpty())
        else -> "/Academics/MyCourses/_Attendancefoo" to mapOf("cid" to c.cid.orEmpty(), "sgid" to c.sgid.orEmpty())
    }
    private val slotRx = Regex("\\[(\\d\\d:\\d\\d)-(\\d\\d:\\d\\d)\\]")

    private fun text(html: String) = tagRx.replace(html, " ").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
    // trimEnd('\''): Gwalior's history page has a stray data-title="Timings Of Class''".
    private fun cells(row: String) = cellRx.findAll(row).associate { it.groupValues[1].trim().trimEnd('\'').lowercase() to it.groupValues[2] }

    /** The My Courses page: one entry per course, history left empty for the caller to fill. */
    fun courses(html: String): List<CourseAtt> {
        val out = rowRx.findAll(html).map { it.groupValues[1] }.filter { it.contains(LIST_MARKER) }.map { row ->
            val c = cells(row)
            val code = text(c["course code"] ?: throw AttendanceFormatException("list-format"))
            val name = text(c["course name"] ?: c["subject name"] ?: throw AttendanceFormatException("list-format")) // a Flexi group subject: "Subject Name"
            val cell = c["attendance"] ?: throw AttendanceFormatException("list-format")
            val shown = text(cell)
            val f = fraction.find(shown)
            when {
                code.isEmpty() -> throw AttendanceFormatException("list-format")
                f != null -> {
                    val (a, t) = f.groupValues[1].toInt() to f.groupValues[2].toInt()
                    ids.find(cell)?.let { CourseAtt(code, name, it.groupValues[1], it.groupValues[2], true, a, t, emptyList()) }
                        ?: flexiGroupIds.find(cell)?.let { CourseAtt(code, name, it.groupValues[1], it.groupValues[2], true, a, t, emptyList(), VIA_FLEXI_GROUP) }
                        ?: flexiOneId.find(cell)?.let { CourseAtt(code, name, it.groupValues[1], null, true, a, t, emptyList(), VIA_FLEXI_ONE) }
                        ?: CourseAtt(code, name, null, null, true, a, t, emptyList())
                }
                // Amizone doesn't track this course ("NA"): shown as "Not tracked".
                shown.isEmpty() || shown.equals("NA", true) || shown.equals("N/A", true) || shown == "-" ->
                    CourseAtt(code, name, null, null, false, 0, 0, emptyList())
                else -> throw AttendanceFormatException("list-format")
            }
        }.toList()
        if (out.isEmpty() || out.any { it.tracked && it.attended > it.total }) throw AttendanceFormatException("list-format")
        return out
    }

    /** One course's history fragment. Newest first. */
    fun history(html: String): List<ClassRecord> {
        if (html.contains(NO_RECORD)) return emptyList()
        if (!html.contains(HISTORY_MARKER)) throw AttendanceFormatException("history-format")
        return try {
            rowRx.findAll(html).map { it.groupValues[1] }.filter { it.contains("data-title=\"Sno\"", true) }.map { cells(it) }
                // Gwalior's group subjects end with a "Total" row in the same columns (Sno 0, no date): not a class.
                .filterNot { text(it["timings of class"].orEmpty()).equals("Total", true) && text(it["date of class"].orEmpty()).isEmpty() }
                .map { c ->
                fun n(k: String) = text(c[k] ?: throw AttendanceFormatException("history-format")).toInt()
                ClassRecord(
                    date = text(c["date of class"] ?: throw AttendanceFormatException("history-format")).split("/").let { (d, m, y) -> LocalDate(y.toInt(), m.toInt(), d.toInt()) }, // dd/MM/yyyy
                    slots = slotRx.findAll(text(c["timings of class"].orEmpty())).map { it.groupValues[1] + "-" + it.groupValues[2] }.toList(),
                    present = n("present"), absent = n("absent"),
                    od = Regex("\\bOD\\b").containsMatchIn(text(c["remarks"].orEmpty())),
                )
            }.toList().sortedByDescending { it.date }
        } catch (e: AttendanceFormatException) { throw e } catch (e: Exception) { throw AttendanceFormatException("history-format") }
    }
}

/** What changed between two snapshots, for the two notifications. Pure. */
object AttendanceChanges {
    class MarkNote(val course: CourseAtt, val mark: Mark)
    class ZoneNote(val course: CourseAtt, val to: Zone)

    /** Rows that are new or changed, dated today or yesterday (a long-offline phone doesn't spray a week of old news). */
    fun marks(old: AttSnapshot, new: AttSnapshot, today: LocalDate): List<MarkNote> = new.courses.filter { it.tracked }.flatMap { c ->
        val before = old.course(c.code)?.records?.associate { it.key to it.mark }.orEmpty()
        c.records.filter { it.mark != null && it.date >= today.minus(1, DateTimeUnit.DAY) && before[it.key] != it.mark }
            // A double period with any absence is news about the absence, not "Marked present".
            .map { MarkNote(c, if (it.absent > 0) Mark.ABSENT else it.mark!!) }
    }

    /** Only drops: a subject that moved to a worse zone. */
    fun drops(old: AttSnapshot, new: AttSnapshot, target: Int, yellow: Int): List<ZoneNote> = new.courses.filter { it.tracked && it.total > 0 }.mapNotNull { c ->
        val o = old.course(c.code)?.takeIf { it.tracked && it.total > 0 } ?: return@mapNotNull null
        val zOld = AttMath.zone(o.attended, o.total, target, yellow)
        val zNew = AttMath.zone(c.attended, c.total, target, yellow)
        if (zNew.ordinal > zOld.ordinal) ZoneNote(c, zNew) else null
    }
}
