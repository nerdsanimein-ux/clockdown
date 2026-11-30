package com.rishabh.clockdown

/** A course file downloaded to the phone. [handle] is the platform's own file (a java.io.File on Android). */
class LmsFile(val name: String, val handle: Any) {
    val extension get() = name.substringAfterLast('.', "")
}

/**
 * Everything the LMS screens need from the phone: opening Moodle's pages, files and links, and the two calls that go to
 * Moodle on demand. The Android app implements it in AndroidLmsActions; the iPhone app will give its own.
 */
interface LmsActions {
    /** A Moodle page (path under the LMS address) inside the app, signed in. */
    fun open(path: String)
    /** The same page in the phone's browser. */
    fun openInBrowser(path: String)
    /** Any web address (a YouTube video): its app, or the browser. */
    fun openUrl(url: String)
    /** Downloads a course file with the LMS session; null when only Moodle's page can show it. */
    suspend fun fetchFile(item: LmsItem): LmsFile?
    /** Opens it in an app on the phone; false when no app can. */
    fun viewFile(f: LmsFile): Boolean
    fun shareFile(f: LmsFile)
    /** A short message at the bottom of the screen. */
    fun toast(text: String)
    /** The store page of a free app that opens a kind of file. */
    fun openStore(appId: String)
    suspend fun leaderboard(courseId: Int): LmsBoard?
    suspend fun refreshAssign(cmid: Int): LmsResult
}

/** How an LMS read went. The words are shown as they are. */
enum class LmsResult(val message: String) {
    OK("LMS updated"),
    NO_SESSION("Not signed in to Amizone"),
    EXPIRED("Amizone sign-in needed"),
    NO_LMS("No LMS found for this Amizone account"),
    FAILED("Couldn't reach the LMS"),
    UNREADABLE("LMS couldn't be read right now"),
}
