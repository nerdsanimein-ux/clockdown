@file:OptIn(ExperimentalMaterial3Api::class, kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970

private class DateAsk(val current: LocalDate, val onPicked: (LocalDate) -> Unit)
private class TimeAsk(val hour: Int, val minute: Int, val onPicked: (Int, Int) -> Unit)

@Composable
actual fun rememberDateTimePickers(): DateTimePickers {
    var date by remember { mutableStateOf<DateAsk?>(null) }
    var time by remember { mutableStateOf<TimeAsk?>(null) }

    date?.let { ask ->
        // Material's date picker works in UTC days.
        val state = rememberDatePickerState(ask.current.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
        DatePickerDialog(
            onDismissRequest = { date = null },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ask.onPicked(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
                    date = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { date = null }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    time?.let { ask ->
        val state = rememberTimePickerState(ask.hour, ask.minute)
        AlertDialog(
            onDismissRequest = { time = null },
            confirmButton = { TextButton(onClick = { ask.onPicked(state.hour, state.minute); time = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { time = null }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
    return remember {
        object : DateTimePickers {
            override fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit) { date = DateAsk(current, onPicked) }
            override fun pickTime(hour: Int, minute: Int, onPicked: (Int, Int) -> Unit) { time = TimeAsk(hour, minute, onPicked) }
        }
    }
}

actual fun mediumDateText(millis: Long): String =
    NSDateFormatter().apply { locale = NSLocale.currentLocale; dateStyle = NSDateFormatterMediumStyle; timeStyle = NSDateFormatterNoStyle }
        .stringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0))
