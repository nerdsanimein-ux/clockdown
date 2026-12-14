package com.rishabh.clockdown

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.rishabh.clockdown.ui.theme.ClockdownTheme
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Set only when a Timer widget's own click or "Create new timer" started us; see Widgets.kt/WidgetConfig.kt.
        val editEventId = intent.getIntExtra(EXTRA_EDIT_EVENT, -1).takeIf { it >= 0 }
        val bindWidgetId = intent.getIntExtra(EXTRA_BIND_WIDGET, -1).takeIf { it >= 0 }
        val openAttendance = intent.getBooleanExtra(EXTRA_OPEN_ATTENDANCE, false)
        val openLms = intent.getBooleanExtra(EXTRA_OPEN_LMS, false) // set by a deadline reminder or the Due soon widget
        val lmsCmid = intent.getIntExtra(EXTRA_LMS_CMID, -1).takeIf { it >= 0 }
        val openCommunity = intent.getBooleanExtra(EXTRA_OPEN_COMMUNITY, false)
        setContent { ClockdownTheme { App(editEventId, bindWidgetId, openAttendance, openLms, lmsCmid, openCommunity) } }
        // WorkManager's enqueue is a database write; off the main thread so it can't delay the first frame.
        thread {
            if (amizoneConnected) AmizoneSync.schedulePeriodic(applicationContext)
            UpdateChecker.scheduleDaily(applicationContext)
            Stats.ping(applicationContext) // once a day at most; the daily job covers days the app isn't opened
        }
    }
}




