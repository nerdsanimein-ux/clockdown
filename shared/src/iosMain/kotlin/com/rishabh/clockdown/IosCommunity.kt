@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class)

package com.rishabh.clockdown

/** The iPhone side of Community: whether the tab shows, and the background check for new events. */
object IosCommunity {
    val debug get() = Platform.isDebugBinary
    /** Debug builds (Xcode runs) always; release builds from launch day ([Community.LIVE]). */
    val shown get() = Community.LIVE || debug

    /** What the tab just showed won't be announced later. */
    fun markSeen(posts: List<CommunityPost>) {
        IosStore.communitySeen = Community.visible(posts, IosStore.communityCampus, debug, nowMillis()).map { it.id }.toSet()
    }

    /** From background refresh: a notification for each new event (the moderator ticked "Notify"). */
    suspend fun check() {
        val campus = IosStore.communityCampus ?: return
        if (!shown) return
        val posts = Community.fetch() ?: return
        val (news, seen) = Community.fresh(posts, campus, debug, nowMillis(), IosStore.communitySeen)
        IosStore.communitySeen = seen
        news.forEach { IosReminders.announce("c-${it.id}", it.title, Community.whenText(it) + (if (it.venue.isBlank()) "" else " · " + it.venue), "community") }
    }
}
