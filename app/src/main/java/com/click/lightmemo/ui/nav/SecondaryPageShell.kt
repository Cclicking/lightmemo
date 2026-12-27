package com.click.lightmemo.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import com.click.lightmemo.ui.components.LocalGlassControlsBackdrop
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.click.lightmemo.LocalGlassSupported
import com.click.lightmemo.ui.basic.CollapsibleTopAppBar
import com.click.lightmemo.ui.basic.LiquidTopBarButton
import com.click.lightmemo.ui.basic.ProgressiveBlurTopBar
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.basic.rememberSharedScrollBehavior
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop as liquidGlassLayerBackdrop
import com.kyant.backdrop.isRenderEffectSupported
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Full-screen secondary page shell, matching NexioSchedule secondary Activities:
 * own Scaffold + collapsible top bar + back, opaque surface, no bottom bar.
 */
@Composable
fun SecondaryPageShell(
    title: String,
    onBack: () -> Unit,
    endAction: @Composable ((backdrop: Backdrop, backdropAlpha: Float, shadowAlpha: Float) -> Unit)? = null,
    headerBlurOverhang: Dp = Dp.Unspecified,
    alwaysShowHeaderBlur: Boolean = false,
    headerBelowTitle: @Composable ((SharedScrollBehavior) -> Unit)? = null,
    content: @Composable (padding: PaddingValues, scrollBehavior: SharedScrollBehavior) -> Unit,
) {
    val glassSupported = LocalGlassSupported.current
    val blurWholeHeader = headerBlurOverhang != Dp.Unspecified
    val recordBackdrop = glassSupported || (blurWholeHeader && isRenderEffectSupported())
    val backgroundColor = MiuixTheme.colorScheme.surface
    val backdrop = rememberLayerBackdrop()
    val liquidGlassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val scrollBehavior = rememberSharedScrollBehavior()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            var topBarBlurAlpha by remember { mutableFloatStateOf(0f) }
            val collapseAlpha = if (blurWholeHeader) scrollBehavior.state.collapsedFraction else 0f
            ProgressiveBlurTopBar(
                backdrop = liquidGlassBackdrop,
                blurAlpha = if (alwaysShowHeaderBlur) 1f else maxOf(topBarBlurAlpha, collapseAlpha),
                tintIntensity = if (blurWholeHeader) 0.4f else 0.2f,
                bottomOverhang = headerBlurOverhang,
            ) {
                Column {
                    CollapsibleTopAppBar(
                        title = title,
                        largeTitle = title,
                        showGradientOverlay = !blurWholeHeader,
                        scrollBehavior = scrollBehavior,
                        endAction = endAction?.let { slot ->
                            { backdropAlpha, shadowAlpha ->
                                slot(liquidGlassBackdrop, backdropAlpha, shadowAlpha)
                            }
                        },
                        onAlphaChanged = { bd, _ -> topBarBlurAlpha = bd },
                        startAction = { backdropAlpha, shadowAlpha ->
                            LiquidTopBarButton(
                                onClick = onBack,
                                backdrop = liquidGlassBackdrop,
                                icon = MiuixIcons.ChevronBackward,
                                contentDescription = "返回",
                                iconSize = 25.dp,
                                iconOffset = DpOffset(x = (-2).dp, y = 0.dp),
                                backdropAlpha = backdropAlpha,
                                shadowAlpha = shadowAlpha,
                            )
                        },
                    )
                    headerBelowTitle?.invoke(scrollBehavior)
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (recordBackdrop) {
                            Modifier.liquidGlassLayerBackdrop(liquidGlassBackdrop)
                        } else {
                            Modifier
                        },
                    )
                    // Both backdrop recorders need the opaque surface behind the content.
                    .background(backgroundColor),
            ) {
                CompositionLocalProvider(LocalGlassControlsBackdrop provides backdrop) {
                    content(padding, scrollBehavior)
                }
            }
        }
    }
}
