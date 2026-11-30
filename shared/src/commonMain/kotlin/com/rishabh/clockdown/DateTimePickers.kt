package com.rishabh.clockdown

import androidx.compose.runtime.Composable
import kotlinx.datetime.LocalDate

/** The phone's date and time pickers, as the editor opens them. */
interface DateTimePickers {
    fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit)
    fun pickTime(hour: Int, minute: Int, onPicked: (hour: Int, minute: Int) -> Unit)
}

/** Android: its own picker dialogs (12/24-hour as the phone is set). iPhone: Material's pickers. */
@Composable
expect fun rememberDateTimePickers(): DateTimePickers

/** [millis] as a medium date in the phone's language ("30 Nov 2026" / "Nov 30, 2026"). */
expect fun mediumDateText(millis: Long): String
