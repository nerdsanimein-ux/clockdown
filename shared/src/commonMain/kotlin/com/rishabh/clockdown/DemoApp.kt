@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rishabh.clockdown.ui.theme.ThemeMode
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant

/**
 * The app with made-up data and nothing signed in: every tab works, and timers can be added in memory. It is what the
 * iPhone app's demo: for App Store review (reviewers have no Amizone login) and for anyone who wants a look before signing in.
 * With [onExit], a bar above the tabs says it's made-up data and leads back out.
 */
@Composable
fun DemoApp(startTab: Int = 0, onExit: (() -> Unit)? = null, community: Boolean = Community.LIVE) {
    var tab by remember { mutableIntStateOf(startTab.coerceIn(0, if (community) 3 else 2)) }
    var campus by remember { mutableStateOf<String?>("gurugram") }
    var events by remember { mutableStateOf(Demo.events()) }
    var editing by remember { mutableStateOf<Event?>(null) }
    var holidaysOpen by remember { mutableStateOf(false) }
    val attendance = remember { Demo.attendance() }
    val settings = remember { AttSettings(75, 85, 75) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalAttendance provides attendance) {
                        when (tab) {
                            3 -> CommunityTab(
                                campus, { campus = it }, debug = false, load = { Demo.community() },
                                onAdd = { editing = it.toTimer() },
                            )
                            1 -> AttendanceTab(
                                attendance, events, connected = true, expired = false, failure = null, refreshing = false,
                                onRefresh = {}, onReconnect = {}, settings = settings, onTarget = {},
                            )
                            2 -> LmsTab(
                                Demo.lms(), connected = true, expired = false, failure = null, refreshing = false,
                                onRefresh = {}, onReconnect = {}, onChanged = {}, openCmid = null, actions = DemoLmsActions,
                            )
                            else -> HomeScreen(
                                events = events, now = nowMillis(), connected = true, syncing = false, updateReady = false,
                                expired = false, unconfirmedSince = null, onSignIn = {},
                                attendance = attendance, attFailure = null, attSettings = settings, onAttendance = { tab = 1 },
                                holidays = Demo.holidays(), onHolidays = { holidaysOpen = true },
                                onSync = {}, onSettings = {}, onAddWidget = null,
                                onNew = { editing = Event(name = "", startMillis = nowMillis() + 2 * 3_600_000L) },
                                onEdit = { editing = it }, onTheme = { ThemeMode.show(it) },
                            )
                        }
                    }
                }
                if (onExit != null) Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Demo: made-up classes, attendance and LMS", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        TextButton(onClick = onExit) { Text("Exit demo") }
                    }
                }
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Home") })
                    NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) }, label = { Text("Attendance") })
                    NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) }, label = { Text("LMS") })
                    if (community) NavigationBarItem(tab == 3, { tab = 3 }, icon = { Icon(Icons.Filled.Face, contentDescription = null) }, label = { Text("Community") })
                }
            }
            if (holidaysOpen) HolidaysScreen(Demo.holidays(), nowMillis()) { holidaysOpen = false }
            editing?.let { e ->
                EditScreen(
                    event = e,
                    onClose = { editing = null },
                    onSave = { saved ->
                        val id = if (saved.id != 0) saved.id else (events.maxOfOrNull { it.id } ?: 0) + 1
                        events = (events.filter { it.id != id } + saved.copy(id = id)).sortedBy { it.startMillis }
                        editing = null
                    },
                    onDelete = if (e.id == 0) null else ({ events = events.filter { it.id != e.id }; editing = null }),
                )
            }
        }
    }
}

/** The LMS screens' phone actions in the demo: nothing leaves the app. */
private object DemoLmsActions : LmsActions {
    override fun open(path: String) {}
    override fun openInBrowser(path: String) {}
    override fun openUrl(url: String) {}
    override suspend fun fetchFile(item: LmsItem): LmsFile? = null
    override fun viewFile(f: LmsFile) = false
    override fun shareFile(f: LmsFile) {}
    override fun toast(text: String) {}
    override fun openStore(appId: String) {}
    override suspend fun leaderboard(courseId: Int): LmsBoard? = LmsBoard(4, 62, 9, 12, "75%", emptyList())
    override suspend fun refreshAssign(cmid: Int) = LmsResult.OK
}

/** Made-up data shaped like a real week. Every name, room and number is invented. */
object Demo {
    private fun at(day: LocalDate, h: Int, m: Int) = day.atTime(h, m).toInstant(AMIZONE_TZ).toEpochMilliseconds()
    private val today get() = todayHere()

    private val courses = listOf(
        Triple("DS201", "DATA STRUCTURES", "Block A - 204"),
        Triple("MK101", "MARKETING BASICS", "Block B - 110"),
        Triple("BC102", "BUSINESS COMMUNICATION", "Block A - 101"),
        Triple("EV103", "ENVIRONMENTAL STUDIES", "Block C - 012"),
    )
    private val slots = listOf(LocalTime(9, 30), LocalTime(11, 21), LocalTime(14, 1), LocalTime(15, 51))

    /** Made-up Community posts (no posters: the demo never goes online). */
    fun community(): List<CommunityPost> {
        val d = { n: Int -> today.plus(n, DateTimeUnit.DAY) }
        return listOf(
            CommunityPost(
                "d1", "gurugram", "HackNight 3.0", "Coding Club", "Lab 4, Block A", startsAt = at(d(3), 18, 0), endsAt = at(d(4), 6, 0),
                description = "Twelve hours, teams of up to four, pizza at midnight. Build anything: an app, a game, a bot. Prizes for the top three teams and the best first-year team.",
                registerUrl = "https://example.com", pinnedUntil = at(d(3), 23, 59),
            ),
            CommunityPost(
                "d2", "all", "Inter-campus Debate Finals", "Debating Society", "Main Auditorium", startsAt = at(d(6), 11, 0), endsAt = at(d(6), 15, 0),
                description = "Teams from every Amity campus face off. Come and cheer for yours.",
            ),
            CommunityPost(
                "d3", "gurugram", "Open Mic Evening", "Music & Arts Club", "Amphitheatre", startsAt = at(d(9), 17, 30), endsAt = at(d(9), 20, 0),
                description = "Songs, poetry, stand-up: five minutes each. Sign up on the spot.", registerUrl = "https://example.com",
            ),
        )
    }

    fun events(): List<Event> {
        var id = 100
        val classes = (0..6).flatMap { d ->
            val day = today.plus(d, DateTimeUnit.DAY)
            courses.mapIndexed { i, (code, name, room) ->
                val start = at(day, slots[i].hour, slots[i].minute)
                Event(
                    id = ++id, name = name, startMillis = start, endMillis = start + 54 * 60_000L, alarmMinutes = 0, source = AMIZONE,
                    amizoneId = id.toLong(), courseCode = code, room = room, faculty = listOf("Dr Asha Rao", "Mr Vikram Sen", "Dr Neha Kapoor", "Ms Riya Das")[i],
                )
            }
        }
        val timer = Event(id = 1, name = "End-term exams", startMillis = at(today.plus(12, DateTimeUnit.DAY), 9, 0), alarmMinutes = 60, emoji = "📝", colorIdx = 3)
        val trip = Event(id = 2, name = "Trip home", startMillis = at(today.plus(24, DateTimeUnit.DAY), 18, 30), alarmMinutes = 30, emoji = "✈️", colorIdx = 4)
        return (classes + timer + trip).sortedBy { it.startMillis }
    }

    fun attendance(): AttSnapshot {
        val y = today.minus(1, DateTimeUnit.DAY)
        fun rec(daysAgo: Int, present: Boolean) = ClassRecord(today.minus(daysAgo, DateTimeUnit.DAY), listOf("09:30-10:25"), if (present) 1 else 0, if (present) 0 else 1, false)
        return AttSnapshot(
            listOf(
                CourseAtt("DS201", "DATA STRUCTURES", "1", "1", true, 34, 38, listOf(rec(1, true), rec(2, true), rec(7, false))),
                CourseAtt("MK101", "MARKETING BASICS", "2", "1", true, 25, 37, listOf(rec(1, false), rec(3, true), rec(8, false))),
                CourseAtt("BC102", "BUSINESS COMMUNICATION", "3", "1", true, 30, 37, listOf(rec(2, true), rec(4, true))),
                CourseAtt("EV103", "ENVIRONMENTAL STUDIES", "4", "1", true, 41, 42, listOf(rec(1, true))),
            ),
            at(y, 18, 14),
        )
    }

    fun holidays() = listOf(Holiday(today.plus(25, DateTimeUnit.DAY), "Christmas Day"), Holiday(today.plus(32, DateTimeUnit.DAY), "New Year's Day"))

    fun lms(): LmsSnapshot {
        val now = nowMillis()
        val day = 24 * 3_600_000L
        val ds = LmsCourse(11, "DATA STRUCTURES", "Gr- BBA DS/ DS201/2026-2027/Odd", listOf(
            LmsSection(0, "General", listOf(LmsItem(501, "forum", "Announcements", null), LmsItem(502, "resource", "Syllabus", "PDF", note = "syllabus"))),
            LmsSection(1, "Module I", listOf(LmsItem(503, "assign", "Linked lists worksheet", null), LmsItem(504, "url", "Visualising trees", null, note = "study material"))),
        ), now - day)
        val mk = LmsCourse(12, "MARKETING BASICS", "Gr- BBA MK/ MK101/2026-2027/Odd", listOf(
            LmsSection(0, "General", listOf(LmsItem(511, "assign", "Case study: a launch plan", null), LmsItem(512, "quiz", "Unit 1 quiz", null))),
        ), now - day)
        fun a(cmid: Int, course: Int, name: String, dueIn: Long, status: SubStatus, text: String) = LmsAssign(
            cmid, course, name, null, LmsParse.moodleText(now + dueIn), null, now + dueIn, text, status, "Not graded", null, null, null,
            "Write it up and upload a PDF.", emptyList(), now - day,
        )
        return LmsSnapshot(
            "https://example.invalid/moodle", "2026-2027/Odd", now - 3_600_000L, false, listOf(ds, mk),
            listOf(
                a(503, 11, "Linked lists worksheet", 2 * day + 3_600_000L, SubStatus.NONE, "No submissions have been made yet"),
                a(511, 12, "Case study: a launch plan", 6 * day, SubStatus.DRAFT, "Draft (not submitted)"),
                a(521, 11, "Arrays practice", -3 * day, SubStatus.SUBMITTED, "Submitted for grading"),
            ),
            listOf(LmsUpdate(1, now - 2 * 3_600_000L, "mod_forum", "Lab moved to Thursday", "The DS201 lab moves to Thursday this week.", null, false)),
        )
    }
}
