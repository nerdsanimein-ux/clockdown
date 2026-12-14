package com.rishabh.clockdown

import androidx.compose.ui.window.ComposeUIViewController
import com.rishabh.clockdown.ui.theme.ClockdownTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * What the iPhone app shows: the real app (timers on the phone, Amizone once signed in), or with [demo] the made-up data
 * (for the cloud screenshots, and later App Store review). [startTab] opens on a tab (0 Home, 1 Attendance, 2 LMS,
 * 3 Community); [signIn] opens straight on the Amizone sign-in; [settings] on Settings. [alarms] is the Swift side's
 * AlarmKit scheduler, or null.
 */
fun MainViewController(startTab: Int, demo: Boolean, signIn: Boolean, settings: Boolean, alarms: AlarmScheduler?) = ComposeUIViewController {
    IosAlarms.scheduler = alarms
    ClockdownTheme { if (demo) DemoApp(startTab, community = IosCommunity.shown) else IosApp(startTab, signIn, settings) }
}

/**
 * Background refresh (Swift's BGAppRefreshTask calls this when iOS allows it, which iOS decides): Amizone, attendance alerts,
 * the LMS (for deadline reminders) and all reminders set again. [done] gets whether it worked.
 */
fun backgroundRefresh(done: (Boolean) -> Unit) {
    MainScope().launch {
        val ua = IosStore.userAgent ?: IosAmizone.FALLBACK_UA
        val ok = IosSync.run(ua)?.result == IosSyncResult.OK
        if (ok) { IosLms.sync(ua); IosReminders.reschedule(IosStore.events()) }
        IosCommunity.check() // needs no Amizone session
        done(ok)
    }
}
