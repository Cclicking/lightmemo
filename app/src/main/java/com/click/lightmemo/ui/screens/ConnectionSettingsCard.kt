package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.input.KeyboardType
import com.click.lightmemo.ui.components.rememberBoundTextFieldState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.TextFieldPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ConnectionSettingsCard(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        // rc08 sets Medium on values using headline1. Keep labels on the default main style.
        val styles = MiuixTheme.textStyles
        val regular = remember { FontFamily(android.graphics.Typeface.DEFAULT) }
        val valueStyle = styles.headline1.copy(fontFamily = regular, fontSynthesis = FontSynthesis.None)
        MiuixTheme(textStyles = styles.copy(headline1 = valueStyle)) {
            Column { content() }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CredentialPreference(
    title: String,
    placeholder: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
) {
    val editor = rememberBoundTextFieldState(value, onChange)
    // The masked state is display-only and never flows back into the saved credential.
    val mask = remember(value.isEmpty()) { TextFieldState(if (value.isEmpty()) "" else "••••••••") }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    var keyboardWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(focused, imeVisible) {
        // Switching the active editor while it owns focus would reopen the IME.
        if (focused && keyboardWasOpen && !imeVisible) {
            // Switching keyboard types briefly hides the IME. A new show event cancels this effect.
            delay(250)
            focusManager.clearFocus()
        }
        keyboardWasOpen = focused && imeVisible
    }
    TextFieldPreference(
        state = if (enabled && focused) editor else mask,
        title = title,
        placeholder = placeholder,
        enabled = enabled,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        inputTransformation = if (focused) null else androidx.compose.foundation.text.input.InputTransformation {
            revertAllChanges()
        },
    )
}
