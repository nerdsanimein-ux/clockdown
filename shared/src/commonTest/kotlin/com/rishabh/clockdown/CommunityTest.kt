package com.rishabh.clockdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommunityTest {
    // Firestore's runQuery answer, trimmed: two documents and the bare readTime row it adds.
    private val json = """
        [{"document":{"name":"projects/p/databases/(default)/documents/events/abc","fields":{
            "title":{"stringValue":"HackNight"},"campus":{"stringValue":"gurugram"},"venue":{"stringValue":"Lab 4"},
            "startsAt":{"timestampValue":"2026-12-20T12:30:00Z"},"endsAt":{"nullValue":null},
            "pinnedUntil":{"timestampValue":"2026-12-21T00:00:00.123456Z"},"notify":{"booleanValue":true},"status":{"stringValue":"live"}}},
          "readTime":"2026-12-15T00:00:00Z"},
         {"document":{"name":"projects/p/databases/(default)/documents/events/xyz","fields":{
            "title":{"stringValue":"Debate"},"campus":{"stringValue":"all"},"startsAt":{"timestampValue":"2026-12-22T05:30:00Z"}}}},
         {"readTime":"2026-12-15T00:00:00Z"}]
    """.trimIndent()

    @Test fun parsesFirestore() {
        val posts = Community.parse(json)
        assertEquals(listOf("abc", "xyz"), posts.map { it.id })
        val p = posts[0]
        assertEquals("HackNight", p.title); assertEquals("Lab 4", p.venue); assertNull(p.endsAt); assertTrue(p.notify)
        assertEquals(1_797_769_800_000, p.startsAt) // 2026-12-20 18:00 IST
        assertEquals(false, posts[1].notify)
    }

    @Test fun emptyFeed() = assertEquals(emptyList(), Community.parse("""[{"readTime":"2026-12-15T00:00:00Z"}]"""))

    private fun post(id: String, campus: String, start: Long, pin: Long? = null) =
        CommunityPost(id, campus, id, startsAt = start, pinnedUntil = pin, notify = true)

    @Test fun visibleFiltersAndSorts() {
        val now = 1_000_000_000L
        val h = 3_600_000L
        val posts = listOf(
            post("later", "gurugram", now + 48 * h),
            post("soon", "all", now + h),
            post("pinned", "gurugram", now + 72 * h, pin = now + h),
            post("noida", "noida", now + h),
            post("test", "test", now + h),
            post("over", "gurugram", now - 4 * h), // no end: counts as 3 hours long, so it's over
        )
        assertEquals(listOf("pinned", "soon", "later"), Community.visible(posts, "gurugram", false, now).map { it.id })
        assertEquals(listOf("soon"), Community.visible(posts, "other", false, now).map { it.id })
        assertTrue("test" in Community.visible(posts, "gurugram", true, now).map { it.id })
    }

    @Test fun freshAnnouncesOnlyNewOnes() {
        val now = 1_000_000_000L
        val a = post("a", "gurugram", now + 3_600_000)
        val b = post("b", "gurugram", now + 7_200_000)
        val (first, seen) = Community.fresh(listOf(a), "gurugram", false, now, null)
        assertEquals(emptyList(), first) // the very first check stays quiet
        val (news, _) = Community.fresh(listOf(a, b), "gurugram", false, now, seen)
        assertEquals(listOf("b"), news.map { it.id })
        val (quiet, _) = Community.fresh(listOf(a, b.copy(id = "c", notify = false)), "gurugram", false, now, seen)
        assertEquals(emptyList(), quiet) // "Notify" unticked
    }
}
