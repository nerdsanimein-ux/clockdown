@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** Amizone's timetable feed. Runs on the JVM and on the iPhone simulator. */
class TimetableTest {
    // Two rows shaped like the portal's response, deliberately unsorted. Every name, code and room here is invented.
    private val json = """
    [
      {"id":9000002,"title":"XY101 - INTRODUCTION TO SAMPLE STUDIES (LAB-II)","start":"2026/09/24 03:51:00 PM","end":"2026/09/24 04:45:00 PM",
       "CourseCode":"XY101","FacultyName":"<b>Dr Jane Doe  (12345)</b> </br>Group/Sec -  Example Group A ) ","RoomNo":"Block A - 101"},
      {"id":9000001,"title":"ZQ202 - ADVANCED EXAMPLE    PRACTICE","start":"2026/09/24 11:21:00 AM","end":"2026/09/24 12:15:00 PM",
       "CourseCode":"ZQ202","FacultyName":null,"RoomNo":""}
    ]"""

    @Test
    fun parsesSortsAndCleansSample() {
        val e = parseClasses(json)
        assertEquals(listOf(9000001L, 9000002L), e.map { it.amizoneId }) // sorted by start
        // 11:21 AM IST == 05:51 UTC
        assertEquals(Instant.parse("2026-09-24T05:51:00Z").toEpochMilliseconds(), e[0].startMillis)
        assertEquals(Instant.parse("2026-09-24T10:21:00Z").toEpochMilliseconds(), e[1].startMillis) // 03:51 PM
        assertEquals("ADVANCED EXAMPLE PRACTICE", e[0].name) // repeated spaces collapsed
        assertNull(e[0].faculty); assertNull(e[0].room)
        assertEquals("Dr Jane Doe", e[1].faculty)
        assertEquals("Block A - 101", e[1].room)
        assertEquals(AMIZONE, e[1].source)
    }

    @Test
    fun gwaliorsPlainTitlesAndFacultyAreRead() {
        // Gwalior: the title is the name alone (it can hold " - " itself), faculty is plain text with [id] or (id).
        val g = """[
          {"id":1,"title":"SAMPLE STUDIES - I","start":"2026/11/21 10:15:00 AM","end":"2026/11/21 11:10:00 AM","CourseCode":"EX142","sType":"C",
           "FacultyName":"Dr Jane Doe[300001]","RoomNo":"101","AttndColor":"#3a87ad","url":"","allDay":false},
          {"id":2,"title":"EXAMPLE LAB – I","start":"2026/11/21 01:15:00 PM","end":"2026/11/21 02:10:00 PM","CourseCode":"EX121","sType":"C",
           "FacultyName":"Dr Ann Roe[300002],Dr Bo Poe[300003]","RoomNo":"101","AttndColor":"#4FCC4F","url":"","allDay":false},
          {"id":3,"title":"MANAGER’S SAMPLE KIT","start":"2026/11/21 03:15:00 PM","end":"2026/11/21 04:10:00 PM","CourseCode":"EXAA1100","sType":"C",
           "FacultyName":"Dr Cy Loe (300004)","RoomNo":"D-511","AttndColor":"#f00","url":"","allDay":false}
        ]"""
        val e = parseClasses(g)
        assertEquals(listOf("SAMPLE STUDIES - I", "EXAMPLE LAB – I", "MANAGER’S SAMPLE KIT"), e.map { it.name })
        assertEquals(listOf("Dr Jane Doe", "Dr Ann Roe, Dr Bo Poe", "Dr Cy Loe"), e.map { it.faculty })
        assertEquals(listOf("EX142", "EX121", "EXAA1100"), e.map { it.courseCode })
        assertEquals(listOf(null, "P", "A"), e.map { it.amizoneMark })
    }

    @Test
    fun anyNumberOfClassesInADayIsFine() {
        // Nothing assumes a particular timetable shape: none, one, or a packed day all parse.
        assertEquals(0, parseClasses("[]").size)
        val many = (1..12).joinToString(",", "[", "]") {
            """{"id":$it,"title":"C$it - Course $it","start":"2026/09/24 0${it % 9 + 1}:00:00 AM","end":"2026/09/24 0${it % 9 + 1}:50:00 AM","CourseCode":"C$it","FacultyName":null,"RoomNo":null}"""
        }
        assertEquals(12, parseClasses(many).size)
    }
}
