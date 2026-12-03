package com.rishabh.clockdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.datetime.toKotlinLocalDate

class AttendanceTest {
    // ---- the two pages, shaped like Amizone's (every name, code and number here is invented)

    private fun courseRow(code: String, name: String, attendance: String) = """
        <tr>
          <td data-title="Course Code">
            $code
          </td>
          <td data-title="Course Name">
            $name
          </td>
          <td data-title="Type">Core<br> [Group Name: X]</td>
          <td data-title="Session Plan"><button onclick="FnShow('1','2')">View</button></td>
          <td data-title="Attendance">
            $attendance
          </td>
          <td data-title="Internal Asses."></td>
        </tr>"""

    private fun btn(cid: String, sgid: String, shown: String) =
        """<button onclick="Fnattendance2('$cid','$sgid')" class="btn"><i class="ace-icon">$shown</i></button>"""

    private val listPage = """<html><table>
        <thead><tr><th>Course Code</th></tr></thead>
        ${courseRow("AB101", "INTRO TO SAMPLES", btn("11", "21", "18/24 (75.00)"))}
        ${courseRow("CD202", "ADVANCED   EXAMPLES", btn("12", "22", "13/20 (65.00)"))}
        ${courseRow("EF303", "UNTRACKED COURSE", "NA")}
        </table></html>"""

    private fun histRow(n: Int, date: String, time: String, p: Int, a: Int, remarks: String = "") = """
        <tr>
          <td data-title="Sno"> $n </td>
          <td data-title="Date Of Class"> $date </td>
          <td data-title="Timings Of Class"> $time </td>
          <td data-title="present"> $p </td>
          <td data-title="Absent"> $a </td>
          <td data-title="Remarks"> $remarks </td>
          <td data-title="Class Video"></td>
        </tr>"""

    private val historyPage = """<div><h1> Attendance Details : </h1><table>
        <thead class="cf"><tr><th>SNo</th><th>Date Of Class</th></tr></thead>
        ${histRow(1, "20/08/2026", "[14:01-14:55]", 0, 1)}
        ${histRow(2, "27/08/2026", "[09:30-10:25][10:26-11:20]", 2, 0)}
        ${histRow(3, "03/09/2026", "[14:01-14:55]", 1, 0, "OD marked as present")}
        <tr><td></td><td></td><td data-title="Total"> Total Attendance </td><td data-title="present"> 3 </td><td data-title="Absent"> 1 </td><td data-title="Remarks"> 75.00 </td></tr>
        </table></div>"""


    // ---- Gwalior: My Courses redirects to "Flexi Courses", shaped like the real page (names and numbers invented)

    private val flexiPage = """<table><thead class="cf"><tr><th>Course Code</th><th>Course Name</th></tr></thead><tbody>
        <tr> <td data-title="Course Code">AB143</td> <td data-title="Course Name">SAMPLE SCIENCE – I</td> <td data-title="Type">Compulsory</td>
        <td data-title="Session Plans"><button onclick="FnShowothercampus('1000001')" class="btn">View</button></td>
        <td data-title="Attendance"><button onclick="FnAttendance('1000001')"class="btn-xs btn btn-purple btn-block"><i class="ace-icon">36/39 (92.31)</i> </button> </td> </tr>
        </tbody></table><table><tbody>
        <tr> <td data-title="Group Name">Psychology</td> <td data-title="Course Code">CD111</td> <td data-title="Subject Name">INTRODUCTORY EXAMPLES</td>
        <td data-title="Type">Compulsory</td> <td data-title="Credit">4.00</td>
        <td data-title="Session Plans"><button onclick="FnShowothercampuss('2001','7001')" class="btn">View</button></td>
        <td data-title="Attendance"><button onclick="FnattendanceFlaxi('2001','7001')" class="btn-xs btn btn-purple "><i class="ace-icon">37/42 (88.10)</i></button></td> </tr>
        </tbody></table>"""

    @Test fun flexiCoursesSurviveBeingSaved() {
        val c = AttendanceParse.courses(flexiPage)
        // Survives being saved: the next sync must ask the same page.
        val back = AttendanceStore.fromJson(AttendanceStore.toJson(AttSnapshot(c, 1)))
        assertEquals(c, back.courses)
    }


    @Test fun onlyARedirectWithinAcademicsIsFollowed() {
        assertEquals("/Academics/FlaxiCourses/", Reply(302, null, "", location = "/Academics/FlaxiCourses/").academicsRedirect())
        assertNull(Reply(302, null, "", location = "/Login/logout").academicsRedirect()) // signed out
        assertNull(Reply(302, null, "", location = "https://evil.example/Academics/x").academicsRedirect())
        assertNull(Reply(200, null, "", location = "/Academics/FlaxiCourses/").academicsRedirect())
    }


    // ---- today's classes

    private val ist = ZoneId.of("Asia/Kolkata")
    private fun event(code: String, date: LocalDate, hh: Int, mm: Int) =
        Event(name = "X", startMillis = date.atTime(hh, mm).atZone(ist).toInstant().toEpochMilli(), source = AMIZONE, courseCode = code)

    private val today = LocalDate.of(2026, 10, 6)
    private val snap = AttSnapshot(
        listOf(
            CourseAtt("AB101", "A", "1", "2", true, 3, 4, listOf(
                ClassRecord(today.toKotlinLocalDate(), listOf("09:30-10:25", "10:26-11:20"), 2, 0, false),
                ClassRecord(today.minusDays(7).toKotlinLocalDate(), listOf("14:01-14:55"), 0, 1, false),
            )),
            CourseAtt("EF303", "U", null, null, false, 0, 0, emptyList()),
        ),
        0,
    )

    @Test fun todaysClassesAreMarkedPresentAbsentOrNotMarkedYet() {
        // Both periods of the double row are present; the same course later today has no row yet.
        assertEquals(ClassMark.PRESENT, snap.markFor(event("AB101", today, 9, 30)))
        assertEquals(ClassMark.PRESENT, snap.markFor(event("AB101", today, 10, 26)))
        assertEquals(ClassMark.NOT_MARKED, snap.markFor(event("AB101", today, 14, 1)))
        assertEquals(ClassMark.ABSENT, snap.markFor(event("ab101", today.minusDays(7), 14, 1))) // course code case doesn't matter
        // Never "Absent" without a row, and nothing at all for a course Amizone doesn't track or doesn't list.
        assertNull(snap.markFor(event("EF303", today, 9, 30)))
        assertNull(snap.markFor(event("ZZ999", today, 9, 30)))
    }

    @Test fun aDoublePeriodWithOneAbsenceFollowsAmizonesPerClassMark() {
        // Amizone's history has ONE row for 09:30 + 10:26 with present 1, absent 1; its timetable dot says which was missed.
        val mixed = AttSnapshot(listOf(CourseAtt("AB101", "A", "1", "2", true, 1, 2, listOf(
            ClassRecord(today.toKotlinLocalDate(), listOf("09:30-10:25", "10:26-11:20"), 1, 1, false)))), 0)
        assertEquals(ClassMark.ABSENT, mixed.markFor(event("AB101", today, 9, 30).copy(amizoneMark = markOf("#F00"))))
        assertEquals(ClassMark.PRESENT, mixed.markFor(event("AB101", today, 10, 26).copy(amizoneMark = markOf("#4fcc4f"))))
        // Without the timetable's mark it can't tell which period was missed, so it doesn't claim "Present" for both.
        assertEquals(ClassMark.NOT_MARKED, mixed.markFor(event("AB101", today, 9, 30)))
        // Not marked yet (blue) or not tracked (empty) colours are no mark at all.
        assertNull(markOf("#3A87AD")); assertNull(markOf("")); assertNull(markOf(null))
        // The "marked" notification for that row is about the absence.
        val before = mixed.copy(courses = mixed.courses.map { it.copy(records = emptyList()) })
        assertEquals(Mark.ABSENT, AttendanceChanges.marks(before, mixed, today.toKotlinLocalDate()).single().mark)
    }

    // ---- notifications

    @Test fun markChangesAreOnlyNewOrChangedRecentRows() {
        val old = snap.copy(courses = snap.courses.map { if (it.code == "AB101") it.copy(records = it.records.drop(1)) else it })
        val n = AttendanceChanges.marks(old, snap, today.toKotlinLocalDate())
        assertEquals(1, n.size) // the new row dated today; the week-old row is not news
        assertEquals(Mark.PRESENT, n[0].mark)
        assertTrue(AttendanceChanges.marks(snap, snap, today.toKotlinLocalDate()).isEmpty())
    }

    @Test fun onlyDropsToAWorseZoneAreReported() {
        fun s(a: Int, t: Int) = AttSnapshot(listOf(CourseAtt("AB101", "A", null, null, true, a, t, emptyList())), 0)
        assertEquals(Zone.YELLOW, AttendanceChanges.drops(s(22, 24), s(22, 26), 85, 75).single().to) // 91.7 -> 84.6
        assertEquals(Zone.RED, AttendanceChanges.drops(s(18, 24), s(18, 25), 85, 75).single().to) // 75.0 -> 72.0
        assertTrue(AttendanceChanges.drops(s(13, 20), s(14, 22), 85, 75).isEmpty()) // red -> red
        assertTrue(AttendanceChanges.drops(s(13, 20), s(18, 22), 85, 75).isEmpty()) // improved
    }

    @Test fun snapshotSurvivesSaveAndLoad() {
        val back = AttendanceStore.fromJson(AttendanceStore.toJson(snap.copy(updatedAt = 42)))
        assertEquals(snap.copy(updatedAt = 42), back)
    }

    // ---- is the session still alive? (HTML replies, not just the timetable's JSON)

    @Test fun htmlRepliesAreClassifiedForTheSession() {
        val marker = arrayOf(AttendanceParse.LIST_MARKER)
        assertEquals(Verdict.OK, SessionCheck.classifyPage(200, listPage, marker))
        assertEquals(Verdict.EXPIRED, SessionCheck.classifyPage(302, "", marker)) // the portal sends the signed-out to its login page
        assertEquals(Verdict.EXPIRED, SessionCheck.classifyPage(401, "", marker))
        assertEquals(Verdict.EXPIRED, SessionCheck.classifyPage(200, """<form id="loginform"><input name="_UserName"></form>""", marker))
        assertEquals(Verdict.PROBLEM, SessionCheck.classifyPage(500, "<html>Error.</html>", marker)) // a server problem is not a dead sign-in
        assertEquals(Verdict.PROBLEM, SessionCheck.classifyPage(503, "", marker))
        assertNull(SessionCheck.classifyPage(200, "<html>a different page</html>", marker)) // page changed shape
    }

    @Test fun failureReportsSayWhereARedirectWentButNeverTheQuery() {
        assertEquals("302 /Login/logout", Reply(302, "text/html", "", location = "/Login/logout?ReturnUrl=%2fHome").shape())
        assertEquals("403", Reply(403, "text/html", "").shape())
    }
}
