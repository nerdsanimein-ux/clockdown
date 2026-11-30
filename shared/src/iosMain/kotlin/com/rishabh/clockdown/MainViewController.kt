package com.rishabh.clockdown

import androidx.compose.ui.window.ComposeUIViewController
import com.rishabh.clockdown.ui.theme.ClockdownTheme

/** What the iPhone app shows. For now the shared screens that need nothing from the phone; more move over in step 2. */
fun MainViewController() = ComposeUIViewController { ClockdownTheme { CommunityTab() } }
