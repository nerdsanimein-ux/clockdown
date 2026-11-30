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
 * Reminders on the iPhone: an ordinary notification before each class and timer. iOS keeps at most 64 waiting, so only the
 * next 60 are set, and they are all set again after every change or sync. (Loud alarms that ring through silent mode come
 * later with AlarmKit.)
 */
object IosReminders {
    private const val CLASS_MINUTES = 10
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    fun askPermission() = center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge) { _, _ -> }

    fun reschedule(events: List<Event>) {
        center.removeAllPendingNotificationRequests()
        val now = nowMillis()
        events.mapNotNull { e ->
            val lead = if (e.source == AMIZONE) CLASS_MINUTES else e.alarmMinutes
            val at = e.startMillis - lead * 60_000L
            if (at > now + 5_000) Triple(e, at, lead) else null
        }.sortedBy { it.second }.take(60).forEach { (e, at, lead) ->
            val content = UNMutableNotificationContent()
            content.setTitle(e.title())
            content.setBody((if (lead > 0) "Starting in $lead min" else "Starting now") + (e.room?.let { " · $it" } ?: ""))
            content.setSound(UNNotificationSound.defaultSound())
            val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval((at - now) / 1000.0, repeats = false)
            center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("e${e.id}", content, trigger)) { _ -> }
        }
    }
}
