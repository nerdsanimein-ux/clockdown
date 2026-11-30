package com.rishabh.clockdown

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
    fun schedule(id: String, title: String, epochSeconds: Double)
}

object IosAlarms {
    var scheduler: AlarmScheduler? = null
}

/**
 * Reminders on the iPhone, like Android's: before each class (Settings' minutes) and each timer (its own alarm minutes),
 * plus a "starting now" notification. Before-reminders ring as AlarmKit alarms when that's on and available, otherwise
 * they're notifications. iOS keeps at most 64 notifications waiting, so only the soonest are set, and all of them are set
 * again after every change or sync.
 */
object IosReminders {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    fun askPermission() = center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { _, _ -> }

    private fun notify(id: String, title: String, body: String, at: Long, now: Long) {
        val content = UNMutableNotificationContent()
        content.setTitle(title)
        content.setBody(body)
        content.setSound(UNNotificationSound.defaultSound())
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval((at - now) / 1000.0, repeats = false)
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, content, trigger)) { _ -> }
    }

    fun reschedule(events: List<Event>) {
        center.removeAllPendingNotificationRequests()
        val alarms = IosAlarms.scheduler?.takeIf { IosStore.loudAlarms && it.isAvailable() }
        alarms?.cancelAll()
        val now = nowMillis()
        val soon = events.filter { it.startMillis > now }.sortedBy { it.startMillis }
        var notes = 0
        var rings = 0
        for (e in soon) {
            if (notes >= 60) break
            val room = e.room?.let { " · $it" } ?: ""
            val lead = if (e.source == AMIZONE) IosStore.classMinutes else e.alarmMinutes
            val before = e.startMillis - lead * 60_000L
            if (lead > 0 && before > now + 5_000) {
                if (alarms != null && rings < 30) { alarms.schedule("e${e.id}", e.title(), before / 1000.0); rings++ }
                else { notify("b${e.id}", e.title(), "Starting in $lead min$room", before, now); notes++ }
            }
            notify("s${e.id}", e.title(), "Starting now$room", e.startMillis, now); notes++
        }
    }
}
