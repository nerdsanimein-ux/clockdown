package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Amizone's attendance pages and the arithmetic. Runs on the JVM and on the iPhone simulator. */
class AttendanceCoreTest {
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

    // ---- parsing

    @Test fun listPageGivesCountsIdsAndNotTracked() {
        val c = AttendanceParse.courses(listPage)
        assertEquals(listOf("AB101", "CD202", "EF303"), c.map { it.code })
        assertEquals("ADVANCED EXAMPLES", c[1].name) // runs of spaces collapsed
        assertEquals(18, c[0].attended); assertEquals(24, c[0].total)
        assertEquals("11", c[0].cid); assertEquals("21", c[0].sgid)
        assertTrue(c[0].tracked)
        assertFalse(c[2].tracked) // "NA"
        assertNull(c[2].cid)
    }

    @Test fun historyCountsDoublePeriodsAndMarksOd() {
        val r = AttendanceParse.history(historyPage)
        assertEquals(3, r.size) // the Total row is not a session
        assertEquals(LocalDate(2026, 9, 3), r[0].date) // newest first
        assertEquals(Mark.OD, r[0].mark) // counts as present, labelled OD
        val double = r.first { it.date == LocalDate(2026, 8, 27) }
        assertEquals(2, double.present) // a double period is worth 2, one row
        assertEquals(listOf("09:30-10:25", "10:26-11:20"), double.slots)
        assertEquals(Mark.ABSENT, r.last().mark)
        // Counting by columns (not rows) reproduces the page's own total.
        assertEquals(3, r.sumOf { it.present }); assertEquals(1, r.sumOf { it.absent })
    }

    @Test fun anUnrecognisedPageIsAFormatFailureNotEmptyNumbers() {
        for (bad in listOf("<html>nothing here</html>", "", listPage.replace("18/24 (75.00)", "lots"), listPage.replace("18/24", "30/24"))) {
            try { AttendanceParse.courses(bad); fail("should not parse: ${bad.take(30)}") } catch (e: AttendanceParse.AttendanceFormatException) { assertEquals("list-format", e.kind) }
        }
        try { AttendanceParse.history("<html>moved</html>"); fail() } catch (e: AttendanceParse.AttendanceFormatException) { assertEquals("history-format", e.kind) }
        try { AttendanceParse.history(historyPage.replace("[14:01-14:55]", "[x]").replace("> 0 <", "> two <")); fail() } catch (e: AttendanceParse.AttendanceFormatException) { assertEquals("history-format", e.kind) }
    }

    @Test fun gwaliorsFlexiCoursesPageIsRead() {
        val c = AttendanceParse.courses(flexiPage)
        assertEquals(listOf("AB143", "CD111"), c.map { it.code })
        assertEquals("INTRODUCTORY EXAMPLES", c[1].name) // "Subject Name" on a group subject
        assertEquals(36, c[0].attended); assertEquals(39, c[0].total)
        assertEquals("/Academics/FlaxiCourses/_Attendance" to mapOf("id" to "1000001"), AttendanceParse.historyRequest(c[0]))
        assertEquals("/Academics/FlaxiCourses/_AttendanceDetailsFlaxi" to mapOf("cid" to "2001", "sgid" to "7001"), AttendanceParse.historyRequest(c[1]))
        assertEquals("/Academics/MyCourses/_Attendancefoo" to mapOf("cid" to "11", "sgid" to "21"), AttendanceParse.historyRequest(AttendanceParse.courses(listPage)[0]))
    }

    @Test fun gwaliorsHistoryWithItsStrayQuotesIsRead() {
        val total = """<tr> <td data-title="Sno"> 0 </td> <td data-title="Date Of Class"> </td> <td data-title="Timings Of Class''"> Total </td> <td data-title="Present"> 3 </td> <td data-title="Absent"> 1 </td> <td data-title="Remarks"> 75.00 <br /> </td> </tr>"""
        val page = historyPage.replace("data-title=\"Timings Of Class\"", "data-title=\"Timings Of Class''\"").replace("</table>", "$total</table>")
        val r = AttendanceParse.history(page)
        assertEquals(3, r.size) // the Total row is not a class
        assertEquals(listOf("09:30-10:25", "10:26-11:20"), r.first { it.date == LocalDate(2026, 8, 27) }.slots)
    }

    @Test fun aCourseWithNoRecordAtAllIsEmptyNotAFailure() {
        assertEquals(0, AttendanceParse.history("<h1> Record Not Exit </h1>").size)
    }

    // ---- the arithmetic

    @Test fun zonesMatchAmizonesChart() {
        // Green is ABOVE 85, yellow is 75 to 85 (both ends in), red is below 75.
        assertEquals(Zone.GREEN, AttMath.zone(86, 100, 85, 75))
        assertEquals(Zone.YELLOW, AttMath.zone(85, 100, 85, 75)) // exactly 85 is not above it
        assertEquals(Zone.YELLOW, AttMath.zone(75, 100, 85, 75)) // exactly 75 is the minimum, so not red
        assertEquals(Zone.RED, AttMath.zone(74, 100, 85, 75))
        assertEquals(Zone.YELLOW, AttMath.zone(18, 24, 85, 75)) // 75.0%
        assertEquals(Zone.RED, AttMath.zone(13, 20, 85, 75)) // 65%
    }

    @Test fun classesNeededAndSpare() {
        // 13/20 = 65%: need x with (13+x)/(20+x) >= 0.75  ->  x = 8  (21/28 = 0.75)
        assertEquals(8, AttMath.toReach(13, 20, 75))
        assertEquals(0, AttMath.toReach(18, 24, 75))
        // 4/8 = 50%: to 80%: (4+x)/(8+x) >= 0.8 -> x = 12 (16/20)
        assertEquals(12, AttMath.toReach(4, 8, 80))
        // 22/23 can miss floor((2200 - 75*23)/75) = 6; 18/24 can miss 0; 20/24 -> floor((2000-1800)/75) = 2
        assertEquals(6, AttMath.canMiss(22, 23, 75)); assertEquals(0, AttMath.canMiss(18, 24, 75)); assertEquals(2, AttMath.canMiss(20, 24, 75))
        // The answers really do land on the right side of the line.
        for (a in 0..30) for (t in a..40) if (t > 0) {
            val x = AttMath.toReach(a, t, 75)
            assertTrue((a + x) * 100 >= 75 * (t + x))
            if (x > 0) assertFalse((a + x - 1) * 100 >= 75 * (t + x - 1))
            if (a * 100 >= 75 * t) {
                val m = AttMath.canMiss(a, t, 75)
                assertTrue(a * 100 >= 75 * (t + m))
                assertFalse(a * 100 >= 75 * (t + m + 1))
            }
        }
    }

    @Test fun percentIsNeverRoundedUpOverALine() {
        assertEquals("74.9", AttMath.percent(749, 1000))
        assertEquals("74.9", AttMath.percent(7499, 10000)) // 74.99 shows as 74.9, not 75.0
        assertEquals("75.0", AttMath.percent(18, 24))
        assertEquals("–", AttMath.percent(0, 0))
    }

    @Test fun newSemesterWithNoCoursesIsNotAFormatChange() {
        // Amizone on 1 Jan 2027: the picker already shows semester 2, the table has its headers but no course rows.
        val empty = """<select id="CurrentSemesterInfo" onchange="getCourseDetails()"><option value="">Select Semester</option>
            <option selected="selected" value="2">2</option><option value="1">1</option></select>
            <table><thead><tr><th>Course Code</th><th>Course Name</th><th>Attendance</th></tr></thead><tbody></tbody></table>"""
        assertEquals("2", AttendanceParse.emptySemester(empty))
        assertNull(AttendanceParse.emptySemester(empty.replace("<tbody></tbody>", """<tbody><tr><td data-title="Course Code">CS101</td></tr></tbody>""")))
        assertNull(AttendanceParse.emptySemester("<html><form id=\"loginform\"></form></html>"))
    }
}
