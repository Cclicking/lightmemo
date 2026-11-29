package com.click.lightmemo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.TeachingTip
import com.click.lightmemo.data.TeachingTips
import com.click.lightmemo.ui.utils.isAppDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun teachingTips(): TeachingTips =
    (LocalContext.current.applicationContext as FoodApp).teachingTips

@Composable
internal fun TeachingTips.shouldShow(tip: TeachingTip): Boolean {
    val completedTips by completed.collectAsStateWithLifecycle()
    return completedTips[tip] == false
}

@Composable
internal fun TeachingBubble(
    text: String,
    pointsUp: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val dark = isAppDarkTheme()
    val background = if (dark) colors.surfaceContainerHighest else colors.surfaceContainer
    val foreground = if (dark) colors.onSurfaceContainerHighest else colors.onSurfaceContainer
    val shape = remember(pointsUp) { TeachingBubbleShape(pointsUp) }
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = foreground,
        modifier = modifier
            .widthIn(min = 42.dp, max = 220.dp)
            .dropShadow(
                shape = shape,
                shadow = Shadow(radius = 6.dp, color = Color.Black, alpha = 0.12f, offset = DpOffset(0.dp, 2.dp)),
            )
            .background(background, shape)
            .padding(
                start = 10.dp,
                end = 10.dp,
                top = if (pointsUp) 6.dp + ArrowHeight else 6.dp,
                bottom = if (pointsUp) 6.dp else 6.dp + ArrowHeight,
            ),
    )
}

private val ArrowHeight = 6.dp

private class TeachingBubbleShape(private val pointsUp: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val arrowHeight = ArrowHeight.toPx().coerceAtMost(size.height)
        val top = if (pointsUp) arrowHeight else 0f
        val bottom = if (pointsUp) size.height else size.height - arrowHeight
        val body = Path().apply {
            addRoundRect(RoundRect(0f, top, size.width, bottom, CornerRadius(12.dp.toPx())))
        }
        val inset = 21.dp.toPx().coerceAtMost(size.width / 2f)
        val arrowOnRight = pointsUp == (layoutDirection == LayoutDirection.Ltr)
        val arrowX = if (arrowOnRight) size.width - inset else inset
        val halfWidth = 6.dp.toPx().coerceAtMost(inset)
        val arrow = Path().apply {
            val base = if (pointsUp) top else bottom
            moveTo(arrowX, if (pointsUp) 0f else size.height)
            lineTo(arrowX + halfWidth, base)
            lineTo(arrowX - halfWidth, base)
            close()
        }
        Outline.Generic(Path.combine(PathOperation.Union, body, arrow))
    }
}

@Composable
internal fun TopBarTeachingBubble(text: String?, anchor: @Composable () -> Unit) {
    Layout(content = {
        Box { anchor() }
        if (text != null) TeachingBubble(text, pointsUp = true)
    }) { measurables, constraints ->
        val button = measurables[0].measure(constraints)
        val bubble = measurables.getOrNull(1)?.measure(constraints.copy(minWidth = 0, minHeight = 0))
        // Preserve the button's layout and touch bounds while drawing the hint below it.
        layout(button.width, button.height) {
            button.placeRelative(0, 0)
            bubble?.placeRelative(button.width - bubble.width, button.height + 4.dp.roundToPx())
        }
    }
}
