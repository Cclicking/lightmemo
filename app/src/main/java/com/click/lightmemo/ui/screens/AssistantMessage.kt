package com.click.lightmemo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AssistantMessage(
    turn: Turn?, previousPrompt: String?, answered: Boolean, preview: StateFlow<String>, animate: Boolean, covered: Boolean,
    optionsEnabled: Boolean, onOption: (String) -> Unit, onCustomInput: () -> Unit,
) {
    val visible = remember { MutableTransitionState(!animate).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = visible,
        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { minOf(it / 3, 48) },
    ) {
        if (turn == null) {
            val text by preview.collectAsState()
            StreamingReply(text, covered)
        } else {
            // Keep the question in the conversation, but retire its controls after the answer.
            val plainQuestion = answered || turn.plan != null
            val body = when {
                turn.user && previousPrompt != null -> turn.text.removePrefix("$previousPrompt：")
                plainQuestion && turn.prompt != null && !turn.text.endsWith(turn.prompt.orEmpty()) -> "${turn.text}\n${turn.prompt}"
                else -> turn.text
            }
            ChatBubble(
                body, turn.user, turn.prompt.takeUnless { plainQuestion }, turn.options,
                optionsEnabled = optionsEnabled, onOption = onOption, onCustomInput = onCustomInput,
                spacedMessageText = true, animateQuestion = animate,
            )
        }
    }
}

@Composable
private fun StreamingReply(text: String, covered: Boolean) {
    val color = MiuixTheme.colorScheme.primary
    val pulse = if (!covered) rememberInfiniteTransition(label = "reply") else null
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
    if (text.isBlank()) {
        Row(
            modifier.height(24.dp).semantics { contentDescription = "正在生成回复" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(3) { i ->
                val alpha = pulse?.animateFloat(
                    initialValue = 0.3f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse, StartOffset(i * 150)),
                    label = "dot",
                )
                Box(Modifier.size(7.dp).graphicsLayer { this.alpha = alpha?.value ?: 0.6f }
                    .background(color, CircleShape))
            }
        }
    } else {
        val blink = pulse?.animateFloat(
            initialValue = 1f, targetValue = 0.15f,
            animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "cursor",
        )
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        BasicText(
            text, style = MiuixTheme.textStyles.body1.withChatSpacing().copy(color = MiuixTheme.colorScheme.onSurface),
            onTextLayout = { layout = it },
            modifier = modifier.drawWithContent {
                drawContent()
                val result = layout ?: return@drawWithContent
                val rect = result.getCursorRect(result.layoutInput.text.length)
                drawLine(color, rect.topLeft, rect.bottomLeft, 2.dp.toPx(), alpha = blink?.value ?: 1f)
            },
        )
    }
}
