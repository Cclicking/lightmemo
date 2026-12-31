package com.click.lightmemo.ui.components

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow

// Keep selection and IME composition intact when the owner echoes an edit.
@Composable
internal fun rememberBoundTextFieldState(
    value: String,
    onChange: (String) -> Unit,
    resetKey: Any? = null,
): TextFieldState {
    val state = remember(resetKey) { TextFieldState(value) }
    val binding = remember(state) { TextBinding(value) }
    val notifyChange by rememberUpdatedState(onChange)
    DisposableEffect(state, value) {
        // A newer keystroke may already be in the editor when the owner echoes this edit.
        if (value != binding.lastValue) {
            binding.lastValue = value
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
        onDispose {}
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (text != binding.lastValue) {
                binding.lastValue = text
                notifyChange(text)
            }
        }
    }
    return state
}

private class TextBinding(var lastValue: String)

internal val passwordMask = OutputTransformation {
    for (index in 0 until length) replace(index, index + 1, "•")
}
