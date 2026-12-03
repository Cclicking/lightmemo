package com.click.lightmemo.ui.basic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun Modifier.fadeOnPress(interactionSource: InteractionSource?): Modifier {
    if (interactionSource == null) return this

    val feedback = remember(interactionSource) { ContentPressFeedback() }
    LaunchedEffect(interactionSource) {
        feedback.observe(interactionSource)
    }
    return graphicsLayer { alpha = feedback.alpha }
}

internal data object ContentPressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = ContentPressNode(interactionSource)
}

private class ContentPressNode(private val interactionSource: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val feedback = ContentPressFeedback()
    private val paint = Paint()

    override fun onAttach() {
        coroutineScope.launch { feedback.observe(interactionSource) }
    }

    override fun ContentDrawScope.draw() {
        val alpha = feedback.alpha
        if (alpha == 1f) {
            drawContent()
        } else {
            paint.alpha = alpha
            drawContext.canvas.withSaveLayer(Rect(Offset.Zero, size), paint) { drawContent() }
        }
    }
}

private class ContentPressFeedback {
    private val pressAlpha = Animatable(1f)
    private var focused by mutableStateOf(false)

    val alpha: Float get() = minOf(pressAlpha.value, if (focused) 0.7f else 1f)

    suspend fun observe(interactionSource: InteractionSource): Unit = coroutineScope {
        pressAlpha.snapTo(1f)
        focused = false
        val focuses = mutableSetOf<FocusInteraction.Focus>()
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
                is FocusInteraction.Focus -> {
                    focuses.add(interaction)
                    focused = true
                }
                is FocusInteraction.Unfocus -> {
                    focuses.remove(interaction.focus)
                    focused = focuses.isNotEmpty()
                }
                else -> Unit
            }
        }
    }
}
