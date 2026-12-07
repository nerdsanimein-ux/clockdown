@file:OptIn(ExperimentalMaterial3Api::class, kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.todayIn
import kotlin.time.Clock

private const val MONTHS = 14 // one month back (the month just gone can still be looked at), then a year ahead

/** A date written with a pattern ("EEE, d MMM") in the phone's language. */
private fun dateText(d: LocalDate, pattern: String) =
    formatPattern(pattern, LocalDateTime(d, LocalTime(12, 0)).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds())

/** Amizone's holidays: a month calendar to swipe through and the upcoming list. [updatedAt] is when they were last read. */
@Composable
fun HolidaysScreen(holidays: List<Holiday>, updatedAt: Long, onBack: () -> Unit) {
    PlatformBack(onBack = onBack)
    val today = Clock.System.todayIn(AMIZONE_TZ)
    val byDate = remember(holidays) { holidays.groupBy { it.date } }
    val upcoming = remember(holidays) { holidays.filter { it.date >= today } }
    val first = LocalDate(today.year, today.month, 1).minus(1, DateTimeUnit.MONTH)
    val pager = rememberPagerState(initialPage = 1) { MONTHS }
    val scope = rememberCoroutineScope()
    var picked by rememberSaveable { mutableStateOf<String?>(null) } // an ISO date
    LaunchedEffect(pager.currentPage) { picked = null } // the banner belongs to the month it was tapped in

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Holidays", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } }) { Text("‹", style = MaterialTheme.typography.headlineSmall) }
                    Text(
                        dateText(first.plus(pager.currentPage, DateTimeUnit.MONTH), "MMMM yyyy"),
                        Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(MONTHS - 1)) } }) { Text("›", style = MaterialTheme.typography.headlineSmall) }
                }
            }
            item {
                Column {
                    Row(Modifier.fillMaxWidth()) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalPager(pager, Modifier.fillMaxWidth().height(264.dp)) { page ->
                        MonthGrid(first.plus(page, DateTimeUnit.MONTH), today, byDate.keys, picked) { picked = if (picked == it.toString()) null else it.toString() }
                    }
                }
            }
            item {
                val day = picked?.let { LocalDate.parse(it) }
                val names = day?.let { byDate[it] }.orEmpty()
                if (names.isNotEmpty()) Text(
                    "${dateText(day!!, "EEE, d MMM")}: ${names.joinToString { it.name }}",
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            item { Text("Upcoming", style = MaterialTheme.typography.titleMedium) }
            if (upcoming.isEmpty()) item {
                Text(
                    if (holidays.isEmpty()) "No holidays yet. They load with your timetable once you're signed in to Amizone." else "No more holidays listed by Amizone.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(upcoming) { h ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable { picked = h.date.toString() }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.name, style = MaterialTheme.typography.titleSmall)
                        Text(dateText(h.date, "EEEE, d MMM yyyy"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(daysAway(today, h.date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            item {
                Text(
                    "Holidays from Amizone. Last updated ${updatedText(updatedAt)}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MonthGrid(first: LocalDate, today: LocalDate, holidays: Set<LocalDate>, picked: String?, onTap: (LocalDate) -> Unit) {
    val lead = first.dayOfWeek.isoDayNumber - 1 // Monday first
    val length = first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY).day
    Column(Modifier.fillMaxWidth()) {
        for (row in 0 until 6) Row(Modifier.fillMaxWidth().height(44.dp)) {
            for (col in 0..6) {
                val n = row * 7 + col - lead + 1
                Box(Modifier.weight(1f).fillMaxSize().padding(3.dp), contentAlignment = Alignment.Center) {
                    if (n in 1..length) {
                        val date = LocalDate(first.year, first.month, n)
                        val holiday = date in holidays
                        val scheme = MaterialTheme.colorScheme
                        Box(
                            Modifier.aspectRatio(1f).fillMaxSize().clip(CircleShape)
                                .then(if (holiday) Modifier.background(scheme.primary) else Modifier)
                                .then(if (holiday && date.toString() == picked) Modifier.border(3.dp, scheme.onSurface, CircleShape) else if (date == today) Modifier.border(1.5.dp, scheme.primary, CircleShape) else Modifier)
                                .then(if (holiday) Modifier.clickable { onTap(date) } else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("$n", style = MaterialTheme.typography.bodyMedium, color = if (holiday) scheme.onPrimary else scheme.onSurface, fontWeight = if (holiday) FontWeight.Bold else null)
                        }
                    }
                }
            }
        }
    }
}
