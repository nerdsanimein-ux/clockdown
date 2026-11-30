package com.rishabh.clockdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The LMS parts that stay in the Android app: saving the snapshot, the sync's merging, opening files. */
class LmsAppTest {
    private fun event(type: String, cmid: Int, at: Long, event: String = "close") =
        """{"name":"x","activityname":"Quiz &amp; more","modulename":"$type","eventtype":"$event","timesort":$at,"course":{"id":7},
           "url":"https://h/m/mod/$type/view.php?id=$cmid","action":{"name":"Attempt quiz now","actionable":true}}"""
    @Test
    fun theSavedSnapshotRoundTrips() {
        val a = LmsAssign(5, 9, "A1", "o", "d", 1L, 2L, "Draft (not submitted)", SubStatus.DRAFT, "Not graded", "5 days", null, 2, "intro\nline", listOf("Grade" to "9/10"), 77L)
        val s = LmsSnapshot("https://h/m", "2026-2027/Odd", 99L, true, listOf(LmsCourse(9, "Course", "C", listOf(LmsSection(0, "General", listOf(LmsItem(5, "assign", "A1", null)))), 3L)), listOf(a))
        assertEquals(s, LmsStore.fromJson(LmsStore.toJson(s)))
        assertNotNull(LmsStore.fromJson(LmsStore.toJson(s.copy(assigns = listOf(a.copy(status = null, statusText = null, dueMs = null, comments = null))))))
    }

    @Test
    fun storeKeepsTypesAndUpdatesAndReadsOldSnapshotsWithoutThem() {
        val q = LmsAssign(5, 9, "Quiz", null, "d", null, 1L, "Attempt quiz now", SubStatus.NONE, null, null, null, null, "", emptyList(), 2L, "quiz")
        val s = LmsSnapshot("https://h/m", "sem", 1L, false, emptyList(), listOf(q), listOf(LmsUpdate(1, 2, "mod_forum", "T", "x", null, false)))
        assertEquals(s, LmsStore.fromJson(LmsStore.toJson(s)))
        val old = LmsStore.toJson(s).apply { remove("updates"); getJSONArray("assigns").getJSONObject(0).remove("type") }
        val back = LmsStore.fromJson(old)
        assertEquals("assign", back.assigns.single().type) // snapshots saved by 1.6 had only assignments
        assertTrue(back.updates.isEmpty())
    }

    @Test
    fun aQuizFromTheTimelineIsPendingAndOpensItsOwnPage() {
        val e = LmsParse.timeline("""[{"error":false,"data":{"events":[${event("quiz", 5, 1_792_666_200)}]}}]""").single()
        val q = LmsSync.fromTimeline(e, 1L)
        assertTrue(q.pending)
        assertFalse(q.isAssign)
        assertEquals("mod/quiz/view.php?id=5", q.path)
        assertEquals("Thursday, 22 October 2026, 4:20 PM", q.dueText)
        assertEquals(q.dueMs, LmsParse.dateMs(q.dueText)) // written the way Moodle writes dates, and reads back the same
    }

    @Test
    fun wordAndPowerPointFilesPointToTheFreeAppThatOpensThem() {
        assertEquals("Google Docs", viewerFor("DOC")!!.first)
        assertEquals("Google Slides", viewerFor("pptx")!!.first)
        assertEquals("Google Sheets", viewerFor("xlsx")!!.first)
        assertNull(viewerFor("zip"))
    }
}
