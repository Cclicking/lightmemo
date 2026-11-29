package com.click.lightmemo.ui.basic

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.runtimeShaderEffect
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ProgressiveBlurTopBar(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    height: Dp = Dp.Unspecified,
    tintIntensity: Float = 0.2f,
    tintColor: Color = MiuixTheme.colorScheme.surface,
    blurAlpha: Float = 1f,
    bottomOverhang: Dp = Dp.Unspecified,
    content: @Composable BoxScope.() -> Unit
) {
    val totalHeight = if (height != Dp.Unspecified) {
        height
    } else {
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        if (statusBarHeight > 0.dp) 80.dp + statusBarHeight else 120.dp
    }

    Box(modifier = modifier) {
        // Allow the gradient to overlap the scrolling content without reserving that space.
        val backdropSize = if (bottomOverhang != Dp.Unspecified) {
            Modifier.matchParentSize().layout { measurable, constraints ->
                val headerHeight = constraints.maxHeight
                val layerHeight = headerHeight + bottomOverhang.roundToPx()
                val backdrop = measurable.measure(constraints.copy(minHeight = layerHeight, maxHeight = layerHeight))
                layout(backdrop.width, headerHeight) { backdrop.placeRelative(0, 0) }
            }
        } else Modifier.fillMaxWidth().height(totalHeight)
        if (Build.VERSION.SDK_INT >= 33) {
            Box(
                modifier = backdropSize
                    .graphicsLayer { alpha = blurAlpha }
                    .drawPlainBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            val fadeHeight = if (bottomOverhang != Dp.Unspecified) bottomOverhang.toPx() else 0f
                            blur(4f.dp.toPx())
                            runtimeShaderEffect(
                                "ProgressiveBlurAlphaMask",
                                """
    uniform shader content;
    uniform float2 size;
    layout(color) uniform half4 tint;
    uniform float tintIntensity;
    uniform float fadeHeight;

    half4 main(float2 coord) {
        float fadeStart = max(size.y - fadeHeight, 0.0);
        float blurStart = fadeHeight > 0.0 ? fadeStart : size.y * 0.6;
        float tintStart = fadeHeight > 0.0 ? fadeStart : size.y * 0.7;
        float blurAlpha = 1.0 - smoothstep(blurStart, size.y, coord.y);
        float tintAlpha = 1.0 - smoothstep(tintStart, size.y, coord.y);
        return mix(content.eval(coord) * blurAlpha, tint * tintAlpha, tintIntensity);
    }""",
                                "content"
                            ) {
                                setFloatUniform(
                                    "size",
                                    size.width * downsampleScale,
                                    size.height * downsampleScale
                                )
                                setColorUniform("tint", tintColor)
                                setFloatUniform("tintIntensity", tintIntensity)
                                setFloatUniform("fadeHeight", fadeHeight * downsampleScale)
                            }
                        }
                    )
            )
        } else {
            val gradientColor = MiuixTheme.colorScheme.surface
            Box(
                modifier = backdropSize
                    .graphicsLayer { alpha = blurAlpha }
                    .drawWithCache {
                        val brush = if (bottomOverhang != Dp.Unspecified && bottomOverhang > 0.dp) {
                            Brush.verticalGradient(
                                colors = listOf(gradientColor.copy(alpha = 0.9f), Color.Transparent),
                                startY = (size.height - bottomOverhang.toPx()).coerceAtLeast(0f),
                            )
                        } else {
                            Brush.verticalGradient(
                                0.0f to gradientColor.copy(alpha = 0.9f),
                                0.4f to gradientColor.copy(alpha = 0.82f),
                                0.7f to gradientColor.copy(alpha = 0.6f),
                                1.0f to gradientColor.copy(alpha = 0.0f)
                            )
                        }
                        onDrawBehind { drawRect(brush) }
                    }
            )
        }
        content()
    }
}
