package com.click.lightmemo.ui.basic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.fadeOnPress(interactionSource: InteractionSource?): Modifier {
    if (interactionSource == null) return this

    val focused by interactionSource.collectIsFocusedAsState()
    val pressAlpha = remember(interactionSource) { Animatable(1f) }
    LaunchedEffect(interactionSource) {
        var release: Job? = null
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    release?.cancel()
                    pressAlpha.snapTo(0.45f)
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    release?.cancel()
                    release = launch { pressAlpha.animateTo(1f, tween(120)) }
                }
                else -> Unit
            }
        }
    }
    return graphicsLayer {
        alpha = minOf(pressAlpha.value, if (focused) 0.7f else 1f)
    }
}
