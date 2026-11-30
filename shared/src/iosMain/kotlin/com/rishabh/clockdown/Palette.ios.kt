package com.rishabh.clockdown

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape

// Compose on iPhone keeps Material's shape library internal for now, so badges are round there.
@Composable
internal actual fun badgeShape(): Shape = CircleShape
