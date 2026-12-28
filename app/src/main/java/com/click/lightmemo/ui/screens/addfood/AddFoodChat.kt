package com.click.lightmemo.ui.screens

import com.click.lightmemo.ui.components.AppSymbols
import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.click.lightmemo.R
import com.click.lightmemo.ui.basic.fadeOnPress
import com.click.lightmemo.ui.utils.isAppDarkTheme
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun Modifier.chatFooterGradient(): Modifier {
    val color = if (isAppDarkTheme()) Color.Black else Color.White
    return background(Brush.verticalGradient(0f to color.copy(alpha = 0f), 0.55f to color.copy(alpha = 0.85f), 1f to color))
}

@Composable
internal fun AssistantChatInput(
    input: String,
    label: String,
    enabled: Boolean,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
    glass: Boolean = false,
    onStop: (() -> Unit)? = null,
    animateAction: Boolean = false,
    capsule: Boolean = false,
    selectionRevision: Int = 0,
    beforeSend: (@Composable () -> Unit)? = null,
) {
    val canSend = onStop == null && enabled && input.isNotBlank()
    val actionEnabled = canSend || onStop != null
    val inputStyle = when {
        capsule -> MiuixTheme.textStyles.main.copy(fontSize = 15.5.sp, lineHeight = 22.sp).withChatSpacing()
        floating -> MiuixTheme.textStyles.main.withChatSpacing()
        else -> MiuixTheme.textStyles.main
    }
    // A repeated example should also reset a manually moved cursor.
    var editor by remember(selectionRevision) {
        mutableStateOf(TextFieldValue(input, TextRange(input.length)))
    }
    val value = if (editor.text == input) editor else TextFieldValue(input, TextRange(input.length))
    androidx.compose.runtime.SideEffect { editor = value }
    Box {
        TextField(
            value = value,
            onValueChange = { next ->
                editor = next
                if (next.text != input) onInputChange(next.text)
            },
            label = if (capsule) "" else label,
            useLabelAsPlaceholder = true,
            enabled = enabled || onStop != null,
            readOnly = onStop != null,
            singleLine = false,
            maxLines = 3,
            insideMargin = if (capsule) androidx.compose.ui.unit.DpSize(16.dp, 8.dp) else top.yukonga.miuix.kmp.basic.TextFieldDefaults.InsideMargin,
            colors = if (glass) top.yukonga.miuix.kmp.basic.TextFieldDefaults.textFieldColors(
                backgroundColor = Color.Transparent, borderColor = Color.Transparent,
            ) else sheetFieldColors(),
            cornerRadius = if (capsule) 32.dp else if (floating) 24.dp else top.yukonga.miuix.kmp.basic.TextFieldDefaults.CornerRadius,
            textStyle = inputStyle,
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
            trailingIcon = if (input.isBlank() && !floating && onStop == null) null else ({
                Row(verticalAlignment = Alignment.CenterVertically) {
                    beforeSend?.invoke()
                    val press = remember { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(if (capsule) PaddingValues() else PaddingValues(end = 6.dp, top = 4.dp, bottom = 4.dp))
                            .size(48.dp).clickable(
                                interactionSource = press, indication = null, enabled = actionEnabled,
                                role = androidx.compose.ui.semantics.Role.Button, onClick = onStop ?: onSend,
                            ).semantics {
                                if (!actionEnabled) disabled()
                                if (onStop != null) contentDescription = "停止生成"
                            },
                    ) {
                        Box(
                            modifier = Modifier.size(24.dp).fadeOnPress(press).background(
                                color = if (canSend) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.3f),
                                shape = CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            @Composable
                            fun actionIcon(stopping: Boolean) {
                                if (stopping) {
                                    Box(Modifier.size(9.dp).background(
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary, RoundedCornerShape(2.dp),
                                    ))
                                } else {
                                    Icon(painter = painterResource(R.drawable.ic_chat_send),
                                        contentDescription = "发送", tint = MiuixTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp))
                                }
                            }
                            if (animateAction) {
                                AnimatedContent(
                                    targetState = onStop != null,
                                    transitionSpec = {
                                        (scaleIn(tween(160)) + fadeIn(tween(160))) togetherWith
                                            (scaleOut(tween(160)) + fadeOut(tween(160)))
                                    },
                                    contentAlignment = Alignment.Center, label = "sendOrStop",
                                ) { actionIcon(it) }
                            } else actionIcon(onStop != null)
                        }
                    }
                }
            }),
            modifier = modifier.fillMaxWidth(),
        )
        // Miuix renders its built-in label at a fixed size independent of textStyle.
        if (capsule && input.isEmpty()) {
            Text(
                label, style = inputStyle, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart)
                    .padding(start = 16.dp, end = if (beforeSend == null) 52.dp else 96.dp),
            )
        }
    }
}

@Composable
internal fun ChatBubble(
    text: String,
    fromUser: Boolean,
    question: String? = null,
    answerOptions: List<String> = emptyList(),
    optionsEnabled: Boolean = false,
    onOption: (String) -> Unit = {},
    onCustomInput: () -> Unit = {},
    spacedMessageText: Boolean = false,
    animateQuestion: Boolean = false,
) {
    val bodyStyle = MiuixTheme.textStyles.body1
    val messageStyle = if (spacedMessageText) bodyStyle.withChatSpacing() else bodyStyle
    if (fromUser) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Card(modifier = Modifier.widthIn(max = maxWidth * 0.9f), cornerRadius = 20.dp,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                Text(text, style = messageStyle)
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text, style = messageStyle)
            if (question != null) {
                val questionStyle = bodyStyle.withChatSpacing()
                var selectedOption by rememberSaveable(question, answerOptions) { mutableStateOf<String?>(null) }
                ReplyEntrance(animateQuestion) {
                    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp,
                        insideMargin = PaddingValues(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val canConfirm = optionsEnabled && selectedOption != "自行输入" && selectedOption in answerOptions
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(question, modifier = Modifier.weight(1f), style = questionStyle)
                                IconButton(
                                    onClick = { selectedOption?.let(onOption) },
                                    enabled = canConfirm,
                                    minWidth = 44.dp,
                                    minHeight = 44.dp,
                                    cornerRadius = 22.dp,
                                    modifier = Modifier.semantics {
                                        contentDescription = "确认选择"
                                        if (!canConfirm) disabled()
                                    },
                                ) {
                                    Icon(AppSymbols.Ok, contentDescription = null, modifier = Modifier.size(18.dp),
                                        tint = if (canConfirm) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.disabledOnSurface)
                                }
                            }
                            Column(Modifier.fillMaxWidth()) {
                                (answerOptions + "自行输入").forEach { option ->
                                    val interactionSource = remember { MutableInteractionSource() }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                                            .toggleable(
                                                value = selectedOption == option,
                                                enabled = optionsEnabled,
                                                interactionSource = interactionSource,
                                                indication = null,
                                                role = Role.Checkbox,
                                                onValueChange = { checked ->
                                                    selectedOption = option.takeIf { checked }
                                                    if (checked && option == "自行输入") onCustomInput()
                                                },
                                            )
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Checkbox(state = if (selectedOption == option) ToggleableState.On else ToggleableState.Off,
                                            onClick = null,
                                            enabled = optionsEnabled,
                                            modifier = Modifier.clearAndSetSemantics {}.scale(0.72f))
                                        Text(
                                            option,
                                            modifier = Modifier.weight(1f).fadeOnPress(interactionSource),
                                            style = questionStyle,
                                            color = if (optionsEnabled) MiuixTheme.colorScheme.onSurface
                                            else MiuixTheme.colorScheme.disabledOnSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReplyEntrance(animate: Boolean, content: @Composable () -> Unit) {
    val visible = remember { MutableTransitionState(!animate).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = visible,
        enter = fadeIn(tween(240)) + expandVertically(tween(240), expandFrom = Alignment.Top),
    ) { content() }
}

internal fun TextStyle.withChatSpacing() = copy(
    letterSpacing = 0.35.sp,
    lineHeight = if (lineHeight.isSpecified) lineHeight * 1.10f else fontSize * 1.42f,
)
