package com.click.lightmemo.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import com.click.lightmemo.ui.utils.isAppDarkTheme
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.components.AppSymbols
import com.click.lightmemo.viewmodel.TodayViewModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TodayUndoToast(vm: TodayViewModel, backdrop: Backdrop?, modifier: Modifier = Modifier) {
    val pending by vm.undo.collectAsState()
    val busy by vm.busy.collectAsState()
    AnimatedContent(
        targetState = pending,
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = { (fadeIn() + slideInVertically { it / 3 }) togetherWith fadeOut() },
        label = "todayUndo",
    ) { action ->
        if (action != null) {
            val foreground = MiuixTheme.colorScheme.onSurface
            val surface = if (isAppDarkTheme()) Color(0xFF303033) else Color.White
            val shape = RoundedCornerShape(16.dp)
            val corner = CornerSize(16.dp)
            Row(
                Modifier.shadow(8.dp, shape, clip = false)
                    .glassPanel(
                        backdrop = backdrop,
                        shape = GlassShape(corner, corner, corner, corner),
                        material = GlassNavigationBarDefaults.material(),
                        stroke = GlassNavigationBarDefaults.stroke(),
                        shadow = null,
                        shading = false,
                        fallback = Modifier.clip(shape).background(surface)
                            .border(0.5.dp, foreground.copy(alpha = .08f), shape),
                    )
                    .background(surface.copy(alpha = .52f), shape)
                    .padding(start = 20.dp, end = 3.dp, top = 2.dp, bottom = 2.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(action.message, style = MiuixTheme.textStyles.subtitle, color = foreground,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp))
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .clickable(enabled = !busy && action === pending, role = Role.Button) {
                            vm.undoAction(action)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppSymbols.Undo, "撤回", tint = foreground,
                        modifier = Modifier.size(21.dp))
                }
            }
        }
    }
}
