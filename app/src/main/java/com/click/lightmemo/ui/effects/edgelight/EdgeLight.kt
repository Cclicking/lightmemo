package com.click.lightmemo.ui.effects.edgelight

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.utils.isAppDarkTheme

@Immutable
data class EdgeLight(
    val color: Color,
    val width: Dp = 0.28.dp,
    val blurRadius: Dp = 0.8.dp,
)

@Composable
fun rememberDefaultEdgeLight(): EdgeLight {
    val isDarkTheme = isAppDarkTheme()
    return remember(isDarkTheme) {
        EdgeLight(color = Color.White.copy(alpha = if (isDarkTheme) 0.4f else 0.7f))
    }
}

@Composable
fun rememberLiquidTopBarButtonEdgeLight(): EdgeLight {
    val isDarkTheme = isAppDarkTheme()
    return remember(isDarkTheme) {
        EdgeLight(
            color = Color.White.copy(alpha = if (isDarkTheme) 0.32f else 0.8f),
            width = 0.15.dp,
            blurRadius = 0.5.dp,
        )
    }
}
