@file:OptIn(ExperimentalResourceApi::class, kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toInstant
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap

/** The student's photo as an image, or null (none yet, or unreadable). */
@Composable
fun rememberProfilePhoto(p: StudentProfile?): ImageBitmap? =
    remember(p?.photo) { p?.photo?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() } }

/** A round photo (or initials) for the Attendance top bar. */
@Composable
fun ProfileAvatar(p: StudentProfile, size: Int, modifier: Modifier = Modifier) {
    val photo = rememberProfilePhoto(p)
    Box(modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        else Text(initials(p.name), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = (size / 2.6).sp)
    }
}

private fun initials(name: String) = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

/**
 * The profile: a cover, the photo ringed by the overall attendance, the enrolment number (copyable), attendance and fee
 * at a glance, then email, library id, birthday and the fee's dates. [onAddTimer] makes a countdown to the fee due date.
 */
@Composable
fun ProfileScreen(p: StudentProfile, att: AttSnapshot?, settings: AttSettings, refreshing: Boolean, onRefresh: () -> Unit, onBack: () -> Unit, onAddTimer: (Event) -> Unit) {
    val c = MaterialTheme.colorScheme
    @Suppress("DEPRECATION") val clip = LocalClipboardManager.current
    fun copy(s: String) = clip.setText(AnnotatedString(s))
    val pct = att?.takeIf { it.total > 0 }?.let { it.attended * 100f / it.total }
    val ring = att?.takeIf { it.total > 0 }?.let { zoneColor(AttMath.zone(it.attended, it.total, settings.green, settings.yellow)) } ?: c.primary
    val today = todayHere()
    val due = p.fee?.takeIf { it.amountValue > 0 }
    val days = due?.dueDate?.let { today.daysUntil(it) }

    Surface(Modifier.fillMaxSize(), color = c.background) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // The cover, with two soft circles.
            Box(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().height(160.dp).clip(RoundedCornerShape(28.dp)).background(c.primary)) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.White.copy(alpha = 0.16f), radius = size.width * 0.34f, center = Offset(size.width * 0.92f, size.height * 0.05f))
                    drawCircle(Color(0xFFFAC775).copy(alpha = 0.9f), radius = size.height * 0.42f, center = Offset(size.width * 0.06f, size.height * 1.0f))
                }
                Row(Modifier.padding(4.dp).fillMaxWidth()) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.onPrimary) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onRefresh, enabled = !refreshing) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = c.onPrimary) }
                }
            }
            // The photo, ringed by the overall attendance.
            Box(Modifier.align(Alignment.CenterHorizontally).offset(y = (-60).dp).size(120.dp), contentAlignment = Alignment.Center) {
                val track = c.surfaceVariant
                Canvas(Modifier.fillMaxSize()) {
                    val w = 7.dp.toPx()
                    drawCircle(c.background, radius = size.minDimension / 2)
                    drawArc(track, 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                    if (pct != null) drawArc(ring, -90f, 360f * pct / 100f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
                }
                ProfileAvatar(p, 98)
            }
            Column(Modifier.offset(y = (-48).dp).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(p.name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (p.campus.isNotBlank()) Text(p.campus, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                // The enrolment number, big and copyable.
                Row(
                    Modifier.padding(top = 12.dp).clip(CircleShape).background(c.surfaceContainerHigh).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.enrolment, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Copy", Modifier.clip(CircleShape).background(c.primary).clickable { copy(p.enrolment) }.padding(horizontal = 14.dp, vertical = 7.dp),
                        color = c.onPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    )
                }
                // At a glance.
                Row(Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surfaceContainerLow).padding(vertical = 14.dp)) {
                    Stat(pct?.let { AttMath.percent(att!!.attended, att.total) + "%" } ?: "–", "Attendance", if (pct != null) ring else c.onSurface)
                    Divider()
                    Stat(due?.let { shortRupees(it.amountValue) } ?: "₹0", "Fee due", if (due != null) FEE_RED else c.onSurface)
                    Divider()
                    Stat(
                        when { due == null -> "Paid"; days == null -> "–"; days < 0 -> "${-days}d late"; days == 0 -> "Today"; else -> "$days days" },
                        if (due == null) "No dues" else "to pay", if (days != null && days <= 3) FEE_RED else c.onSurface,
                    )
                }
                // Details.
                Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surfaceContainerLow).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    var first = true
                    @Composable fun line(icon: String, tint: Color, content: @Composable () -> Unit, action: (@Composable () -> Unit)? = null) {
                        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.outlineVariant.copy(alpha = 0.5f)))
                        first = false
                        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(tint), contentAlignment = Alignment.Center) { Text(icon, fontSize = 18.sp) }
                            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) { content() }
                            action?.invoke()
                        }
                    }
                    @Composable fun copyLink(s: String) = Text("Copy", Modifier.clickable { copy(s) }.padding(6.dp), color = c.primary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (due != null) line("💳", FEE_RED.copy(alpha = 0.14f), {
                        Column {
                            Text(Profile.rupees(due.amount) + (due.dueDate?.let { " due " + dayMonth(it) } ?: ""), fontWeight = FontWeight.Bold)
                            due.lines.filter { "due date" !in it.lowercase() }.forEach { Text(it.replace("Rs.", "₹"), color = c.onSurfaceVariant, fontSize = 12.sp) }
                        }
                    }, due.dueDate?.takeIf { (days ?: -1) >= 0 }?.let { d ->
                        { Text("⏰", Modifier.clip(CircleShape).clickable {
                            onAddTimer(Event(name = "Fee due " + Profile.rupees(due.amount), startMillis = d.atTime(10, 0).toInstant(AMIZONE_TZ).toEpochMilliseconds(), alarmMinutes = 24 * 60, emoji = "💳"))
                        }.padding(8.dp), fontSize = 20.sp) }
                    })
                    p.email?.let { e -> line("✉️", c.primaryContainer, { Text(e, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }, { copyLink(e) }) }
                    p.libraryId?.let { id ->
                        line("📚", Color(0xFF1D9E75).copy(alpha = 0.18f), {
                            Column { Text("Library ID", color = c.onSurfaceVariant, fontSize = 12.sp); Text(id, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) }
                        }, { copyLink(id) })
                    }
                    p.dob?.let { d -> line("🎂", Color(0xFFEF9F27).copy(alpha = 0.2f), { Text("${d.day} ${monthName(d.month.ordinal)} ${d.year}", fontWeight = FontWeight.SemiBold) }) }
                }
                Text(
                    "From Amizone · updated ${updatedText(p.updatedAt)} · stays on your phone",
                    Modifier.padding(top = 14.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Stat(value: String, label: String, color: Color) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable
private fun Divider() = Box(Modifier.width(1.dp).height(40.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))

private val FEE_RED = Color(0xFFC0392B)
private val MONTHS_LONG = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private fun monthName(i: Int) = MONTHS_LONG[i]

/** "₹1.23L" from one lakh up, else the full amount. */
private fun shortRupees(v: Double): String =
    if (v >= 100_000) "₹" + ((v / 1000).toLong() / 100.0).toString().removeSuffix(".0") + "L" else Profile.rupees(v.toString())
