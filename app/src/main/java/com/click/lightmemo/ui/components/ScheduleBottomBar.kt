package com.click.lightmemo.ui.components

import androidx.compose.foundation.shape.CornerSize
import com.kyant.backdrop.internal.ShapeProvider
import com.kyant.backdrop.shadow.Shadow
import com.kyant.backdrop.shadow.ShadowElement
import top.yukonga.miuix.kmp.material.GlassShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Keeps the day icon correct even when the app stays open across midnight. */
@Composable
private fun rememberTodayIcon(): ImageVector {
    val dayOfMonth by produceState(initialValue = LocalDate.now().dayOfMonth) {
        while (true) {
            val now = LocalDateTime.now()
            value = now.dayOfMonth
            val nextDay = now.toLocalDate().plusDays(1).atStartOfDay()
            delay(Duration.between(now, nextDay).toMillis().coerceAtLeast(1L))
        }
    }
    return AppIcons.today(dayOfMonth)
}

@Composable
internal fun floatingBarBottomPadding(): androidx.compose.ui.unit.Dp {
    val density = LocalDensity.current
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility
        .union(WindowInsets.captionBar)
        .union(WindowInsets.displayCutout)
        .getBottom(density)
    return with(density) { bottomInset.toDp() }.coerceAtLeast(24.dp)
}

@Composable
internal fun ScheduleBottomBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop?,
    addButton: @Composable () -> Unit = {},
) {
    val hapticFeedback = LocalHapticFeedback.current
    val onSelect: (Int) -> Unit = { idx ->
        if (idx != selectedTab) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
            onTabSelected(idx)
        }
    }

    val todayIcon = rememberTodayIcon()
    val surface = MiuixTheme.colorScheme.surface
    val bottomPadding = floatingBarBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface)))
            }
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(NavigationGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassNavigationBar(
                items = listOf(
                    GlassNavigationItem(todayIcon, "今日"),
                    GlassNavigationItem(AppIcons.stats, "统计"),
                    GlassNavigationItem(AppIcons.assistant, "助手"),
                ),
                selectedIndex = selectedTab,
                onSelect = onSelect,
                backdrop = backdrop,
                shape = floatingCapsule,
                shadow = null,
                modifier = Modifier.fillMaxWidth(NavigationTabFraction).floatingCapsuleShadow(),
                defaultWindowInsetsPadding = false,
            )
            addButton()
        }
    }
}

internal val floatingCapsule = CornerSize(50).let { GlassShape(it, it, it, it) }

// Keep the original blurred projection independent of the MIUIX glass material.
@Composable
internal fun Modifier.floatingCapsuleShadow(): Modifier = then(
    androidx.compose.runtime.remember {
        ShadowElement(ShapeProvider { floatingCapsule }) { Shadow.Default }
    }
)

internal const val NavigationTabFraction = 0.63f
internal val NavigationGap = 12.dp
internal val NavigationAddWidth = 56.dp
internal val NavigationAddHeight = GlassNavigationBarDefaults.Height
