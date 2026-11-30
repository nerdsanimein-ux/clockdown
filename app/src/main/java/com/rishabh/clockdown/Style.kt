package com.rishabh.clockdown

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource

// Card palette shared by the app and the widgets (colors.xml card0..7, drawables widget_bg_0..7).
private val CARD_COLORS = intArrayOf(R.color.card0, R.color.card1, R.color.card2, R.color.card3, R.color.card4, R.color.card5, R.color.card6, R.color.card7)
val WIDGET_BGS = intArrayOf(
    R.drawable.widget_bg_0, R.drawable.widget_bg_1, R.drawable.widget_bg_2, R.drawable.widget_bg_3,
    R.drawable.widget_bg_4, R.drawable.widget_bg_5, R.drawable.widget_bg_6, R.drawable.widget_bg_7,
)

fun cardColor(ctx: Context, index: Int) = ctx.getColor(CARD_COLORS[index])

// The rest (colour and style picks, emoji, onColor, leftText) is in the shared module: StyleCore.kt.
