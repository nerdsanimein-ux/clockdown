package com.rishabh.clockdown

import androidx.compose.ui.window.ComposeUIViewController
import com.rishabh.clockdown.ui.theme.ClockdownTheme

/**
 * What the iPhone app shows: for now the demo (made-up data, everything in memory) until the iPhone's own storage and
 * Amizone sign-in are built. [startTab] opens on a tab (0 Home, 1 Attendance, 2 LMS, 3 Community); the cloud screenshots use it.
 */
fun MainViewController(startTab: Int = 0) = ComposeUIViewController { ClockdownTheme { DemoApp(startTab) } }
