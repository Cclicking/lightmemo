package com.click.lightmemo.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.res.Configuration
import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import androidx.core.os.BundleCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.domain.Nutrition
import java.time.LocalDate

/** Render the real instance as an image, so preview taps cannot execute widget actions. */
@Composable
internal fun WidgetInstancePreview(
    id: Int,
    kind: WidgetKind,
    settings: AppSettings,
    totals: Map<Long, Nutrition>,
    revision: Int = 0,
    appearance: WidgetAppearance? = null,
    hyper: Boolean = false,
    showBackdrop: Boolean = true,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val today = LocalDate.now()
    val size = remember(context, id, kind, configuration, hyper, revision) {
        val manager = AppWidgetManager.getInstance(context)
        // Borrow only the native host bounds. Widget data and actions still belong to id.
        val boundsId = if (hyper) {
            manager.getAppWidgetIds(ComponentName(context, kind.provider)).minOrNull()
        } else id
        val options = boundsId?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            ?.let { manager.getAppWidgetOptions(it) } ?: Bundle.EMPTY
        widgetPreviewSize(options, kind, configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            context.resources.displayMetrics.density)
    }
    val bitmap = remember(context, id, kind, settings, totals, today, configuration, revision, appearance, hyper) {
        val preferences = WidgetPreferences(context)
        val remoteViews = FoodWidgets.render(
            context, id, kind, size, settings, totals, totals[today.toEpochDay()] ?: Nutrition(), today,
            preferences.dish(id, today.toEpochDay()).orEmpty().ifBlank { "今日吃什么" },
            // Only the in-app preview uses native defaults. Keep this instance's actions and data.
            appearance = if (hyper) WidgetAppearance(
                kind.defaultCornerRadiusDp, WidgetMarginPreset.DESKTOP_4X6, 0, 0,
            ) else appearance,
        )
        val parent = FrameLayout(context)
        val view = remoteViews.apply(context, parent)
        val density = context.resources.displayMetrics.density
        val width = (size.width * density).toInt().coerceAtLeast(1)
        val height = (size.height * density).toInt().coerceAtLeast(1)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }.asImageBitmap()
    }
    val backdrop = if (showBackdrop) Modifier
        .padding(start = 16.dp, end = 16.dp, bottom = if (id == AppWidgetManager.INVALID_APPWIDGET_ID) 0.dp else 16.dp)
        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
        .padding(vertical = 6.dp) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().then(backdrop), contentAlignment = Alignment.Center) {
        val maxSide = when (kind) {
            WidgetKind.SUGGESTION, WidgetKind.QUICK -> 160.dp
            WidgetKind.STREAK, WidgetKind.INTAKE -> 200.dp
        }
        val previewWidth = minOf(maxWidth, maxSide, maxSide * (size.width / size.height))
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.width(previewWidth).aspectRatio(size.width / size.height),
        )
    }
}

internal fun widgetPreviewSize(options: Bundle, kind: WidgetKind, landscape: Boolean, density: Float): SizeF {
    val supplied = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
    // Min width and min height describe different orientations; never combine those extremes.
    val size = if (landscape) supplied.maxByOrNull { it.width } else supplied.minByOrNull { it.width }
    if (size != null && size.width > 0f && size.height > 0f) return size
    val widthKey = if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH
    val heightKey = if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
    val width = options.getInt(widthKey, 180).takeIf { it > 0 }?.coerceAtLeast(110)?.toFloat() ?: 180f
    // A two-row 4×6 cell includes the outer insets around the square visible card.
    val twoRows = width + FoodWidgets.DESKTOP_4X6_VERTICAL_PX / density
    val fallback = if (kind == WidgetKind.QUICK || kind == WidgetKind.SUGGESTION) twoRows / 2 else twoRows
    val height = options.getInt(heightKey).takeIf { it > 0 }?.coerceAtLeast(40)?.toFloat() ?: fallback
    return SizeF(width, height)
}
