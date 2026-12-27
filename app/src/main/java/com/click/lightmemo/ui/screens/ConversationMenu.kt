package com.click.lightmemo.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.components.AppSymbols
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class ConversationMenuState {
    var expanded by mutableStateOf(false)
    var bounds by mutableStateOf(Rect.Zero)
}

@Composable
internal fun ConversationMenu(
    menu: ConversationMenuState, thread: AssistantThread, plan: TargetPlanViewModel, backdrop: Backdrop?,
) {
    val busy by plan.busy.collectAsState()
    val chat by plan.chat.collectAsState()
    val enabled = !busy && !thread.loading && !thread.sendingMeal && chat?.sending != true
    DisposableEffect(enabled) { onDispose { menu.expanded = false } }
    Box(Modifier.onGloballyPositioned { menu.bounds = it.boundsInWindow() }) {
        GlassIconButton(
            onClick = { if (enabled) { thread.refresh(); menu.expanded = true } },
            backdrop = backdrop,
            modifier = Modifier.semantics { if (!enabled) disabled() },
        ) {
            Icon(AppSymbols.AddCircle, "对话菜单", Modifier.size(24.dp),
                tint = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface)
        }
    }
}

@Composable
internal fun BoxScope.ConversationPopup(
    menu: ConversationMenuState, thread: AssistantThread, plan: TargetPlanViewModel, backdrop: Backdrop?,
) {
    // Recreate the intrinsic size cache when asynchronous history changes the row count.
    val recent = thread.recent
    val rows = minOf(3, recent.size)
    key(rows) {
        GlassPopup(
            show = menu.expanded, onDismissRequest = { menu.expanded = false },
            anchorBounds = menu.bounds, backdrop = backdrop,
        ) {
            @Composable
            fun Entry(key: String?, title: String) {
                Box(Modifier.zIndex(if (key == null) 1f else 0f).fillMaxWidth().height(52.dp).clickable {
                    if (menu.expanded) {
                        menu.expanded = false
                        thread.select(key, plan)
                    }
                }.padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (key == thread.id) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
                }
            }
            Column(Modifier.width(240.dp)) {
                Entry(null, "＋  新对话")
                if (recent.isNotEmpty()) {
                    LazyColumn(Modifier.height(52.dp * rows).clipToBounds()) {
                        items(recent, key = { it.first }) { (key, title) -> Entry(key, title) }
                    }
                }
            }
        }
    }
}
