package com.click.lightmemo.ui.screens

import androidx.compose.foundation.text.input.TextFieldLineLimits
import com.click.lightmemo.ui.components.rememberBoundTextFieldState
import android.content.res.AssetManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import com.click.lightmemo.ui.components.AiConfigurationBanner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import androidx.core.graphics.drawable.toBitmap
import com.click.lightmemo.data.ActivityLevel
import com.click.lightmemo.data.ColorThemePreset
import com.click.lightmemo.data.FitnessGoal
import com.click.lightmemo.data.Gender
import com.click.lightmemo.data.DEFAULT_PROFILE_AGE_YEARS
import com.click.lightmemo.data.DEFAULT_PROFILE_HEIGHT_CM
import com.click.lightmemo.data.DEFAULT_PROFILE_WEIGHT_KG
import com.click.lightmemo.ui.basic.SharedScrollBehavior as ScrollBehavior
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import com.click.lightmemo.ui.components.DropdownPref
import com.click.lightmemo.ui.theme.FoodPaletteColors
import com.click.lightmemo.ui.theme.toComposeColors
import com.click.lightmemo.ui.secondary.AppUpdateActivity
import com.click.lightmemo.ui.utils.overScrollVertical
import com.click.lightmemo.viewmodel.AppUpdateUiState
import com.click.lightmemo.viewmodel.AppUpdateViewModel
import com.click.lightmemo.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.SmallTitle
import com.click.lightmemo.ui.components.GlassTabs
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.TextFieldPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** SmallTitle 与下方内容之间的间距 */
private val TitleToFieldSpacing = 0.dp

/** 内容与下一个 SmallTitle 之间的间距 */
private val FieldToTitleSpacing = 17.dp

/** 底部说明文案相对内容区的额外左右边距 */
private val FootnoteHorizontalPadding = 16.dp

@Composable
fun ApiSettingsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
) {
    val settings by viewModel.settings.collectAsState()
    val ready by viewModel.settingsReady.collectAsState()
    val error by viewModel.error.collectAsState()
    val adding by viewModel.addingPreset.collectAsState()
    val context = LocalContext.current
    if (!ready) return
    AiSettingsList(contentPadding, scrollBehavior, listState) {
        item {
            if (!settings.isRecognitionConfigured) {
                AiConfigurationBanner(modifier = Modifier.padding(top = 12.dp))
            }
            SmallTitle("模型配置", modifier = Modifier.offset(x = (-16).dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                DropdownPref(
                    title = "当前配置",
                    summary = settings.model,
                    items = settings.apiPresets.map { it.name },
                    selectedIndex = settings.apiPresets.indexOfFirst { it.id == settings.activePresetId }.coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        settings.apiPresets.getOrNull(index)?.let { viewModel.selectPreset(it.id) }
                    },
                )
                ArrowPreference(
                    title = "编辑当前配置",
                    summary = settings.activePreset.name,
                    onClick = { context.startActivity(android.content.Intent(context, com.click.lightmemo.ui.secondary.ApiConfigurationActivity::class.java)) },
                )
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    viewModel.addPreset("配置 ${settings.apiPresets.size + 1}") {
                        context.startActivity(android.content.Intent(context, com.click.lightmemo.ui.secondary.ApiConfigurationActivity::class.java))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
                enabled = !adding,
            ) { Text("新增配置") }
            error?.let { Text(it, modifier = Modifier.padding(12.dp)) }
            Spacer(Modifier.height(FieldToTitleSpacing))
            SmallTitle("识别提示词", modifier = Modifier.offset(x = (-16).dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "Prompt 修改",
                    onClick = { context.startActivity(android.content.Intent(context, com.click.lightmemo.ui.secondary.PromptSettingsActivity::class.java)) },
                )
            }
            Spacer(Modifier.height(FieldToTitleSpacing))
            SmallTitle("MCP 服务", modifier = Modifier.offset(x = (-16).dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "MCP 服务",
                    onClick = { context.startActivity(Intent(context, com.click.lightmemo.ui.secondary.McpSettingsActivity::class.java)) },
                )
            }
        }
    }
}

@Composable
fun ApiConfigurationScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
    onDeleted: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val ready by viewModel.settingsReady.collectAsState()
    if (!ready) return
    var presetName by androidx.compose.runtime.saveable.rememberSaveable(settings.activePreset.id) { mutableStateOf(settings.activePreset.name) }
    var baseUrl by androidx.compose.runtime.saveable.rememberSaveable(settings.activePreset.id) { mutableStateOf(settings.baseUrl) }
    var apiKey by androidx.compose.runtime.saveable.rememberSaveable(settings.activePreset.id) { mutableStateOf(settings.apiKey) }
    var model by androidx.compose.runtime.saveable.rememberSaveable(settings.activePreset.id) { mutableStateOf(settings.model) }
    val error by viewModel.error.collectAsState()
    val saving by viewModel.savingPreset.collectAsState()
    AiSettingsList(contentPadding, scrollBehavior, listState) {
        item {
            Spacer(Modifier.height(16.dp))
            ConnectionSettingsCard {
                TextFieldPreference(
                    state = rememberBoundTextFieldState(presetName, { presetName = it }),
                    title = "配置名称",
                    placeholder = "请输入配置名称",
                )
                ApiConnectionFields(
                    baseUrl, apiKey, model,
                    onBaseUrlChange = { baseUrl = it },
                    onApiKeyChange = { apiKey = it },
                    onModelChange = { model = it },
                )
            }
        }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        viewModel.savePreset(
                            id = settings.activePreset.id,
                            name = presetName,
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            model = model,
                        )
                    },
                    enabled = !saving && presetName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(if (saving) "保存中…" else "保存配置") }
                Button(
                    onClick = { viewModel.deleteActivePreset(onDeleted) },
                    enabled = settings.apiPresets.size > 1 && !saving,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("删除当前配置") }
                error?.let { Text(it, modifier = Modifier.padding(12.dp)) }
            }
        }
    }
}

@Composable
internal fun AiSettingsList(
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding().overScrollVertical()
            .then(scrollBehavior?.let { Modifier.nestedScroll(it.nestedScrollConnection) } ?: Modifier),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
        content = content,
    )
}

@Composable
fun CalorieTargetScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
) {
    val settings by viewModel.settings.collectAsState()
    val ready by viewModel.settingsReady.collectAsState()
    val saving by viewModel.savingTargets.collectAsState()
    val error by viewModel.error.collectAsState()
    val context = LocalContext.current
    if (!ready) return
    val initial = settings.currentTargets
    var kcal by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initial.calories.toInt()) }
    var protein by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initial.proteinG.toInt().coerceAtLeast(1)) }
    var fat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initial.fatG.toInt().coerceAtLeast(1)) }
    var carbs by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initial.carbsG.toInt().coerceAtLeast(1)) }
    var overwriteHistory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var checked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var confirmOverwrite by remember { mutableStateOf(false) }
    val draft = com.click.lightmemo.data.DailyTargets(kcal.toFloat(), protein.toFloat(), fat.toFloat(), carbs.toFloat())
    fun save() {
        checked = true
        if (draft.errors().isEmpty()) viewModel.saveTargets(draft, overwriteHistory) {
            Toast.makeText(context, if (overwriteHistory) "已保存并覆盖历史一般目标" else "已保存，从今天起生效", Toast.LENGTH_SHORT).show()
        }
    }

    AiSettingsList(contentPadding, scrollBehavior, listState) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlanCard {
                    DailyTargetFields(draft, enabled = !saving) {
                        kcal = it.calories.toInt()
                        protein = it.proteinG.toInt()
                        fat = it.fatG.toInt()
                        carbs = it.carbsG.toInt()
                        checked = false
                    }
                }
                Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    settings.recommendedNutrients?.let { recommended ->
                        ArrowPreference(
                            title = "填入推荐值",
                            onClick = {
                                kcal = recommended.calories.toInt().coerceIn(500, 10000)
                                protein = recommended.proteinG.toInt().coerceIn(1, 500)
                                fat = recommended.fatG.toInt().coerceIn(1, 300)
                                carbs = recommended.carbsG.toInt().coerceIn(1, 800)
                                checked = false
                            },
                            enabled = !saving,
                        )
                    }
                    SwitchPreference(
                        title = "覆盖历史一般目标",
                        checked = overwriteHistory,
                        onCheckedChange = { overwriteHistory = it },
                        enabled = !saving,
                    )
                }
                if (checked) draft.errors().forEach { PlanNote(it, error = true) }
                draft.warnings().forEach { PlanNote(it) }
                error?.let { PlanNote(it, error = true) }
                PlanButton(if (saving) "保存中…" else "保存目标", {
                    checked = true
                    if (draft.errors().isEmpty()) {
                        if (overwriteHistory) confirmOverwrite = true else save()
                    }
                }, primary = true, enabled = !saving)
            }
        }
    }
    AnimatedOverlayDialog(
        title = "覆盖历史目标？", summary = "历史日期的一般目标将被替换，沿用一般目标的日期会重新统计。",
        show = confirmOverwrite, onDismissRequest = { confirmOverwrite = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { confirmOverwrite = false }, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = { confirmOverwrite = false; save() }, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()) { Text("覆盖并保存") }
        }
    }
}

@Composable
private fun NumberPickerField(
    title: String,
    unit: String,
    value: Int,
    range: IntRange,
    modifier: Modifier = Modifier,
    onValueChange: (Int) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value) }

    PickerField(
        label = "$title $unit",
        value = value.toString(),
        enabled = true,
        modifier = modifier,
        onClick = {
            draft = value.coerceIn(range.first, range.last)
            showPicker = true
        },
    )
    AnimatedOverlayDialog(
        title = "选择$title",
        show = showPicker,
        onDismissRequest = { showPicker = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NumberPicker(
                value = draft,
                onValueChange = { draft = it },
                range = range,
                label = { "$it $unit" },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    onValueChange(draft)
                    showPicker = false
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("确定")
            }
        }
    }
}

@Composable
private fun InputDialogPreferenceRow(
    title: String,
    unit: String,
    value: Int,
    range: IntRange,
    summary: String? = null,
    dialogTitle: String = "${title}目标",
    content: (@Composable (onClick: () -> Unit) -> Unit)? = null,
    onValueChange: (Int) -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(value.toString()) }

    val openDialog = {
        draft = value.toString()
        showDialog = true
    }
    if (content != null) {
        content(openDialog)
    } else ArrowPreference(
        title = title,
        summary = summary,
        endActions = {
            Text(
                text = "$value $unit",
                fontSize = 14.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        onClick = openDialog,
    )
    AnimatedOverlayDialog(
        title = dialogTitle,
        summary = "输入 ${range.first}–${range.last} $unit",
        show = showDialog,
        onDismissRequest = { showDialog = false },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextField(
                state = rememberBoundTextFieldState(draft, { draft = it }),
                inputTransformation = {
                    for (i in length - 1 downTo 0) {
                        if (!asCharSequence()[i].isDigit()) replace(i, i + 1, "")
                    }
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { showDialog = false },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(),
                ) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        draft.toIntOrNull()?.let { raw ->
                            if (raw in range) onValueChange(raw)
                        }
                        showDialog = false
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    enabled = draft.toIntOrNull()?.let { it in range } == true,
                ) {
                    Text("确定")
                }
            }
        }
    }
}

@Composable
fun PersonalInfoScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
) {
    val settings by viewModel.settings.collectAsState()
    val heightCm = settings.heightCm.takeIf { it > 0f } ?: DEFAULT_PROFILE_HEIGHT_CM
    val weightKg = settings.weightKg.takeIf { it > 0f } ?: DEFAULT_PROFILE_WEIGHT_KG
    val ageYears = settings.ageYears.takeIf { it > 0 } ?: DEFAULT_PROFILE_AGE_YEARS
    val nutrients = settings.copy(
        heightCm = heightCm,
        weightKg = weightKg,
        ageYears = ageYears,
    ).recommendedNutrients
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .then(
                if (scrollBehavior != null) {
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                } else {
                    Modifier
                },
            ),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
    ) {
        item {
            PersonalProfileFields(settings) { updated ->
                when {
                    updated.heightCm != settings.heightCm -> viewModel.setHeight(updated.heightCm)
                    updated.weightKg != settings.weightKg -> viewModel.setWeight(updated.weightKg)
                    updated.ageYears != settings.ageYears -> viewModel.setAge(updated.ageYears)
                    updated.gender != settings.gender -> viewModel.setGender(updated.gender)
                    updated.fitnessGoal != settings.fitnessGoal -> viewModel.setFitnessGoal(updated.fitnessGoal)
                    updated.activityLevel != settings.activityLevel -> viewModel.setActivityLevel(updated.activityLevel)
                }
            }
        }

        if (nutrients != null) {
            item {
                Spacer(Modifier.height(FieldToTitleSpacing))
                SmallTitle(
                    text = "推荐摄入",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RecommendCard(
                        label = "热量",
                        value = "${nutrients.calories.toInt()}",
                        unit = "kcal",
                        modifier = Modifier.weight(1f),
                    )
                    RecommendCard(
                        label = "蛋白质",
                        value = formatMacro(nutrients.proteinG),
                        unit = "g",
                        modifier = Modifier.weight(1f),
                    )
                    RecommendCard(
                        label = "脂肪",
                        value = formatMacro(nutrients.fatG),
                        unit = "g",
                        modifier = Modifier.weight(1f),
                    )
                    RecommendCard(
                        label = "碳水",
                        value = formatMacro(nutrients.carbsG),
                        unit = "g",
                        modifier = Modifier.weight(1f),
                    )
                }


            }
        } else {
            item {
                Spacer(Modifier.height(FieldToTitleSpacing))
                Text(
                    text = "填写身高、体重与年龄后，这里会显示推荐热量与营养素",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = FootnoteHorizontalPadding),
                )
            }
        }

        item {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    context.startActivity(Intent(context, com.click.lightmemo.ui.secondary.CalorieTargetActivity::class.java))
                },
                enabled = nutrients != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("前往每日目标调整与应用")
            }
        }
    }
}

@Composable
private fun RecommendCard(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = unit,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

private fun formatMacro(value: Float): String =
    if (value % 1f == 0f) value.toInt().toString() else "%.1f".format(value)

@Composable
private fun StatusRow(
    title: String,
    summary: String? = null,
    status: String? = null,
    onClick: (() -> Unit)? = null,
) {
    if (onClick != null) {
        ArrowPreference(
            title = title,
            summary = summary,
            onClick = onClick,
            endActions = {
                if (!status.isNullOrBlank()) {
                    Text(text = status, fontSize = 14.5.sp, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
            },
        )
    } else {
        BasicComponent(
            title = title,
            summary = summary,
            endActions = {
                if (!status.isNullOrBlank()) {
                    Text(text = status, fontSize = 14.5.sp, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
            },
        )
    }
}

/** 配色预览用的固定样例数据，保证切换主题时所有图表色相都可见。 */
private object AppearancePreview {
    const val calories = 281
    const val calorieTarget = 2200
    const val protein = 19
    const val proteinTarget = 161
    const val carbs = 28
    const val carbsTarget = 399
    const val fat = 9
    const val fatTarget = 77
    const val structureKcal = 1172
    val structure = listOf(
        "早餐" to 24,
        "午餐" to 34,
        "晚餐" to 36,
        "加餐" to 4,
    )
}

@Composable
fun AppearanceSettingsScreen(
    viewModel: SettingsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
) {
    val settings by viewModel.settings.collectAsState()
    val palette = settings.colorPalette.toComposeColors()
    var showColorPicker by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .then(
                if (scrollBehavior != null) {
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                } else {
                    Modifier
                },
            ),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
    ) {
        item {
            Column {
                AppearanceCaloriePreviewCard(palette)
                Spacer(Modifier.height(12.dp))
                AppearanceStructurePreviewCard(palette)
                Spacer(Modifier.height(16.dp))
                ThemeChipRow(
                    selected = settings.colorTheme,
                    onSelect = { preset ->
                        if (preset == ColorThemePreset.CUSTOM) {
                            showColorPicker = true
                        } else {
                            viewModel.setColorTheme(preset)
                        }
                    },
                )

                Spacer(Modifier.height(FieldToTitleSpacing))
                SmallTitle(
                    text = "首页",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    SwitchPreference(
                        checked = settings.showMealCalories,
                        onCheckedChange = viewModel::setShowMealCalories,
                        title = "显示餐次热量",
                        summary = "在首页餐次标题右侧显示热量",
                    )
                    SwitchPreference(
                        checked = settings.mealSuggestions,
                        onCheckedChange = viewModel::setMealSuggestions,
                        title = "猜你想记",
                        summary = "根据历史饮食记录推荐常吃的餐食",
                    )
                }
                Spacer(Modifier.height(FieldToTitleSpacing))
                SmallTitle(
                    text = "视觉效果",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    SwitchPreference(
                        checked = settings.glassEffectsEnabled,
                        onCheckedChange = { viewModel.setGlassEffectsEnabled(it) },
                        title = "玻璃特效",
                    )
                    SwitchPreference(
                        checked = settings.topGradientBlurEnabled && settings.glassEffectsEnabled,
                        onCheckedChange = { viewModel.setTopGradientBlurEnabled(it) },
                        title = "顶部渐变模糊",
                        enabled = settings.glassEffectsEnabled,
                    )
                    InputDialogPreferenceRow(
                        title = "渐变模糊范围",
                        unit = "dp",
                        value = settings.topGradientBlurRangeDp,
                        range = 0..240,
                        dialogTitle = "渐变模糊范围",
                        onValueChange = viewModel::setTopGradientBlurRangeDp,
                    )
                }
            }
        }
    }

    CustomPaletteDialog(
        show = showColorPicker,
        selected = settings.colorSeed,
        selectedHarmony = settings.colorHarmony,
        onSelect = viewModel::setCustomColorTheme,
        onDismiss = { showColorPicker = false },
    )
}

@Composable
private fun AppearanceCaloriePreviewCard(palette: FoodPaletteColors) {
    val progress by animateFloatAsState(
        targetValue = (AppearancePreview.calories / AppearancePreview.calorieTarget.toFloat()).coerceIn(0f, 1f),
        animationSpec = folmeSpring(damping = 1f, response = 0.6f),
        label = "appearanceCalorieProgress",
    )
    Card(
        cornerRadius = 20.dp,
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Text("热量", style = MiuixTheme.textStyles.subtitle)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                AppearancePreview.calories.toString(),
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                " / ${AppearancePreview.calorieTarget} kcal",
                style = MiuixTheme.textStyles.subtitle,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = progress,
            modifier = Modifier.fillMaxWidth(),
            height = 10.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = palette.calorie),
        )
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            AppearanceMacroRing(
                label = "蛋白质",
                value = AppearancePreview.protein,
                target = AppearancePreview.proteinTarget,
                color = palette.protein,
                modifier = Modifier.weight(1f),
            )
            AppearanceMacroRing(
                label = "碳水",
                value = AppearancePreview.carbs,
                target = AppearancePreview.carbsTarget,
                color = palette.carbs,
                modifier = Modifier.weight(1f),
            )
            AppearanceMacroRing(
                label = "脂肪",
                value = AppearancePreview.fat,
                target = AppearancePreview.fatTarget,
                color = palette.fat,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AppearanceMacroRing(
    label: String,
    value: Int,
    target: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            progress = (value / target.toFloat()).coerceIn(0f, 1f),
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = color),
            size = 50.dp,
            strokeWidth = 6.dp,
        )
        Spacer(Modifier.width(7.dp))
        Column {
            Text(label, style = MiuixTheme.textStyles.footnote1, maxLines = 1)
            Text(
                "${value}g",
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "/${target}g",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun AppearanceStructurePreviewCard(palette: FoodPaletteColors) {
    val colors = palette.structure.take(4)
    val slices = AppearancePreview.structure.mapIndexed { index, (label, percent) ->
        label to (percent.toDouble() to colors.getOrElse(index) { colors.lastOrNull() ?: palette.calorie })
    }
    val total = slices.sumOf { it.second.first }

    Card(
        cornerRadius = 20.dp,
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Text("饮食结构", style = MiuixTheme.textStyles.subtitle)
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                AppearanceNutritionDonut(
                    slices = slices,
                    total = total,
                    modifier = Modifier.fillMaxSize(),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = AppearancePreview.structureKcal.toString(),
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "kcal",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.width(24.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppearancePreview.structure.forEachIndexed { index, (label, percent) ->
                    val color = colors.getOrElse(index) { colors.lastOrNull() ?: palette.calorie }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                        Text(
                            label,
                            style = MiuixTheme.textStyles.body2,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 54.dp),
                        )
                        Text(
                            "$percent%",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceNutritionDonut(
    slices: List<Pair<String, Pair<Double, Color>>>,
    total: Double,
    modifier: Modifier,
) {
    val emptyColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.12f)
    Canvas(modifier.padding(2.dp)) {
        val stroke = 11.dp.toPx()
        var startAngle = -90f
        if (total <= 0.0) {
            drawArc(
                color = emptyColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke),
            )
        } else {
            slices.forEach { (_, valueAndColor) ->
                val sweep = (valueAndColor.first / total * 360.0).toFloat()
                drawArc(valueAndColor.second, startAngle, sweep, false, style = Stroke(stroke))
                startAngle += sweep
            }
        }
    }
}

@Composable
private fun ThemeChipRow(
    selected: ColorThemePreset,
    onSelect: (ColorThemePreset) -> Unit,
) {
    val options = listOf(
        ColorThemePreset.BLUE,
        ColorThemePreset.ORANGE,
        ColorThemePreset.MULTICOLOR,
        ColorThemePreset.CUSTOM,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 8.dp
        val chipWidth = ((maxWidth - spacing * (options.size - 1)) / options.size).coerceAtLeast(64.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            options.forEach { preset ->
                ThemeChip(
                    label = preset.label,
                    selected = selected == preset,
                    onClick = { onSelect(preset) },
                    modifier = Modifier
                        .width(chipWidth)
                        .heightIn(min = 40.dp),
                )
            }
        }
    }
}

@Composable
private fun ThemeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val background = if (selected) {
        Color.Transparent
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.10f)
    }
    val borderColor = MiuixTheme.colorScheme.primary
    val textColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .then(
                if (selected) {
                    Modifier.border(width = 1.5.dp, color = borderColor, shape = shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = textColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
fun AboutScreen(
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
) {
    val context = LocalContext.current
    var showLicense by rememberSaveable { mutableStateOf(false) }
    val githubUrl = "https://github.com/Cclicking/lightmemo"
    val feedbackUrl = "https://f.wps.cn/g/VMFqSZv8/"
    val authorUrl = "https://www.coolapk.com/u/1176902"
    val acknowledgements = remember {
        listOf(
            Acknowledgement(
                name = "NexioSchedule",
                author = "HaoZai000",
                url = "https://github.com/HaoZai000/NexioSchedule",
            ),
            Acknowledgement(
                name = "miuix-skill",
                author = "limczhh",
                url = "https://github.com/limczhh/miuix-skill/tree/main",
            ),
            Acknowledgement(
                name = "liquid-composer",
                author = "frontedu",
                url = "https://github.com/frontedu/liquid-composer",
            ),
            Acknowledgement(
                name = "miuix",
                author = "compose-miuix-ui",
                url = "https://github.com/compose-miuix-ui/miuix",
            ),
            Acknowledgement(
                name = "miuix-glass",
                author = "lingqiqi5211",
                url = "https://github.com/compose-miuix-ui/miuix/pull/423",
            ),
            Acknowledgement(
                name = "中国食物成分表",
                author = "Sanotsu",
                url = "https://github.com/Sanotsu/china-food-composition-data",
            ),
            Acknowledgement(
                name = "TFDA 食品營養成分資料集",
                author = "衛生福利部食品藥物管理署",
                url = "https://data.gov.tw/dataset/8543",
            ),
            Acknowledgement(
                name = "USDA FoodData Central",
                author = "USDA",
                url = "https://fdc.nal.usda.gov/download-datasets/",
            ),
            Acknowledgement(
                name = "AndroidLiquidGlass",
                author = "Kyant0",
                url = "https://github.com/Kyant0/AndroidLiquidGlass",
            ),
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .then(
                if (scrollBehavior != null) {
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                } else {
                    Modifier
                },
            ),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
    ) {
        item {
            Column {
                AppVersionHeader()
                Spacer(Modifier.height(20.dp))
                SmallTitle(text = "本地统计", modifier = Modifier.offset(x = (-16).dp))
                Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    ArrowPreference(title = "诊断信息",
                        onClick = { context.startActivity(Intent(context, com.click.lightmemo.ui.secondary.DiagnosticsActivity::class.java)) })
                }

                Spacer(Modifier.height(20.dp))
                SmallTitle(
                    text = "开源",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        StatusRow(
                            title = "GitHub",
                            summary = "Cclicking/lightmemo",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(githubUrl)),
                                    )
                                }
                            },
                        )
                        StatusRow(
                            title = "开源许可证",
                            summary = "AGPL-3.0-only",
                            onClick = { showLicense = true },
                        )
                        ArrowPreference(
                            title = "检查更新",
                            onClick = {
                                context.startActivity(Intent(context, AppUpdateActivity::class.java))
                            },
                        )
                    }
                }

                Spacer(Modifier.height(FieldToTitleSpacing))
                SmallTitle(
                    text = "支持",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        StatusRow(
                            title = "意见与反馈",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(feedbackUrl)),
                                    )
                                }.onFailure {
                                    Toast.makeText(context, "无法打开反馈页面", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                        StatusRow(
                            title = "作者主页",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(authorUrl)),
                                    )
                                }.onFailure {
                                    Toast.makeText(context, "无法打开作者主页", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(FieldToTitleSpacing))
                SmallTitle(
                    text = "鸣谢",
                    modifier = Modifier.offset(x = (-16).dp),
                )
                Spacer(Modifier.height(TitleToFieldSpacing))
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        acknowledgements.forEachIndexed { index, acknowledgement ->
                            if (index > 0) {
                                Spacer(Modifier.height(1.dp))
                            }
                            AcknowledgementRow(
                                acknowledgement = acknowledgement,
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse(acknowledgement.url),
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    AnimatedOverlayDialog(
        show = showLicense,
        title = "开源许可证",
        summary = "轻食记 · AGPL-3.0-only",
        onDismissRequest = { showLicense = false },
    ) {
        val paragraphs by produceState(initialValue = emptyList<String>()) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.assets.open("LICENSE").bufferedReader().use { reader ->
                        reader.readText().trim().split(Regex("\\r?\\n\\r?\\n"))
                            .map { it.trim().replace(Regex("\\s+"), " ") }
                    }
                } catch (_: java.io.IOException) {
                    listOf("无法读取许可证，请到 GitHub 仓库查看 LICENSE 文件。")
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(320.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(paragraphs) { paragraph ->
                    Text(text = paragraph, style = MiuixTheme.textStyles.body2)
                }
            }
            Button(onClick = { showLicense = false }, modifier = Modifier.fillMaxWidth()) {
                Text("关闭")
            }
        }
    }
}

@Composable
private fun AppVersionHeader() {
    val context = LocalContext.current
    val packageInfo = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
    }
    val versionName = packageInfo?.versionName ?: "—"
    val appIcon = remember(context) {
        runCatching {
            context.packageManager
                .getApplicationIcon(context.packageName)
                .toBitmap(width = 192, height = 192)
                .asImageBitmap()
        }.getOrNull()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        appIcon?.let { icon ->
            Image(
                bitmap = icon,
                contentDescription = "轻食记",
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "轻食记",
            style = MiuixTheme.textStyles.title3,
            color = MiuixTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "v$versionName",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
    }
}

private data class ReleaseNotes(val version: String, val changes: String)

private object ChangelogCache {
    @Volatile
    var entries: List<ReleaseNotes>? = null
        private set

    @Synchronized
    fun load(assets: AssetManager): List<ReleaseNotes> {
        entries?.let { return it }
        return assets.open("CHANGELOG.md").bufferedReader().use { reader ->
            reader.readText().split(Regex("(?m)^## +")).drop(1).map { section ->
                ReleaseNotes(
                    version = section.substringBefore('\n').trim(),
                    changes = section.substringAfter('\n').trim(),
                )
            }
        }.also { entries = it }
    }
}

@Composable
fun AppUpdateScreen(
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    listState: LazyListState,
    updateViewModel: AppUpdateViewModel,
) {
    val context = LocalContext.current
    val updateState by updateViewModel.uiState.collectAsState()
    val update = updateState.available
    val releases by produceState(ChangelogCache.entries, context) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                ChangelogCache.load(context.assets)
            } catch (_: java.io.IOException) {
                emptyList()
            }
        }
    }

    LaunchedEffect(updateState.error, updateState.message) {
        val feedback = if (updateState.error != null) "检查更新失败，请稍后重试" else updateState.message
        feedback?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val surface = MiuixTheme.colorScheme.surface
    val bottomSpace = contentPadding.calculateBottomPadding() + 20.dp
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = bottomSpace + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    AppVersionHeader()
                    Spacer(Modifier.height(16.dp))
                }
            }
            if (releases?.isEmpty() == true) {
                item { Text("暂时无法读取更新日志") }
            }
            val history = releases.orEmpty()
            val entries = if (update != null && update.releaseNotes.isNotBlank()) {
                listOf(ReleaseNotes(update.versionName, update.releaseNotes)) + history
            } else history
            items(entries, key = { it.version }) { release ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("v${release.version}", fontWeight = FontWeight.Medium)
                        Text(
                            text = release.changes,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
        Spacer(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomSpace + 104.dp)
                .background(
                    Brush.verticalGradient(
                        0f to surface.copy(alpha = 0f),
                        0.55f to surface.copy(alpha = 0.72f),
                        1f to surface.copy(alpha = 0.92f),
                    ),
                ),
        )
        Button(
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = bottomSpace)
                .fillMaxWidth(0.72f),
            colors = ButtonDefaults.buttonColorsPrimary(),
            enabled = !updateState.checking,
            onClick = {
                if (update == null) {
                    updateViewModel.checkForUpdate()
                } else {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)))
                    }.onFailure {
                        Toast.makeText(context, "无法打开下载页面", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        ) {
            Text(when {
                updateState.checking -> "检查中…"
                update != null -> "前往下载 v${update.versionName}"
                else -> "检查更新"
            })
        }
    }
}

@Composable
fun AppUpdateDialog(
    show: Boolean,
    state: AppUpdateUiState,
    onDismiss: () -> Unit,
) {
    val update = state.available ?: return
    val context = LocalContext.current
    val title = update.releaseName.takeIf { it.isNotBlank() } ?: "发现新版本 ${update.versionName}"
    AnimatedOverlayDialog(
        show = show,
        title = title,
        summary = "当前版本 ${state.currentVersionName} → ${update.versionName}",
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (update.releaseNotes.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = update.releaseNotes,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(),
                ) {
                    Text("稍后")
                }
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(context, AppUpdateActivity::class.java)
                                .putExtra(AppUpdateActivity.EXTRA_UPDATE, update),
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("查看更新")
                }
            }
        }
    }
}

private data class Acknowledgement(
    val name: String,
    val author: String,
    val url: String,
)

@Composable
private fun AcknowledgementRow(
    acknowledgement: Acknowledgement,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = acknowledgement.name,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = acknowledgement.author,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shared controls; the host chooses whether edits are drafts or immediately persisted. */
@Composable
internal fun PersonalProfileFields(
    settings: com.click.lightmemo.data.AppSettings,
    onChange: (com.click.lightmemo.data.AppSettings) -> Unit,
) {
    val heightCm = settings.heightCm.takeIf { it > 0f } ?: DEFAULT_PROFILE_HEIGHT_CM
    val weightKg = settings.weightKg.takeIf { it > 0f } ?: DEFAULT_PROFILE_WEIGHT_KG
    val ageYears = settings.ageYears.takeIf { it > 0 } ?: DEFAULT_PROFILE_AGE_YEARS
    Column {
        SmallTitle(
            text = "身体信息",
            modifier = Modifier.offset(x = (-16).dp),
        )
        Spacer(Modifier.height(TitleToFieldSpacing))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            NumberPickerField(
                title = "身高",
                unit = "cm",
                value = heightCm.toInt(),
                range = 100..220,
                modifier = Modifier.weight(1f),
                onValueChange = { onChange(settings.copy(heightCm = it.toFloat())) },
            )
            NumberPickerField(
                title = "体重",
                unit = "kg",
                value = weightKg.toInt(),
                range = 30..150,
                modifier = Modifier.weight(1f),
                onValueChange = { onChange(settings.copy(weightKg = it.toFloat())) },
            )
            NumberPickerField(
                title = "年龄",
                unit = "岁",
                value = ageYears,
                range = 10..100,
                modifier = Modifier.weight(1f),
                onValueChange = { onChange(settings.copy(ageYears = it)) },
            )
        }

        Spacer(Modifier.height(FieldToTitleSpacing))
        SmallTitle(
            text = "性别",
            modifier = Modifier.offset(x = (-16).dp),
        )
        Spacer(Modifier.height(TitleToFieldSpacing))
        GlassTabs(
            tabs = Gender.entries.map { it.label },
            selectedTabIndex = Gender.entries.indexOf(settings.gender).coerceAtLeast(0),
            onTabSelected = { index -> onChange(settings.copy(gender = Gender.entries[index])) },
        )

        Spacer(Modifier.height(FieldToTitleSpacing))
        SmallTitle("健身目标", modifier = Modifier.offset(x = (-16).dp))
        Spacer(Modifier.height(TitleToFieldSpacing))
        GlassTabs(
            tabs = FitnessGoal.entries.map { it.label },
            selectedTabIndex = FitnessGoal.entries.indexOf(settings.fitnessGoal).coerceAtLeast(0),
            onTabSelected = { index -> onChange(settings.copy(fitnessGoal = FitnessGoal.entries[index])) },
        )
        Spacer(Modifier.height(FieldToTitleSpacing))
        SmallTitle(
            text = "每周运动强度",
            modifier = Modifier.offset(x = (-16).dp),
        )
        Spacer(Modifier.height(TitleToFieldSpacing))
        GlassTabs(
            tabs = ActivityLevel.entries.map { it.label },
            selectedTabIndex = ActivityLevel.entries.indexOf(settings.activityLevel)
                .coerceAtLeast(0),
            onTabSelected = { index ->
                onChange(settings.copy(activityLevel = ActivityLevel.entries[index]))
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = settings.activityLevel.summary,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = FootnoteHorizontalPadding),
        )
    }
}

@Composable
internal fun DailyTargetFields(
    targets: com.click.lightmemo.data.DailyTargets,
    enabled: Boolean = true,
    allowDecimals: Boolean = false,
    onChange: ((com.click.lightmemo.data.DailyTargets) -> Unit)? = null,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DailyTargetField("热量", "kcal", targets.calories, 500..10000, Modifier.weight(1f),
            enabled, allowDecimals, onChange?.let { change -> { change(targets.copy(calories = it)) } })
        DailyTargetField("蛋白质", "g", targets.proteinG, 1..500, Modifier.weight(1f),
            enabled, allowDecimals, onChange?.let { change -> { change(targets.copy(proteinG = it)) } })
        DailyTargetField("脂肪", "g", targets.fatG, 1..300, Modifier.weight(1f),
            enabled, allowDecimals, onChange?.let { change -> { change(targets.copy(fatG = it)) } })
        DailyTargetField("碳水", "g", targets.carbsG, 1..800, Modifier.weight(1f),
            enabled, allowDecimals, onChange?.let { change -> { change(targets.copy(carbsG = it)) } })
    }
}

@Composable
private fun DailyTargetField(
    title: String,
    unit: String,
    value: Float,
    range: IntRange,
    modifier: Modifier,
    enabled: Boolean,
    allowDecimals: Boolean,
    onValueChange: ((Float) -> Unit)?,
) {
    val cell: @Composable ((() -> Unit)?) -> Unit = { openDialog ->
        val interaction = if (openDialog == null) Modifier else Modifier.clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "修改${title}目标", onClick = openDialog)
        RecommendCard(title, formatMacro(value), unit, modifier.then(interaction).padding(vertical = 12.dp))
    }
    if (onValueChange == null) {
        cell(null)
    } else if (allowDecimals) {
        var showDialog by rememberSaveable { mutableStateOf(false) }
        var draft by rememberSaveable { mutableStateOf(value.display()) }
        cell { draft = value.display(); showDialog = true }
        val parsed = draft.replace(',', '.').toFloatOrNull()?.takeIf { it in range.first.toFloat()..range.last.toFloat() }
        AnimatedOverlayDialog(
            title = "${title}目标", summary = "${range.first}–${range.last} $unit",
            show = showDialog, onDismissRequest = { showDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(state = rememberBoundTextFieldState(draft, { draft = it }), label = unit, lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                PlanButton("确定", { parsed?.let(onValueChange); showDialog = false },
                    enabled = parsed != null, primary = true)
            }
        }
    } else {
        InputDialogPreferenceRow(
            title = title,
            unit = unit,
            value = value.toInt(),
            range = range,
            content = { cell(it) },
            onValueChange = { onValueChange(it.toFloat()) },
        )
    }
}

@Composable
internal fun ApiConnectionFields(
    baseUrl: String, apiKey: String, model: String,
    onBaseUrlChange: (String) -> Unit, onApiKeyChange: (String) -> Unit, onModelChange: (String) -> Unit,
    enabled: Boolean = true,
) {
    Column {
        TextFieldPreference(
            state = rememberBoundTextFieldState(baseUrl, onBaseUrlChange),
            title = "服务地址",
            placeholder = "Base URL",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            enabled = enabled,
        )
        CredentialPreference("API Key", "请输入 API Key", apiKey, onApiKeyChange, enabled)
        TextFieldPreference(
            state = rememberBoundTextFieldState(model, onModelChange),
            title = "模型名",
            placeholder = "请输入模型名",
            enabled = enabled,
        )
    }
}
