package com.click.lightmemo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Paint
import android.util.TypedValue
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import androidx.core.content.ContextCompat
import com.click.lightmemo.EXTRA_SHORTCUT
import com.click.lightmemo.FoodApp
import com.click.lightmemo.MainActivity
import com.click.lightmemo.R
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.Nutrition
import com.click.lightmemo.domain.RecordingHeatmap
import com.click.lightmemo.domain.RecommendationEngine
import com.click.lightmemo.domain.RecommendationContext
import com.click.lightmemo.domain.DishRecommendation
import com.click.lightmemo.domain.FoodPreference
import com.click.lightmemo.domain.normalizeFoodName
import com.click.lightmemo.data.DefaultRecommendationFoods
import com.click.lightmemo.data.DefaultPresetFoods
import com.click.lightmemo.data.RecommendationFeedbackEntity
import kotlinx.coroutines.flow.catch
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

enum class WidgetKind(
    val title: String,
    val layout: Int,
    val provider: Class<out FoodWidgetProvider>,
    val hyperProvider: Class<out FoodWidgetProvider>,
    val defaultAction: WidgetAction,
    val defaultCornerRadiusDp: Float,
) {
    STREAK("连续记录 · 2×2", R.layout.widget_streak, StreakWidget::class.java, HyperStreakWidget::class.java, WidgetAction.STATS, WidgetPreferences.DEFAULT_CHART_RADIUS_DP),
    INTAKE("今日摄入 · 2×2", R.layout.widget_intake, IntakeWidget::class.java, HyperIntakeWidget::class.java, WidgetAction.TODAY, WidgetPreferences.DEFAULT_CHART_RADIUS_DP),
    SUGGESTION("饮食建议 · 2×1", R.layout.widget_suggestion, SuggestionWidget::class.java, HyperSuggestionWidget::class.java, WidgetAction.RECOMMEND, WidgetPreferences.DEFAULT_STANDARD_RADIUS_DP),
    QUICK("快捷记录 · 2×1", R.layout.widget_quick, QuickWidget::class.java, HyperQuickWidget::class.java, WidgetAction.CAMERA, WidgetPreferences.DEFAULT_STANDARD_RADIUS_DP),
}

internal data class WidgetAppearance(
    val cornerRadiusDp: Float,
    val marginPreset: WidgetMarginPreset,
    val marginTopDp: Int,
    val marginBottomDp: Int,
)

class StreakWidget : FoodWidgetProvider()
class HyperStreakWidget : HyperWidgetProvider()
class IntakeWidget : FoodWidgetProvider()
class HyperIntakeWidget : HyperWidgetProvider()
class SuggestionWidget : FoodWidgetProvider()
class HyperSuggestionWidget : HyperWidgetProvider()
class QuickWidget : FoodWidgetProvider()
class HyperQuickWidget : HyperWidgetProvider()

internal data class WidgetInstance(val id: Int, val kind: WidgetKind, val hyper: Boolean)

open class HyperWidgetProvider : FoodWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "miui.appwidget.action.APPWIDGET_UPDATE") {
            super.onReceive(context, intent)
            return
        }
        // One update covers all providers exposed together.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastExposure >= 10_000L) {
            lastExposure = now
            update(context)
        }
    }

    private companion object {
        var lastExposure = -10_000L
    }
}

open class FoodWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in setOf(REFRESH, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_CONFIGURATION_CHANGED)) {
            update(context, if (intent.action == REFRESH) intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) else null)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = update(context)
    override fun onDeleted(context: Context, ids: IntArray) { ids.forEach { WidgetPreferences(context).delete(it) } }
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        val preferences = WidgetPreferences(context)
        oldWidgetIds.zip(newWidgetIds).forEach { (old, new) -> preferences.restore(old, new) }
        update(context)
    }

    protected fun update(context: Context, refresh: Int? = null) {
        val pending = goAsync()
        (context.applicationContext as FoodApp).appScope.launch {
            try { withTimeout(8_000) { FoodWidgets.updateAll(context, refresh) } }
            catch (error: Exception) { android.util.Log.w("FoodWidgets", "Widget update deferred", error) }
            finally { pending.finish() }
        }
    }

    companion object { const val REFRESH = "com.click.lightmemo.widget.REFRESH" }
}

object FoodWidgets {
    const val EXTRA_DESTINATION = "com.click.lightmemo.widget.DESTINATION"
    const val EXTRA_DISH = "com.click.lightmemo.widget.DISH"
    private val mutex = Mutex()
    private const val BASE_OUTER_TOP_PX = 36
    private const val BASE_OUTER_BOTTOM_PX = 42
    internal const val DESKTOP_4X6_VERTICAL_PX = BASE_OUTER_TOP_PX + BASE_OUTER_BOTTOM_PX

    internal fun instances(context: Context): List<WidgetInstance> {
        val manager = AppWidgetManager.getInstance(context)
        return WidgetKind.entries.flatMap { kind ->
            listOf(kind.provider, kind.hyperProvider).flatMap { provider ->
                manager.getAppWidgetIds(ComponentName(context, provider)).map { id ->
                    WidgetInstance(id, kind, provider == kind.hyperProvider)
                }
            }
        }
    }

    fun kindForId(context: Context, id: Int): WidgetKind? =
        instances(context).firstOrNull { it.id == id }?.kind
            ?: AppWidgetManager.getInstance(context)
                .getAppWidgetInfo(id)
                ?.provider
                ?.className
                ?.let { providerName -> WidgetKind.entries.firstOrNull { it.provider.name == providerName || it.hyperProvider.name == providerName } }

    suspend fun updateAll(context: Context, refreshId: Int? = null) = mutex.withLock {
        val instances = instances(context)
        if (instances.isEmpty()) return@withLock
        val app = context.applicationContext as FoodApp
        app.foodLogRepository.ensureMigrated()
        val logs = app.foodLogRepository.allLogs().first()
        val settings = app.settingsRepository.settings.first()
        val presets = app.settingsRepository.foodPresets.first()
        val today = LocalDate.now()
        val totals = logs.groupBy { it.dateEpochDay }.mapValues { (_, items) -> items.fold(Nutrition()) { a, b -> a + b.nutrition } }
        val total = totals[today.toEpochDay()] ?: Nutrition()
        val feedback = app.recommendationRepository.feedback.catch { emit(emptyList()) }.first()
        val candidates = recommendations(logs, settings, presets, total, feedback, today)
        val manager = AppWidgetManager.getInstance(context)
        val preferences = WidgetPreferences(context)
        instances.forEach { (id, kind, hyper) ->
            var dish = preferences.dish(id, today.toEpochDay())
            if (kind == WidgetKind.SUGGESTION && (refreshId == id || candidates.none { it.preset.name == dish })) {
                dish = RecommendationEngine.pick(candidates, listOfNotNull(dish))?.preset?.name ?: "打开饮食推荐"
                preferences.setDish(id, today.toEpochDay(), dish)
            }
            val options = manager.getAppWidgetOptions(id)
            val supplied = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
            val sizes = supplied.distinct().take(4).ifEmpty {
                val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110).coerceAtLeast(110)
                val minHeight = if (kind == WidgetKind.QUICK || kind == WidgetKind.SUGGESTION) 40 else 110
                val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeight).coerceAtLeast(minHeight)
                listOf(SizeF(w.toFloat(), h.toFloat()))
            }
            val views = sizes.associateWith { size -> render(context, id, kind, size, settings, totals, total, today, dish.orEmpty(), hyper = hyper) }
            manager.updateAppWidget(id, if (views.size == 1) views.values.first() else RemoteViews(views))
        }
    }

    private fun recommendations(logs: List<FoodLog>, settings: AppSettings, presets: List<PresetFood>, total: Nutrition,
        feedback: List<RecommendationFeedbackEntity>, today: LocalDate): List<DishRecommendation> {
        val recorded = logs.filter { it.name.isNotBlank() }.groupBy { it.name.trim() }.map { (name, items) ->
            val latest = items.maxBy { it.createdAtMillis }
            PresetFood("recorded:$name", name, latest.grams.coerceAtLeast(1.0), "历史记录", latest.nutrition, latest.components)
        }
        val targets = settings.targetsForDate(today.toEpochDay())
        return RecommendationEngine.rank(RecommendationContext(
            todayNutrition = total, target = targets.calories.toDouble(),
            proteinTarget = targets.proteinG.toDouble(),
            carbsTarget = targets.carbsG.toDouble(),
            fatTarget = targets.fatG.toDouble(),
            presets = DefaultRecommendationFoods + DefaultPresetFoods + presets, recordedFoods = recorded,
            foodFrequency = logs.groupingBy { normalizeFoodName(it.name) }.eachCount(),
            recentFoodNames = logs.filter { it.dateEpochDay in today.minusDays(14).toEpochDay()..today.toEpochDay() }
                .mapTo(mutableSetOf()) { normalizeFoodName(it.name) },
            preferences = feedback.associate { it.foodName to FoodPreference(it.likedCount, it.acceptedCount, it.dislikedCount, it.skippedCount, it.lastRejectedAtMillis) },
        ))
    }

    internal fun render(context: Context, id: Int, kind: WidgetKind, size: SizeF, settings: AppSettings,
        totals: Map<Long, Nutrition>, total: Nutrition, today: LocalDate, dish: String,
        appearance: WidgetAppearance? = null, hyper: Boolean = false): RemoteViews {
        val todayTargets = settings.targetsForDate(today.toEpochDay())
        val views = RemoteViews(context.packageName, kind.layout)
        WidgetTextSizes.apply(views, kind)
        val preferences = WidgetPreferences(context)
        val density = context.resources.displayMetrics.density
        val cardWidth = size.width * density
        val (marginTopPx, marginBottomPx) = when (appearance?.marginPreset ?: preferences.marginPreset(id, hyper)) {
            WidgetMarginPreset.DESKTOP_4X6 -> BASE_OUTER_TOP_PX to BASE_OUTER_BOTTOM_PX
            else -> ((appearance?.marginTopDp ?: preferences.marginTop(id)) * density).toInt() to
                ((appearance?.marginBottomDp ?: preferences.marginBottom(id)) * density).toInt()
        }
        val cardHeight = (size.height * density - marginTopPx - marginBottomPx).toInt().coerceAtLeast(1)
        views.setViewPadding(R.id.widget_outer, 0, marginTopPx, 0, marginBottomPx)
        // Resolve tint in the launcher even when cached RemoteViews are reapplied.
        views.setColorStateList(R.id.widget_background, "setImageTintList",
            if (kind == WidgetKind.QUICK) R.color.widget_quick else R.color.widget_surface)
        views.setImageViewBitmap(
            R.id.widget_background,
            roundedBackground(
                width = cardWidth.toInt().coerceAtLeast(1),
                height = cardHeight,
                radius = (appearance?.cornerRadiusDp ?: preferences.cornerRadius(id, kind, hyper)) * density,
                color = ContextCompat.getColor(
                    context,
                    if (kind == WidgetKind.QUICK) R.color.widget_quick else R.color.widget_surface,
                ),
            ),
        )
        val chartCard = kind == WidgetKind.STREAK || kind == WidgetKind.INTAKE
        // Design reference: 283 px card, 28 px inset, 22 px title, 40 px value.
        val designScale = cardWidth / 283f
        val padding = if (chartCard) (28 * designScale).toInt() else (12 * density).toInt()
        if (chartCard) {
            views.setViewPadding(R.id.widget_root, padding, padding, padding, padding)
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_PX, 22 * designScale)
            views.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_PX, 40 * designScale)
            if (kind == WidgetKind.INTAKE) {
                listOf(R.id.widget_protein_label, R.id.widget_carbs_label, R.id.widget_fat_label).forEach {
                    views.setTextViewTextSize(it, TypedValue.COMPLEX_UNIT_PX, 22 * designScale)
                }
            }
        }
        fun textHeight(px: Float, bold: Boolean = false): Int {
            val paint = Paint().apply {
                textSize = px
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            return paint.fontMetricsInt.let { it.descent - it.ascent }
        }
        // Render at the actual display size; reserve the fixed outer launcher spacing.
        val width = (cardWidth - padding * 2).toInt().coerceAtLeast(1)
        val height = (size.height * density - marginTopPx - marginBottomPx - padding * 2 -
            textHeight(22 * designScale) - textHeight(40 * designScale, true) - 4 * density)
            .toInt().coerceAtLeast(1)
        fun click(view: Int, slot: String, default: WidgetAction, showIcon: Boolean = false) {
            val action = preferences.action(id, slot, default)
            views.setOnClickPendingIntent(view, pendingAction(context, id, slot, action))
            views.setContentDescription(view, action.title)
            if (showIcon) QuickWidgetIcons.bind(context, views, view, action, today)
        }
        when (kind) {
            WidgetKind.STREAK -> {
                val streak = RecordingHeatmap.streak(totals.keys, today)
                views.setTextViewText(R.id.widget_value, valueText("$streak", " 天"))
                // The launcher resolves day/night itself, even when our process is stopped.
                views.setIcon(R.id.widget_chart, "setImageIcon",
                    Icon.createWithBitmap(WidgetCharts.heatmap(width, height, totals, settings, today, false)),
                    Icon.createWithBitmap(WidgetCharts.heatmap(width, height, totals, settings, today, true)))
                click(R.id.widget_root, "body", kind.defaultAction)
                views.setContentDescription(R.id.widget_root, "连续记录 $streak 天，本月记录。${preferences.action(id, "body", kind.defaultAction).title}")
            }
            WidgetKind.INTAKE -> {
                views.setTextViewText(R.id.widget_value, valueText("${total.caloriesKcal.toInt()}", " / ${todayTargets.calories.toInt()} Kcal"))
                views.setIcon(R.id.widget_chart, "setImageIcon",
                    Icon.createWithBitmap(WidgetCharts.intake(width, height, total, todayTargets, false)),
                    Icon.createWithBitmap(WidgetCharts.intake(width, height, total, todayTargets, true)))
                click(R.id.widget_root, "body", kind.defaultAction)
                views.setContentDescription(R.id.widget_root, "今日摄入 ${total.caloriesKcal.toInt()} 千卡，目标 ${todayTargets.calories.toInt()} 千卡，蛋白质 ${total.proteinG.toInt()} 克，碳水 ${total.carbsG.toInt()} 克，脂肪 ${total.fatG.toInt()} 克。${preferences.action(id, "body", kind.defaultAction).title}")
            }
            WidgetKind.SUGGESTION -> {
                if (hyper) {
                    // HyperOS already reserves space for its label outside the widget.
                    val inset = (10 * density).toInt()
                    views.setViewPadding(R.id.widget_root, inset, 0, inset, 0)
                    views.setViewLayoutWidth(R.id.widget_refresh, 40f, TypedValue.COMPLEX_UNIT_DIP)
                    // Offset the shared layout's 4dp translation while keeping the 40dp tap area.
                    views.setViewPadding(R.id.widget_refresh, (4 * density).toInt(), 0, (12 * density).toInt(), 0)
                    views.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_SP, 17f)
                }
                views.setTextViewText(R.id.widget_value, dish)
                click(R.id.widget_body, "body", kind.defaultAction)
                if (preferences.action(id, "body", kind.defaultAction) == WidgetAction.RECOMMEND) {
                    views.setOnClickPendingIntent(R.id.widget_body, pendingAction(context, id, "body", WidgetAction.RECOMMEND, dish))
                }
                views.setContentDescription(R.id.widget_body, "建议 $dish。${preferences.action(id, "body", kind.defaultAction).title}")
                val intent = Intent(context, SuggestionWidget::class.java).setAction(FoodWidgetProvider.REFRESH)
                    .setData("lightmemo-widget://refresh/$id".toUri())
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                views.setOnClickPendingIntent(R.id.widget_refresh, PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            WidgetKind.QUICK -> {
                click(R.id.widget_camera, "camera", WidgetAction.CAMERA, showIcon = true)
                click(R.id.widget_gallery, "gallery", WidgetAction.GALLERY, showIcon = true)
                click(R.id.widget_manual, "manual", WidgetAction.MANUAL, showIcon = true)
            }
        }
        return views
    }

    private fun roundedBackground(width: Int, height: Int, radius: Float, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val safeRadius = radius.coerceAtMost(minOf(width, height) / 2f)
        Canvas(bitmap).drawRoundRect(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            safeRadius,
            safeRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color },
        )
        return bitmap
    }

    private fun valueText(value: String, suffix: String) = SpannableString(value + suffix).apply {
        setSpan(StyleSpan(Typeface.BOLD), 0, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(RelativeSizeSpan(.60f), value.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    fun pendingAction(context: Context, id: Int, slot: String, action: WidgetAction, dish: String? = null): PendingIntent {
        val intent = Intent(context, if (action == WidgetAction.SETTINGS) WidgetEditActivity::class.java else MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW).setData("lightmemo-widget://action/$id/$slot/${action.route}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (action == WidgetAction.SETTINGS) intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        else if (action in listOf(WidgetAction.CAMERA, WidgetAction.GALLERY, WidgetAction.MANUAL)) {
            intent.putExtra(EXTRA_SHORTCUT, action.route).putExtra(EXTRA_DESTINATION, "today")
        } else intent.putExtra(EXTRA_DESTINATION, action.route)
        dish?.let { intent.putExtra(EXTRA_DISH, it) }
        return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
