package com.rishabh.clockdown

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.datetime.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
actual fun rememberDateTimePickers(): DateTimePickers {
    val ctx = LocalContext.current
    return remember(ctx) {
        object : DateTimePickers {
            override fun pickDate(current: LocalDate, onPicked: (LocalDate) -> Unit) {
                DatePickerDialog(ctx, { _, y, m, d -> onPicked(LocalDate(y, m + 1, d)) }, current.year, current.month.ordinal, current.day).show()
            }
            override fun pickTime(hour: Int, minute: Int, onPicked: (Int, Int) -> Unit) {
                TimePickerDialog(ctx, { _, h, m -> onPicked(h, m) }, hour, minute, DateFormat.is24HourFormat(ctx)).show()
            }
        }
    }
}

actual fun mediumDateText(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
