package com.click.lightmemo.ui.effects.edgelight

import android.graphics.BlurMaskFilter
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

private data class EdgeLightElement(
    val shape: Shape,
    val edgeLight: EdgeLight,
) : ModifierNodeElement<EdgeLightNode>() {

    override fun create(): EdgeLightNode {
        return EdgeLightNode(shape, edgeLight)
    }

    override fun update(node: EdgeLightNode) {
        node.shape = shape
        node.edgeLight = edgeLight
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "edgeLight"
        properties["shape"] = shape
        properties["edgeLight"] = edgeLight
    }
}

private class EdgeLightNode(
    var shape: Shape,
    var edgeLight: EdgeLight,
) : DrawModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean = false

    private var edgeLightLayer: GraphicsLayer? = null

    private val paint =
        Paint().apply {
            style = PaintingStyle.Stroke
        }
    private var clipPath: Path? = null

    private var cachedSafeSize: IntSize = IntSize(0, 0)
    private var cachedSize: Size? = null

    private var recordedSize: Size? = null
    private var recordedBlurRadius: Float = -1f
    private var recordedStrokeWidth: Float = -1f
    private var recordedColor: Color? = null
    private var recordedOutlineHashCode: Int = 0
    private var needsRecord = true

    override fun ContentDrawScope.draw() {
        if (edgeLight.width.value <= 0f) {
            return drawContent()
        }

        drawContent()

        val edgeLightLayer = edgeLightLayer
        if (edgeLightLayer != null) {
            val size = size
            val safeSize = if (cachedSize != size) {
                cachedSize = size
                cachedSafeSize = IntSize(
                    ceil(size.width).toInt() + 2,
                    ceil(size.height).toInt() + 2
                )
                cachedSafeSize
            } else {
                cachedSafeSize
            }

            val outline = shape.createOutline(size, layoutDirection, this)

            val clipPath =
                if (outline is Outline.Rounded) {
                    clipPath ?: Path().also { clipPath = it }
                } else {
                    null
                }

            val strokeWidth = ceil(edgeLight.width.toPx().coerceAtMost(size.minDimension / 2f)) * 2f
            val blurRadius = edgeLight.blurRadius.toPx()
            val color = edgeLight.color

            val outlineHashCode = outline.hashCode()
            val paramsChanged = recordedOutlineHashCode != outlineHashCode
                    || recordedSize != size
                    || recordedBlurRadius != blurRadius
                    || recordedStrokeWidth != strokeWidth
                    || recordedColor != color
                    || needsRecord

            if (paramsChanged) {
                paint.color = color
                paint.strokeWidth = strokeWidth
                if (needsRecord || recordedBlurRadius != blurRadius) {
                    paint.nativePaint.maskFilter = if (blurRadius > 0f) {
                        BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
                    } else {
                        null
                    }
                }
                recordedOutlineHashCode = outlineHashCode
                recordedSize = size
                recordedBlurRadius = blurRadius
                recordedStrokeWidth = strokeWidth
                recordedColor = color
                needsRecord = false

                edgeLightLayer.record(safeSize) {
                    translate(1f, 1f) {
                        val canvas = drawContext.canvas
                        canvas.save()
                        canvas.clipOutline(outline, clipPath)
                        canvas.drawOutline(outline, paint)
                        canvas.restore()
                    }
                }
            }

            translate(-1f, -1f) {
                drawLayer(edgeLightLayer)
            }
        }
    }

    override fun onAttach() {
        val graphicsContext = requireGraphicsContext()
        edgeLightLayer = graphicsContext.createGraphicsLayer().apply {
            blendMode = BlendMode.Plus
        }
    }

    override fun onDetach() {
        val graphicsContext = requireGraphicsContext()
        edgeLightLayer?.let { layer ->
            graphicsContext.releaseGraphicsLayer(layer)
            edgeLightLayer = null
        }
        clipPath = null
        needsRecord = true
    }
}

fun Modifier.edgeLight(shape: Shape, edgeLight: EdgeLight): Modifier =
    then(EdgeLightElement(shape, edgeLight))

private fun Canvas.clipOutline(outline: Outline, path: Path?) {
    when (outline) {
        is Outline.Rectangle -> clipRect(outline.rect)
        is Outline.Rounded -> {
            val roundRectPath = checkNotNull(path)
            roundRectPath.rewind()
            roundRectPath.addRoundRect(outline.roundRect)
            clipPath(roundRectPath)
        }
        is Outline.Generic -> clipPath(outline.path)
    }
}
