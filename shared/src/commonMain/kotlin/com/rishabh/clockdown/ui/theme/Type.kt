package com.rishabh.clockdown.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.rishabh.clockdown.shared.Res
import com.rishabh.clockdown.shared.outfit
import org.jetbrains.compose.resources.Font

// Outfit (OFL) as a variable font, so any weight from 300 to 900 is available from one 110 KB file. It lives in the shared
// module's resources (composeResources/font) so the Android and iPhone apps use the same file.
@Composable
private fun outfit(weight: Int) =
    Font(Res.font.outfit, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

@Composable
private fun outfitFamily() = FontFamily(outfit(300), outfit(400), outfit(500), outfit(600), outfit(700), outfit(800), outfit(900))

private fun TextStyle.x(family: FontFamily, weight: FontWeight, spacing: TextUnit = this.letterSpacing) =
    copy(fontFamily = family, fontWeight = weight, letterSpacing = spacing)

/** Expressive typography: larger, heavier headlines with tight tracking; calm regular body text. */
@Composable
fun clockdownTypography(): Typography {
    val f = outfitFamily()
    return remember(f) {
        val base = Typography()
        Typography(
            displayLarge = base.displayLarge.x(f, FontWeight.Black, (-2).sp),
            displayMedium = base.displayMedium.x(f, FontWeight.Black, (-1.5).sp),
            displaySmall = base.displaySmall.x(f, FontWeight.ExtraBold, (-1).sp),
            headlineLarge = base.headlineLarge.x(f, FontWeight.ExtraBold, (-0.5).sp),
            headlineMedium = base.headlineMedium.x(f, FontWeight.Bold, (-0.3).sp),
            headlineSmall = base.headlineSmall.x(f, FontWeight.Bold),
            titleLarge = base.titleLarge.x(f, FontWeight.Bold),
            titleMedium = base.titleMedium.x(f, FontWeight.SemiBold),
            titleSmall = base.titleSmall.x(f, FontWeight.SemiBold),
            bodyLarge = base.bodyLarge.x(f, FontWeight.Normal),
            bodyMedium = base.bodyMedium.x(f, FontWeight.Normal),
            bodySmall = base.bodySmall.x(f, FontWeight.Normal),
            labelLarge = base.labelLarge.x(f, FontWeight.SemiBold),
            labelMedium = base.labelMedium.x(f, FontWeight.SemiBold),
            labelSmall = base.labelSmall.x(f, FontWeight.SemiBold, 0.5.sp),
        )
    }
}
