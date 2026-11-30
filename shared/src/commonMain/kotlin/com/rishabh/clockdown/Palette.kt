package com.rishabh.clockdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

/** The eight card colours (the same values as the Android app's res/values/colors.xml card0..card7, which widgets use). */
private val PALETTE = listOf(
    Color(0xFFEFEAE0), Color(0xFF4A3FE0), Color(0xFF2B4C4F), Color(0xFFE9604A),
    Color(0xFF79C2E0), Color(0xFF7B68E0), Color(0xFFF5D65C), Color(0xFF57B947),
)

val PALETTE_SIZE get() = PALETTE.size

fun paletteColor(index: Int) = PALETTE[index]

/** One accent colour per course, the same on every screen and the widget. */
fun lmsColor(courseId: Int) = courseId.mod(PALETTE_SIZE)

/** The badge's outline: Material's nine-sided cookie on Android; a circle where that shape isn't available (iPhone, for now). */
@Composable
internal expect fun badgeShape(): Shape

/** An emoji on a soft tinted badge. */
@Composable
fun EmojiBadge(emoji: String, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(badgeShape()).background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = (size.value * 0.5f).sp) }
}
