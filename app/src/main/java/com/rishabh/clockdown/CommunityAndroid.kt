package com.rishabh.clockdown

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.runBlocking

/** Carried by a new-event notification: open on the Community tab. */
const val EXTRA_OPEN_COMMUNITY = "openCommunity"

/** The Android side of Community: the student's campus, what's been seen, and the background check for new events. */
object CommunityAndroid {
    /** Debug builds always; release builds from launch day ([Community.LIVE]). Until then release keeps "Coming soon". */
    val shown get() = Community.LIVE || BuildConfig.DEBUG
    private const val CH = "community"

    var Context.communityCampus: String?
        get() = prefs.getString("communityCampus", null)
        set(v) = prefs.edit().putString("communityCampus", v).apply()

    private var Context.seen: Set<String>?
        get() = prefs.getString("communitySeen", null)?.split(',')?.filter { it.isNotEmpty() }?.toSet()
        set(v) = prefs.edit().putString("communitySeen", v?.joinToString(",")).apply()

    /** What the tab just showed won't be announced later. */
    fun markSeen(ctx: Context, posts: List<CommunityPost>) {
        ctx.seen = Community.visible(posts, ctx.communityCampus, BuildConfig.DEBUG, System.currentTimeMillis()).map { it.id }.toSet()
    }

    /** From the keep-alive job (every ~2 hours, daytime only): a notification for each new event the moderator flagged. */
    fun check(ctx: Context) {
        val campus = ctx.communityCampus ?: return
        if (!shown) return
        val posts = runBlocking { Community.fetch() } ?: return
        val (news, seen) = Community.fresh(posts, campus, BuildConfig.DEBUG, System.currentTimeMillis(), ctx.seen)
        ctx.seen = seen
        if (news.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Campus events", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 78, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN_COMMUNITY, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        news.forEach { p ->
            nm.notify(5_000_000 + Math.floorMod(p.id.hashCode(), 100_000), Notification.Builder(ctx, CH)
                .setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle(p.title)
                .setContentText(Community.whenText(p) + (if (p.venue.isBlank()) "" else " · " + p.venue))
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }
}
