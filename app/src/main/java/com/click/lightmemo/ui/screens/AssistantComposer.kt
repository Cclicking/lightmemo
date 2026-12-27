package com.click.lightmemo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.shape.RoundedCornerShape
import com.click.lightmemo.ui.components.navigationGlass
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.click.lightmemo.ui.components.AppSymbols
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AssistantWelcome(enabled: Boolean, onExample: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp, 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.widthIn(max = 416.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("今天想怎么吃？", style = MiuixTheme.textStyles.title2)
            Text("我可以帮你记录饮食、制定饮食计划", style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(24.dp))
        listOf("早餐吃了两个鸡蛋和牛奶", "帮我制定一周减脂计划").forEach { example ->
            Button(
                onClick = { onExample(example) }, enabled = enabled,
                modifier = Modifier.widthIn(max = 416.dp).fillMaxWidth(),
                minHeight = 52.dp, cornerRadius = 18.dp,
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(example, style = MiuixTheme.textStyles.body1, modifier = Modifier.weight(1f))
                    Icon(AppSymbols.ChevronForward, contentDescription = null, modifier = Modifier.size(18.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
internal fun AssistantComposer(
    thread: AssistantThread, enabled: Boolean, focus: FocusRequester, backdrop: com.kyant.backdrop.Backdrop?,
    onDishes: () -> Unit, onBrowse: () -> Unit, onPlan: () -> Unit,
    onSend: () -> Unit, onStop: (() -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
        AnimatedVisibility(
            visible = thread.turns.isEmpty(),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                @Composable
                fun Shortcut(label: String, active: Boolean = true, action: () -> Unit) {
                    Button(onClick = action, enabled = active, minWidth = 56.dp, minHeight = 42.dp,
                        cornerRadius = 21.dp, insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(label, style = MiuixTheme.textStyles.body2)
                    }
                }
                Shortcut("吃什么", action = onDishes)
                Shortcut("计划浏览", action = onBrowse)
                Shortcut("制定计划", enabled, onPlan)
            }
        }
        AssistantChatInput(
            thread.input, when {
                thread.pendingDates != null -> "输入目标、日期或回复…"
                thread.planning -> "回复助手…"
                else -> "输入消息…"
            },
            enabled = enabled, onInputChange = { thread.input = it },
            onSend = onSend, floating = true, glass = backdrop != null,
            modifier = Modifier.focusRequester(focus).then(
                if (backdrop != null) Modifier.navigationGlass(backdrop, RoundedCornerShape(24.dp)) else Modifier,
            ),
            onStop = onStop, animateAction = true,
        )
    }
}
