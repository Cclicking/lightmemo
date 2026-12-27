package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.basic.LiquidTopBarButton
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import com.kyant.backdrop.Backdrop
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val conversationIcon by lazy {
    ImageVector.Builder("Conversations", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            for (x in listOf(5f, 12f, 19f)) {
                moveTo(x - 1.8f, 12f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, 3.6f, 0f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, -3.6f, 0f)
                close()
            }
        }
    }.build()
}

@Composable
internal fun ConversationMenu(
    thread: AssistantThread, plan: TargetPlanViewModel, backdrop: Backdrop,
    glassAlpha: Float, shadowAlpha: Float,
) {
    val busy by plan.busy.collectAsState()
    val chat by plan.chat.collectAsState()
    val enabled = !busy && !thread.loading && !thread.sendingMeal && chat?.sending != true
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) expanded = false }
    Box {
        LiquidTopBarButton(
            onClick = { if (enabled) { thread.refresh(); expanded = true } },
            backdrop = backdrop, icon = conversationIcon, contentDescription = "对话菜单",
            backdropAlpha = glassAlpha, shadowAlpha = shadowAlpha,
            modifier = Modifier.semantics { if (!enabled) disabled() },
            iconTint = if (enabled) Color.Unspecified else MiuixTheme.colorScheme.disabledOnSurface,
        )
        val entries = buildList {
            add(DropdownEntry(items = listOf(DropdownItem(text = "＋  新对话",
                onClick = { thread.select(null, plan) }))))
            if (thread.recent.isNotEmpty()) add(DropdownEntry(items = thread.recent.map { (key, title) ->
                DropdownItem(text = title, selected = thread.id == key,
                    onClick = { thread.select(key, plan) })
            }))
        }
        OverlayDropdownPopup(
            entries = entries, show = expanded, onDismiss = { expanded = false },
            onDismissFinished = {}, maxHeight = 352.dp,
            dropdownColors = DropdownDefaults.dropdownColors(),
            renderInRootScaffold = true, collapseOnSelection = true,
        )
    }
}
