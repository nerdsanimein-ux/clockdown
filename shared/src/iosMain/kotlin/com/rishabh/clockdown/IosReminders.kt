@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlin.time.Clock
import kotlinx.datetime.todayIn
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter

/**
 * Loud alarms that ring like the Clock app, even on silent: Apple's AlarmKit (iOS 26), which only Swift can use. The Swift
 * shell (iosApp) implements this and hands it to [MainViewController]; null on older iPhones.
 */
interface AlarmScheduler {
    fun isAvailable(): Boolean
    fun cancelAll()
    /** [sound] is a sound file in the app ("alarm_chime.wav"). */
    fun schedule(id: String, title: String, epochSeconds: Double, sound: String)
}

object IosAlarms {
    var scheduler: AlarmScheduler? = null
}

/**
 * Reminders on the iPhone, like Android's: before each class (Settings' minutes, if class alarms are on) and each timer
 * (its own alarm minutes), a "starting now" notification, "Don't skip" before classes in a subject at risk, and LMS deadlines
 * 24 and 3 hours ahead. Before-reminders ring as AlarmKit alarms when that's on and allowed, otherwise they're
 * notifications. iOS keeps at most 64 notifications waiting, so only the soonest are set, and all of them are set again
 * after every change or sync.
 */
object IosReminders {
    private const val HOUR = 3_600_000L
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    fun askPermission() = center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { _, _ -> }

    /** [alert]: a class or timer reminder, which plays the chosen alert sound (the rest use the standard one). */
    private class Note(val id: String, val title: String, val body: String, val at: Long, val alert: Boolean = false)

    /** [at] null = show it now. */
    private fun post(id: String, title: String, body: String, at: Long?, now: Long, alert: Boolean = false) {
        val content = UNMutableNotificationContent()
        content.setTitle(title)
        content.setBody(body)
        content.setSound(if (alert) UNNotificationSound.soundNamed(IosStore.alertSoundFile) else UNNotificationSound.defaultSound())
        val trigger = at?.let { UNTimeIntervalNotificationTrigger.triggerWithTimeInterval((it - now) / 1000.0, repeats = false) }
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, content, trigger)) { _ -> }
    }

    /** "Don't skip": a class in a subject that isn't green and isn't marked yet. Null when there's nothing to say. */
    private fun dontSkip(e: Event, att: AttSnapshot?): String? {
        if (!IosStore.attNotifyDontSkip || att == null) return null
        val c = att.course(e.courseCode)?.takeIf { it.tracked && it.total > 0 } ?: return null
        if (AttMath.zone(c.attended, c.total, IosStore.attGreen, IosStore.attYellow) == Zone.GREEN || att.markFor(e) != ClassMark.NOT_MARKED) return null
        return "${e.title()} at ${shortTimeText(e.startMillis).lowercase()}, you're at ${AttMath.percent(c.attended, c.total)}%"
    }

    fun reschedule(events: List<Event>) {
        center.removeAllPendingNotificationRequests()
        val alarms = IosAlarms.scheduler?.takeIf { IosStore.loudAlarms && it.isAvailable() }
        alarms?.cancelAll()
        val now = nowMillis()
        val att = IosStore.attendance()
        val notes = mutableListOf<Note>()
        var rings = 0
        for (e in events.filter { it.startMillis > now }.sortedBy { it.startMillis }) {
            val room = e.room?.let { " · $it" } ?: ""
            val lead = if (e.source == AMIZONE) (if (IosStore.classAlarms) IosStore.classMinutes else 0) else e.alarmMinutes
            val before = e.startMillis - lead * 60_000L
            if (lead > 0 && before > now + 5_000) {
                if (alarms != null && rings < 30) { alarms.schedule("e${e.id}", e.title(), before / 1000.0, IosStore.alertSoundFile); rings++ }
                else notes += Note("b${e.id}", e.title(), "Starting in $lead min$room", before, alert = true)
                if (e.source == AMIZONE) dontSkip(e, att)?.let { notes += Note("d${e.id}", "Don't skip: ${e.title()}", it, before) }
            }
            notes += Note("s${e.id}", e.title(), "Starting now$room", e.startMillis, alert = true)
        }
        val lms = if (IosStore.lmsReminders && IosStore.cookies != null) IosLms.load() else null
        for (a in lms?.assigns.orEmpty().filter { it.pending }) {
            val due = a.dueMs ?: continue
            val what = when (a.type) { "assign" -> "Assignment due"; "quiz" -> "Quiz closes"; else -> "Due" }
            val body = listOfNotNull(a.name, lms!!.courseOf(a)?.let { titleCase(it.shortName.ifBlank { it.name }) }).joinToString(" · ")
            notes += Note("l${a.cmid}-24", "$what tomorrow at ${shortTimeText(due)}", body, due - 24 * HOUR)
            notes += Note("l${a.cmid}-3", "$what in 3 hours", body, due - 3 * HOUR)
        }
        notes.filter { it.at > now + 5_000 }.sortedBy { it.at }.take(60).forEach { post(it.id, it.title, it.body, it.at, now, it.alert) }
    }

    /** "Marked present in …" and "dropped to yellow" after a sync, as on Android. */
    fun attendanceChanged(old: AttSnapshot?, new: AttSnapshot?) {
        if (old == null || new == null) return
        val now = nowMillis()
        if (IosStore.attNotifyMarks) AttendanceChanges.marks(old, new, Clock.System.todayIn(AMIZONE_TZ)).take(4).forEach { n ->
            val what = when (n.mark) { Mark.PRESENT -> "present"; Mark.OD -> "present (OD)"; Mark.ABSENT -> "absent" }
            post("m${n.course.code}", "Marked $what", "Marked $what in ${titleCase(n.course.name)}", null, now)
        }
        if (IosStore.attNotifyZone) AttendanceChanges.drops(old, new, IosStore.attGreen, IosStore.attYellow).forEach { n ->
            val z = if (n.to == Zone.RED) "red" else "yellow"
            post("z${n.course.code}", "Attendance dropped to $z", "${titleCase(n.course.name)} dropped to $z (${AttMath.percent(n.course.attended, n.course.total)}%)", null, now)
        }
    }
}
