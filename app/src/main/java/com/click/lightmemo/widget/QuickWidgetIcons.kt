package com.click.lightmemo.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.core.graphics.withSave
import com.click.lightmemo.R
import com.click.lightmemo.ui.components.AppIcons
import java.time.LocalDate

internal object QuickWidgetIcons {
    private const val ICON_SIZE_PX = 96
    private const val GLYPH_SIZE_PX = 80

    fun bind(context: Context, views: RemoteViews, viewId: Int, action: WidgetAction, today: LocalDate) {
        val icon = when (action) {
            WidgetAction.CAMERA -> bitmap(context, R.drawable.ic_shortcut_camera_glyph)
            WidgetAction.GALLERY -> bitmap(context, R.drawable.ic_shortcut_gallery_glyph)
            WidgetAction.ASSISTANT -> bitmap(AppIcons.assistant)
            WidgetAction.MANUAL -> bitmap(context, R.drawable.ic_shortcut_text_glyph)
            WidgetAction.TODAY -> bitmap(AppIcons.today(today.dayOfMonth))
            WidgetAction.STATS -> bitmap(AppIcons.stats)
            WidgetAction.RECOMMEND -> bitmap(AppIcons.recommend)
            WidgetAction.SETTINGS -> bitmap(AppIcons.settings)
        }
        views.setImageViewBitmap(viewId, icon)
    }

    fun bitmap(icon: ImageVector): Bitmap = checkNotNull(vectorBitmaps[icon])

    fun bitmap(context: Context, @DrawableRes resource: Int): Bitmap = drawableBitmaps[resource]
        ?: normalizedBitmap { canvas ->
            checkNotNull(context.getDrawable(resource)).apply {
                setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
                draw(canvas)
            }
        }.also { drawableBitmaps.put(resource, it) }

    private val drawableBitmaps = LruCache<Int, Bitmap>(3)
    private val vectorBitmaps = object : LruCache<ImageVector, Bitmap>(8) {
        override fun create(key: ImageVector): Bitmap = normalizedBitmap { canvas ->
            canvas.scale(ICON_SIZE_PX / key.viewportWidth, ICON_SIZE_PX / key.viewportHeight)
            canvas.drawGroup(key.root, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }
    }

    // The source viewports have different transparent insets. Fit the visible glyph instead.
    private fun normalizedBitmap(draw: (Canvas) -> Unit): Bitmap {
        val source = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        draw(Canvas(source))
        val pixels = IntArray(ICON_SIZE_PX * ICON_SIZE_PX)
        source.getPixels(pixels, 0, ICON_SIZE_PX, 0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
        val bounds = Rect()
        for (y in 0 until ICON_SIZE_PX) {
            for (x in 0 until ICON_SIZE_PX) {
                if (Color.alpha(pixels[y * ICON_SIZE_PX + x]) >= 128) {
                    bounds.union(x, y, x + 1, y + 1)
                }
            }
        }
        if (bounds.isEmpty) return source
        val scale = GLYPH_SIZE_PX.toFloat() / maxOf(bounds.width(), bounds.height())
        return Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.translate(ICON_SIZE_PX / 2f, ICON_SIZE_PX / 2f)
            canvas.scale(scale, scale)
            canvas.drawBitmap(source, -bounds.exactCenterX(), -bounds.exactCenterY(), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun Canvas.drawGroup(group: VectorGroup, paint: Paint): Unit = withSave {
        translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
        rotate(group.rotation)
        scale(group.scaleX, group.scaleY)
        translate(-group.pivotX, -group.pivotY)
        for (node in group) when (node) {
            is VectorGroup -> drawGroup(node, paint)
            is VectorPath -> {
                val path = PathParser().addPathNodes(node.pathData).toPath()
                path.fillType = node.pathFillType
                paint.alpha = (node.fillAlpha * 255).toInt()
                drawPath(path.asAndroidPath(), paint)
            }
        }
    }
}
