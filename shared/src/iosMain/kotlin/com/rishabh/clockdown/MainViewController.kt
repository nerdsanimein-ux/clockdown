package com.rishabh.clockdown

import androidx.compose.ui.window.ComposeUIViewController
import com.rishabh.clockdown.ui.theme.ClockdownTheme

/**
 * What the iPhone app shows: the real app (timers on the phone, Amizone once signed in), or with [demo] the made-up data
 * (for the cloud screenshots, and later App Store review). [startTab] opens on a tab (0 Home, 1 Attendance, 2 LMS,
 * 3 Community); [signIn] opens straight on the Amizone sign-in; [settings] on Settings. [alarms] is the Swift side's
 * AlarmKit scheduler, or null.
 */
fun MainViewController(startTab: Int, demo: Boolean, signIn: Boolean, settings: Boolean, alarms: AlarmScheduler?) = ComposeUIViewController {
    IosAlarms.scheduler = alarms
    ClockdownTheme { if (demo) DemoApp(startTab) else IosApp(startTab, signIn, settings) }
}
