package com.click.lightmemo.ui.screens

import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Color
import com.click.lightmemo.ui.basic.LiquidTopBarButton
import com.click.lightmemo.ui.utils.isAppDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.components.AppSymbols
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class ConversationMenuState(val anchor: GlassPopupAnchor) {
    var expanded by mutableStateOf(false)
    var surfaceAlpha by mutableFloatStateOf(0f)
    var confirmClear by mutableStateOf(false)
}

@Composable
internal fun rememberConversationMenuState(): ConversationMenuState {
    val anchor = rememberGlassPopupAnchor()
    return remember(anchor) { ConversationMenuState(anchor) }
}

@Composable
internal fun ConversationMenu(
    menu: ConversationMenuState, thread: AssistantThread, plan: TargetPlanViewModel,
    backdrop: com.kyant.backdrop.Backdrop, glassAlpha: Float, shadowAlpha: Float,
) {
    SideEffect { menu.surfaceAlpha = glassAlpha }
    val busy by plan.busy.collectAsState()
    val chat by plan.chat.collectAsState()
    val enabled = !busy && !thread.loading && !thread.sendingMeal && chat?.sending != true
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }
    DisposableEffect(enabled) { onDispose { menu.expanded = false } }
    LiquidTopBarButton(
        onClick = {
            if (enabled && !opening) scope.launch {
                opening = true
                try {
                    // Resolve the three-row viewport before the anchor starts morphing.
                    thread.refresh()
                    if (thread.canSwitch(plan)) menu.expanded = true
                } finally {
                    opening = false
                }
            }
        },
        backdrop = backdrop,
        icon = AppSymbols.AddCircle,
        contentDescription = "对话菜单",
        backdropAlpha = glassAlpha,
        shadowAlpha = shadowAlpha,
        iconTint = if (enabled) Color.Unspecified else MiuixTheme.colorScheme.disabledOnSurface,
        modifier = Modifier.glassPopupAnchor(menu.anchor, 21.dp, floating = glassAlpha > 0f)
            .semantics { if (!enabled) disabled() },
        iconModifier = Modifier.glassPopupAnchorContent(menu.anchor),
    )
}

@Composable
internal fun BoxScope.ConversationPopup(
    menu: ConversationMenuState, thread: AssistantThread, plan: TargetPlanViewModel, backdrop: Backdrop?,
) {
    // The app supplies a standalone NavigationEventDispatcher, so handle Activity back here.
    BackHandler(enabled = menu.expanded) { menu.expanded = false }
    val recent = thread.recent
    LaunchedEffect(thread.id) { menu.confirmClear = false }
    fun select(id: String?) {
        if (!menu.expanded) return
        menu.expanded = false
        thread.select(id, plan)
    }
    // Same scrollable surface as GlassIconDropdownMenu, with a pinned new-chat action.
    GlassTransformPopup(
        show = menu.expanded, onDismissRequest = { menu.expanded = false },
        anchor = menu.anchor, anchorAlpha = menu.surfaceAlpha, backdrop = backdrop,
        anchorContent = {
            Icon(AppSymbols.AddCircle, contentDescription = null, modifier = Modifier.size(24.dp),
                tint = if (isAppDarkTheme()) Color.White.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.85f))
        },
    ) {
        Column(Modifier.width(240.dp)) {
            GlassPopupItem("新对话", onClick = { select(null) }, icon = AppSymbols.Add,
                modifier = Modifier.height(52.dp).zIndex(1f))
            if (recent.isNotEmpty()) {
                LazyColumn(Modifier.height(52.dp * minOf(3, recent.size)).clipToBounds()) {
                    items(recent, key = { it.first }) { (id, title) ->
                        GlassPopupItem(title, onClick = { select(id) }, selected = id == thread.id,
                            modifier = Modifier.height(52.dp))
                    }
                }
            }
            if (recent.size > 3) {
                GlassPopupItem("清空记录", onClick = {
                    menu.expanded = false
                    menu.confirmClear = true
                }, icon = AppSymbols.Delete, modifier = Modifier.height(52.dp))
            }
        }
    }
}

/** Miuix dialog lives inside the Scaffold popup host so it can render above the page. */
@Composable
internal fun ConversationClearDialog(
    menu: ConversationMenuState, thread: AssistantThread, plan: TargetPlanViewModel,
) {
    val recent = thread.recent
    AnimatedOverlayDialog(
        show = menu.confirmClear,
        title = "清空对话记录？",
        summary = "将删除全部 ${recent.size} 条助手对话，无法恢复。已保存的饮食记录和计划会保留。",
        onDismissRequest = { menu.confirmClear = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { menu.confirmClear = false }, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = {
                menu.confirmClear = false
                thread.clearHistory(plan)
            }, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError,
                )) { Text("清空") }
        }
    }
}

@Composable
internal fun AssistantConfirm(show: Boolean, title: String, action: String,
    dismiss: () -> Unit, accept: () -> Unit) {
    AnimatedOverlayDialog(show = show, title = title, onDismissRequest = dismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = dismiss, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = accept, modifier = Modifier.weight(1f),
                colors = if (action == "删除") ButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError,
                ) else ButtonDefaults.buttonColorsPrimary()) { Text(action) }
        }
    }
}
