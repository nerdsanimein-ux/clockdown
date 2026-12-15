package com.rishabh.clockdown

import android.content.Context
import android.webkit.WebSettings
import kotlinx.coroutines.runBlocking

/** The student's Amizone profile on Android: read during sync (at most every 12 hours, or when asked), kept in prefs. */
object ProfileStore {
    fun load(ctx: Context): StudentProfile? = ctx.prefs.getString("profile", null)?.let(Profile::fromJson)
    fun save(ctx: Context, p: StudentProfile) = ctx.prefs.edit().putString("profile", Profile.toJson(p)).apply()
    fun clear(ctx: Context) = ctx.prefs.edit().remove("profile").apply()
}

object ProfileSync {
    private const val GAP_MS = 12 * 3_600_000L

    /** Blocking; off the main thread. Three page reads and the photo; any failure keeps what was saved before. */
    fun run(ctx: Context, force: Boolean = false) {
        val old = ProfileStore.load(ctx)
        if (!force && old != null && System.currentTimeMillis() - old.updatedAt < GAP_MS) return
        val cookies = Session.cookies(ctx) ?: return
        val ua = Session.userAgent(ctx) ?: WebSettings.getDefaultUserAgent(ctx)
        try {
            val home = AmizoneSync.fetch("/Home", emptyMap(), cookies, ua, xhr = false)
            if (home.code != 200) return
            var p = Profile.header(home.body) ?: return
            AmizoneSync.fetch("/Home/_Home", emptyMap(), cookies, ua, xhr = true).takeIf { it.code == 200 }?.let { p = Profile.dashboard(it.body, p) }
            AmizoneSync.fetch("/MyProfile/Home", emptyMap(), cookies, ua, xhr = true).takeIf { it.code == 200 }?.let { r -> Profile.dob(r.body)?.let { p = p.copy(dob = it) } }
            val photo = p.photoUrl?.let { url -> if (url == old?.photoUrl && old.photo != null) old.photo else runBlocking { httpFetch(url, cookie = cookies) } }
            ProfileStore.save(ctx, p.copy(photo = photo ?: old?.photo, updatedAt = System.currentTimeMillis()))
        } catch (e: Exception) { /* offline or a changed page: the last profile stays */ }
    }
}
