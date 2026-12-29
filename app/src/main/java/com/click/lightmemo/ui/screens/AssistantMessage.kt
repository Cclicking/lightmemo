package com.click.lightmemo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ThinkingTransition(
    pending: Boolean, preview: StateFlow<String>, covered: Boolean, content: @Composable () -> Unit,
) {
    // Only a slot that started as a pending reply needs an exit transition.
    if (!remember { pending }) {
        content()
        return
    }
    val thinking = if (pending) {
        val current = preview.collectAsState()
        remember(current) { derivedStateOf { current.value.isBlank() } }.value
    } else false
    AnimatedContent(
        targetState = thinking,
        transitionSpec = { (fadeIn(tween(90, delayMillis = 80)) togetherWith fadeOut(tween(110))).using(null) },
        label = "thinking",
    ) { waiting ->
        if (waiting) ThinkingLabel(covered) else content()
    }
}

@Composable
private fun ThinkingLabel(covered: Boolean) {
    val colors = MiuixTheme.colorScheme
    val sweep = if (covered) null else rememberInfiniteTransition(label = "thinking light").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850, delayMillis = 2150, easing = LinearEasing)),
        label = "light position",
    )
    var width by remember { mutableIntStateOf(0) }
    val base = colors.onSurfaceVariantSummary
    val style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp, color = base)
    val progress = sweep?.value ?: 0f
    val textStyle = if (width > 0) {
        val radius = width * 0.22f
        val x = (width + 2 * radius) * progress - radius
        // The stops already carry the theme opacity. Applying it again fades the whole label.
        style.copy(
            brush = Brush.linearGradient(
                listOf(base, lerp(base, colors.onSurface, 0.65f), base),
                Offset(x - radius, 0f), Offset(x + radius, 0f),
            ),
            alpha = 1f,
        )
    } else style
    val body = MiuixTheme.textStyles.body1.withChatSpacing()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val firstLine = remember(measurer, body, density) {
        with(density) { measurer.measure("正在思考", body, maxLines = 1).size.height.toDp() }
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).heightIn(min = firstLine),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText("正在思考", style = textStyle, modifier = Modifier.onSizeChanged { width = it.width })
    }
}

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
    if (text.isBlank()) return
    val pulse = if (!covered) rememberInfiniteTransition(label = "reply") else null
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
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
