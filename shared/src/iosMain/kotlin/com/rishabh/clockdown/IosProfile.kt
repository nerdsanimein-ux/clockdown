package com.rishabh.clockdown

/** The student's Amizone profile on iPhone: read during sync (at most every 12 hours, or when asked), kept in IosStore. */
object IosProfile {
    private const val GAP_MS = 12 * 3_600_000L

    /** Three page reads and the photo; any failure keeps what was saved before. */
    suspend fun sync(cookies: String, ua: String, force: Boolean = false) {
        val old = IosStore.profile
        if (!force && old != null && nowMillis() - old.updatedAt < GAP_MS) return
        val home = IosAmizone.fetch("/Home", emptyMap(), cookies, ua, xhr = false)?.takeIf { it.code == 200 } ?: return
        var p = Profile.header(home.body) ?: return
        IosAmizone.fetch("/Home/_Home", emptyMap(), cookies, ua, xhr = true)?.takeIf { it.code == 200 }?.let { p = Profile.dashboard(it.body, p) }
        IosAmizone.fetch("/MyProfile/Home", emptyMap(), cookies, ua, xhr = true)?.takeIf { it.code == 200 }?.let { r -> Profile.dob(r.body)?.let { p = p.copy(dob = it) } }
        val photo = p.photoUrl?.let { url -> if (url == old?.photoUrl && old.photo != null) old.photo else httpFetch(url, cookie = cookies) }
        IosStore.profile = p.copy(photo = photo ?: old?.photo, updatedAt = nowMillis())
    }
}
