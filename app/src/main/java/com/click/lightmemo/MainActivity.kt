package com.click.lightmemo

import com.click.lightmemo.ui.components.AppSymbols
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import com.click.lightmemo.ui.basic.CollapsibleTopAppBar
import com.click.lightmemo.ui.basic.CollapsibleTopAppBarDefaults
import com.click.lightmemo.ui.basic.rememberSharedScrollBehavior
import com.click.lightmemo.ui.basic.LiquidTopBarButton
import com.click.lightmemo.ui.components.AppIcons
import com.click.lightmemo.ui.components.LocalGlassControlsBackdrop
import com.click.lightmemo.ui.components.LiquidAddButton
import com.click.lightmemo.ui.components.ScheduleBottomBar
import com.click.lightmemo.ui.components.TopBarTeachingBubble
import com.click.lightmemo.ui.components.shouldShow
import com.click.lightmemo.ui.components.teachingTips
import com.click.lightmemo.data.TeachingTip
import com.click.lightmemo.ui.overlay.BlurBottomSheet
import com.click.lightmemo.ui.overlay.LocalSheetTopBarMaterial
import com.click.lightmemo.ui.utils.LocalOverScrollState
import com.click.lightmemo.ui.utils.OverScrollState
import android.os.Build
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.click.lightmemo.mcp.McpPreferences
import com.click.lightmemo.mcp.McpRuntime
import androidx.navigationevent.OnBackInvokedDefaultInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.click.lightmemo.ui.screens.AddFoodRoute
import com.click.lightmemo.ui.screens.AppUpdateDialog
import com.click.lightmemo.ui.screens.ApiSettingsScreen
import com.click.lightmemo.ui.screens.AppearanceSettingsScreen
import com.click.lightmemo.ui.screens.AboutScreen
import com.click.lightmemo.ui.screens.CalorieTargetScreen
import com.click.lightmemo.ui.screens.DataManagementScreen
import com.click.lightmemo.ui.screens.FoodDatabaseScreen
import com.click.lightmemo.ui.screens.PersonalInfoScreen
import com.click.lightmemo.ui.screens.AssistantScreen
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.ui.screens.ConversationMenu
import com.click.lightmemo.ui.screens.ConversationPopup
import com.click.lightmemo.ui.nav.SecondaryPageShell
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.click.lightmemo.ui.screens.AssistantThread
import com.click.lightmemo.ui.screens.StatsScreen
import com.click.lightmemo.ui.screens.TodayScreen
import com.click.lightmemo.ui.secondary.SettingsHubActivity
import com.click.lightmemo.ui.theme.FoodTheme
import com.click.lightmemo.ui.theme.toComposeColors
import com.click.lightmemo.viewmodel.AddFoodViewModel
import com.click.lightmemo.viewmodel.AddStep
import com.click.lightmemo.viewmodel.AppUpdateViewModel
import com.click.lightmemo.viewmodel.BackupViewModel
import com.click.lightmemo.viewmodel.SettingsViewModel
import com.click.lightmemo.viewmodel.TodayViewModel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import com.kyant.backdrop.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.isRenderEffectSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow

val LocalGlassSupported = staticCompositionLocalOf { true }

/** Launcher shortcut extras — see res/xml/shortcuts.xml. */
const val EXTRA_SHORTCUT = "com.click.lightmemo.extra.SHORTCUT"

/** One-shot add-sheet action requested by a launcher shortcut. */
enum class ShortcutAddAction {
    CAMERA,
    GALLERY,
    MANUAL,
    CHAT,
}

class MainActivity : ComponentActivity() {
    internal val widgetDestination = MutableStateFlow<String?>(null)
    internal var widgetDish: String? = null
    private val openRecognition = MutableStateFlow(false)
    private val openShortcutAddAction = MutableStateFlow<ShortcutAddAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShortcutIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                (application as FoodApp).webDavBackups.backupOnOpen(this@MainActivity)
            }
        }
        setContent {
            val dark = isSystemInDarkTheme()
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ) { dark },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                onDispose {}
            }

            // Miuix OverlayBottomSheet uses NavigationEventHandler internally.  The app is not
            // hosted by a navigation library, so provide the root dispatcher explicitly instead
            // of allowing the sheet to fail during its first composition.
            val navigationEventOwner = rememberNavigationEventDispatcherOwner(parent = null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val navigationEventInput = remember(navigationEventOwner) {
                    OnBackInvokedDefaultInput(onBackInvokedDispatcher)
                }
                DisposableEffect(navigationEventOwner, navigationEventInput) {
                    navigationEventOwner.navigationEventDispatcher.addInput(navigationEventInput)
                    onDispose {
                        navigationEventOwner.navigationEventDispatcher.removeInput(navigationEventInput)
                    }
                }
            }

            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides navigationEventOwner,
            ) {
                com.click.lightmemo.ui.screens.OnboardingGate { FoodAppRoot() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            val enabled = withContext(Dispatchers.IO) {
                runCatching { McpPreferences(this@MainActivity).autoStart() }.getOrDefault(false)
            }
            if (enabled && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                && NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled()) {
                McpRuntime.start(this@MainActivity)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        widgetDish = intent?.getStringExtra(com.click.lightmemo.widget.FoodWidgets.EXTRA_DISH)
        intent?.removeExtra(com.click.lightmemo.widget.FoodWidgets.EXTRA_DISH)
        intent?.getStringExtra(com.click.lightmemo.widget.FoodWidgets.EXTRA_DESTINATION)?.let {
            widgetDestination.value = it
            intent.removeExtra(com.click.lightmemo.widget.FoodWidgets.EXTRA_DESTINATION)
        }
        if (intent?.getBooleanExtra(com.click.lightmemo.recognition.EXTRA_OPEN_RECOGNITION, false) == true) {
            openRecognition.value = true
        }
        when (intent?.getStringExtra(EXTRA_SHORTCUT)) {
            SHORTCUT_CAMERA -> openShortcutAddAction.value = ShortcutAddAction.CAMERA
            SHORTCUT_GALLERY -> openShortcutAddAction.value = ShortcutAddAction.GALLERY
            SHORTCUT_MANUAL -> openShortcutAddAction.value = ShortcutAddAction.MANUAL
            SHORTCUT_CHAT -> openShortcutAddAction.value = ShortcutAddAction.CHAT
        }
        // Drop extras so a config change does not re-open the same destination.
        intent?.removeExtra(EXTRA_SHORTCUT)
        intent?.removeExtra(com.click.lightmemo.recognition.EXTRA_OPEN_RECOGNITION)
    }

    internal fun consumeOpenRecognition() {
        openRecognition.value = false
    }

    internal fun openRecognitionState() = openRecognition

    internal fun consumeShortcutAddAction() {
        openShortcutAddAction.value = null
    }

    internal fun shortcutAddActionState() = openShortcutAddAction

    companion object {
        private const val SHORTCUT_CAMERA = "camera"
        private const val SHORTCUT_GALLERY = "gallery"
        private const val SHORTCUT_MANUAL = "manual"
        private const val SHORTCUT_CHAT = "chat"
    }
}

private enum class AppTab(val title: String) {
    TODAY("今日"),
    STATS("统计"),
    ASSISTANT("饮食助手"),
}


/** Nexio visual shell; food state stays owned by the existing ViewModels. */
@Composable
fun FoodAppRoot() {
    val todayVm: TodayViewModel = viewModel()
    val session: com.click.lightmemo.ui.secondary.TargetPlanSessionOwner = viewModel()
    val statsVm = session.stats
    val addVm: AddFoodViewModel = viewModel()
    val planVm = session.assistantPlan
    val thread: AssistantThread = viewModel()
    LaunchedEffect(thread) { thread.observe(planVm) }
    val settingsVm: SettingsViewModel = viewModel()
    val backupVm: BackupViewModel = viewModel()
    val appUpdateVm: AppUpdateViewModel = viewModel()

    FoodTheme {
            val context = LocalContext.current
            var cardCacheVersion by rememberSaveable { mutableIntStateOf(0) }
            val manageFoodCardsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                if (result.resultCode == android.app.Activity.RESULT_OK) {
                    cardCacheVersion++
                }
            }
            val addState by addVm.uiState.collectAsState()
            val appUpdateState by appUpdateVm.uiState.collectAsState()
            val selectedDate by todayVm.date.collectAsState()
            val appSettings by settingsVm.settings.collectAsState()
            val palette = remember(appSettings.colorPalette) { appSettings.colorPalette.toComposeColors() }
            val settingsError by settingsVm.error.collectAsState()
            val settingsReadError by settingsVm.readError.collectAsState()
            // Android 12（API 31–32）：玻璃降级为高斯模糊（RenderEffect），渐变模糊降级为软渐变
            val fullLiquidGlassSupported = isRuntimeShaderSupported()
            // Do not install RenderEffect backdrop layers when the user has disabled glass
            // effects. On some API 35 GPU implementations that otherwise leaves the first cold
            // frame black even though the Compose hierarchy has been laid out successfully.
            val blurGlassSupported = isRenderEffectSupported() && appSettings.glassEffectsEnabled
            val progressiveBlurEnabled = fullLiquidGlassSupported && appSettings.glassEffectsEnabled
            val softGradientBlurEnabled =
                !fullLiquidGlassSupported && blurGlassSupported &&
                    appSettings.glassEffectsEnabled && appSettings.topGradientBlurEnabled
            CompositionLocalProvider(
                LocalGlassSupported provides blurGlassSupported,
                LocalOverScrollState provides remember { OverScrollState() },
            ) {
            var selectedTab by rememberSaveable { mutableIntStateOf(0) }
            val menu = com.click.lightmemo.ui.screens.rememberConversationMenuState()
            var showAdd by rememberSaveable { mutableStateOf(false) }
            var selectedFoodIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
            var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
            var showUpdateDialog by rememberSaveable { mutableStateOf(false) }
            var todayCalendarExpanded by rememberSaveable { mutableStateOf(false) }
            var assistantStatsDate by rememberSaveable { mutableStateOf<Long?>(null) }
            var statsCalendarExpanded by rememberSaveable { mutableStateOf(false) }
            var showDatePicker by remember { mutableStateOf(false) }
            val activity = context as? MainActivity
            val widgetDestination = activity?.widgetDestination?.collectAsState()?.value
            LaunchedEffect(widgetDestination) {
                if (widgetDestination != null) {
                    selectedTab = when (widgetDestination) { "stats" -> 1; "recommend" -> 2; else -> 0 }
                    todayVm.selectDate(LocalDate.now())
                    if (widgetDestination == "recommend") activity.widgetDish?.let(statsVm::saveRecommendationResult)
                    if (widgetDestination == "recommend") session.openAssistantPage(context, null)
                    activity.widgetDish = null
                    activity.widgetDestination.value = null
                }
            }
            val openRecognition = if (activity != null) {
                activity.openRecognitionState().collectAsState().value
            } else {
                false
            }
            LaunchedEffect(openRecognition) {
                if (openRecognition) {
                    selectedTab = 0
                    showAdd = true
                    activity?.consumeOpenRecognition()
                }
            }
            val pendingShortcutAdd = if (activity != null) {
                activity.shortcutAddActionState().collectAsState().value
            } else {
                null
            }
            LaunchedEffect(pendingShortcutAdd) {
                if (pendingShortcutAdd != null) {
                    selectedTab = 0
                    addVm.setTargetDate(LocalDate.now())
                    showAdd = true
                }
            }
            LaunchedEffect(settingsError, settingsReadError) {
                (settingsError ?: settingsReadError)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            }
            val backdrop = rememberLayerBackdrop()
            val miuixBackdrop = rememberMiuixLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

            // The header can collapse before its list scrolls. Keep both states per tab.
            val todayScroll = rememberSharedScrollBehavior()
            val statsScroll = rememberSharedScrollBehavior()
            val assistantScroll = rememberSharedScrollBehavior()
            val scrollBehavior = when (selectedTab) {
                0 -> todayScroll
                1 -> statsScroll
                else -> assistantScroll
            }
            val assistantCompact by remember(assistantScroll) {
                derivedStateOf { assistantScroll.state.collapsedFraction >= 0.45f }
            }
            val todayList = rememberLazyListState()
            val statsList = rememberLazyListState()
            val assistantList = key(thread.id) { rememberLazyListState() }
            val addList = rememberLazyListState()

            val foodSelectionMode = selectedTab == 0 && selectedFoodIds.isNotEmpty()

            LaunchedEffect(selectedDate) {
                selectedFoodIds = emptySet()
                showDeleteSelectedConfirm = false
            }
            BackHandler(enabled = foodSelectionMode) {
                selectedFoodIds = emptySet()
            }
            var lastTodayDate by rememberSaveable { mutableStateOf(selectedDate.toEpochDay()) }
            LaunchedEffect(selectedDate) {
                if (lastTodayDate == selectedDate.toEpochDay()) return@LaunchedEffect
                lastTodayDate = selectedDate.toEpochDay()
                todayList.scrollToItem(0)
                todayScroll.state.heightOffset = 0f
                todayScroll.state.contentOffset = 0f
            }

            LaunchedEffect(Unit) {
                addVm.events.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            LaunchedEffect(Unit) {
                todayVm.events.collect { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }

            LaunchedEffect(appUpdateState.available) {
                showUpdateDialog = appUpdateState.available != null
            }

            val largeTitle = when (selectedTab) {
                0 -> when (selectedDate) {
                    LocalDate.now() -> "今日"
                    LocalDate.now().minusDays(1) -> "昨日"
                    else -> "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日"
                }
                else -> AppTab.entries[selectedTab].title
            }
            val compactTitle = AppTab.entries[selectedTab].title

            val tips = teachingTips()

            @Composable
            fun MainTopBar() {
                CollapsibleTopAppBar(
                    title = compactTitle,
                    largeTitle = largeTitle,
                    showLargeTitle = true,
                    showSmallTitle = if (selectedTab == 2) assistantCompact else null,
                    showShadow = if (selectedTab == 2) assistantCompact else null,
                    showGradientOverlay = true,
                    scrollBehavior = scrollBehavior,
                    endAction = when (selectedTab) {
                        0 -> if (foodSelectionMode) {
                            { glassAlpha, shadowAlpha ->
                                androidx.compose.foundation.layout.Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    LiquidTopBarButton(
                                        onClick = {
                                            val ids = selectedFoodIds
                                            if (ids.isNotEmpty()) {
                                                showDeleteSelectedConfirm = true
                                            }
                                        },
                                        backdrop = backdrop,
                                        icon = AppSymbols.Delete,
                                        contentDescription = "删除选中食物",
                                        backdropAlpha = glassAlpha,
                                        shadowAlpha = shadowAlpha,
                                    )
                                    val tip = TeachingTip.REPEAT_RECORD
                                    val showTip = tips.shouldShow(tip) && !showAdd &&
                                        !showDatePicker && !showDeleteSelectedConfirm && !showUpdateDialog
                                    TopBarTeachingBubble(
                                        text = if (showTip) stringResource(R.string.teaching_repeat_record) else null,
                                    ) {
                                        LiquidTopBarButton(
                                            onClick = {
                                                val ids = selectedFoodIds
                                                if (ids.isNotEmpty()) {
                                                    tips.complete(tip)
                                                    selectedFoodIds = emptySet()
                                                    todayVm.importSelected(ids)
                                                }
                                            },
                                            backdrop = backdrop,
                                            icon = AppSymbols.Import,
                                            contentDescription = "再记一次",
                                            backdropAlpha = glassAlpha,
                                            shadowAlpha = shadowAlpha,
                                        )
                                    }
                                }
                            }
                        } else { { glassAlpha, shadowAlpha ->
                            androidx.compose.foundation.layout.Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                            LiquidTopBarButton(
                                onClick = {
                                    manageFoodCardsLauncher.launch(
                                        android.content.Intent(
                                            context,
                                            com.click.lightmemo.ui.secondary.ManageFoodCardsActivity::class.java,
                                        ).putExtra(
                                            com.click.lightmemo.ui.secondary.ManageFoodCardsActivity.EXTRA_DATE_EPOCH_DAY,
                                            selectedDate.toEpochDay(),
                                        ),
                                    )
                                },
                                backdrop = backdrop,
                                icon = AppSymbols.GridView,
                                contentDescription = "管理食物卡片",
                                backdropAlpha = glassAlpha,
                                shadowAlpha = shadowAlpha,
                            )
                            LiquidTopBarButton(
                                onClick = { todayCalendarExpanded = !todayCalendarExpanded },
                                backdrop = backdrop,
                                icon = AppSymbols.Months,
                                contentDescription = if (todayCalendarExpanded) "收起月视图" else "展开月视图",
                                backdropAlpha = glassAlpha,
                                shadowAlpha = shadowAlpha,
                            )
                            }
                        } }
                        1 -> { { glassAlpha, shadowAlpha ->
                            LiquidTopBarButton(
                                onClick = { statsCalendarExpanded = !statsCalendarExpanded },
                                backdrop = backdrop,
                                icon = AppSymbols.Months,
                                contentDescription = if (statsCalendarExpanded) "收起月视图" else "展开月视图",
                                backdropAlpha = glassAlpha,
                                shadowAlpha = shadowAlpha,
                            )
                        } }
                        2 -> { { glassAlpha, shadowAlpha ->
                            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ConversationMenu(menu, thread, planVm, backdrop, glassAlpha, shadowAlpha)
                                LiquidTopBarButton(
                                    onClick = {
                                        context.startActivity(
                                            Intent(context, SettingsHubActivity::class.java),
                                        )
                                    },
                                    backdrop = backdrop,
                                    icon = AppIcons.settings,
                                    contentDescription = "助手设置",
                                    backdropAlpha = glassAlpha,
                                    shadowAlpha = shadowAlpha,
                                )
                            }
                        } }
                        else -> null
                    },
                )
            }

            @Composable
            fun MainBottomBar() {
                ScheduleBottomBar(
                    selectedTab = selectedTab,
                    onTabSelected = {
                        if (it != 0) {
                            selectedFoodIds = emptySet()
                            showDeleteSelectedConfirm = false
                        }
                        if (it != 1) assistantStatsDate = null
                        selectedTab = it
                        showDatePicker = false
                    },
                    liquidGlassBackdrop = backdrop,
                    addButton = {
                        LiquidAddButton(
                            onClick = {
                                addVm.setTargetDate(if (selectedTab == 0) selectedDate else LocalDate.now())
                                showAdd = true
                            },
                            backdrop = backdrop
                        )
                    }
                )
            }

            // Capture the scene once, before drawing the floating controls that consume it.
            val scene = Modifier.then(
                if (blurGlassSupported) Modifier.miuixLayerBackdrop(miuixBackdrop).layerBackdrop(backdrop)
                else Modifier,
            ).background(MiuixTheme.colorScheme.surface)

            @Composable
            fun GlassContentBox(content: @Composable () -> Unit) {
                Box(Modifier.fillMaxSize().then(if (selectedTab == 2) Modifier else scene)) {
                    CompositionLocalProvider(LocalGlassControlsBackdrop provides miuixBackdrop.takeIf { blurGlassSupported }) {
                        content()
                    }
                }
            }

            @Composable
            fun TopProgressiveBlur() {
                if (progressiveBlurEnabled && appSettings.topGradientBlurEnabled) {
                    val statusBarHeight = androidx.compose.foundation.layout.WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                    val progressiveHeight =
                        statusBarHeight + CollapsibleTopAppBarDefaults.CollapsedHeight +
                            appSettings.topGradientBlurRangeDp.dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(progressiveHeight)
                            .graphicsLayer {
                                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                        0f to Color.Black, 0.56f to Color.Black, 1f to Color.Transparent,
                                    ),
                                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                                )
                            }
                            .progressiveTextureBlur(
                                backdrop = miuixBackdrop,
                                shape = RectangleShape,
                                blurRadius = 24f,
                                gradient = ProgressiveBlur.Top,
                                enabled = true,
                            ),
                    )
                } else if (softGradientBlurEnabled) {
                    val statusBarHeight = androidx.compose.foundation.layout.WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                    val progressiveHeight =
                        statusBarHeight + CollapsibleTopAppBarDefaults.CollapsedHeight +
                            appSettings.topGradientBlurRangeDp.dp
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val gradientColor = MiuixTheme.colorScheme.surface
                    val endY = progressiveHeight.value * density.density
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(progressiveHeight)
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to gradientColor.copy(alpha = 0.9f),
                                        0.4f to gradientColor.copy(alpha = 0.82f),
                                        0.7f to gradientColor.copy(alpha = 0.6f),
                                        1.0f to gradientColor.copy(alpha = 0.0f),
                                    ),
                                    startY = 0f,
                                    endY = endY,
                                ),
                            ),
                    )
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = { key(selectedTab) { MainTopBar() } },
                    bottomBar = { MainBottomBar() },
                    content = { padding ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            GlassContentBox {
                                when (selectedTab) {
                                    0 -> TodayScreen(
                                        viewModel = todayVm,
                                        contentPadding = padding,
                                        scrollBehavior = scrollBehavior,
                                        listState = todayList,
                                        addState = addState,
                                        onCancelRecognition = addVm::cancelRecognition,
                                        onRemovePendingDish = addVm::removeDish,
                                        managementMode = false,
                                        calendarExpanded = todayCalendarExpanded,
                                        showDatePicker = showDatePicker,
                                        palette = palette,
                                        onShowDatePicker = { showDatePicker = true },
                                        onDismissDatePicker = { showDatePicker = false },
                                        selectionMode = foodSelectionMode,
                                        selectedEntryIds = selectedFoodIds,
                                        onSelectionChange = { selectedFoodIds = it },
                                        showDeleteSelectionConfirm = showDeleteSelectedConfirm,
                                        onDismissDeleteSelectionConfirm = { showDeleteSelectedConfirm = false },
                                        onConfirmDeleteSelection = {
                                            val ids = selectedFoodIds
                                            showDeleteSelectedConfirm = false
                                            selectedFoodIds = emptySet()
                                            todayVm.deleteSelected(ids)
                                        },
                                        onAddClick = {
                                            addVm.setTargetDate(selectedDate)
                                            showAdd = true
                                        },
                                        cardCacheVersion = cardCacheVersion,
                                    )
                                    1 -> StatsScreen(
                                        viewModel = statsVm,
                                        contentPadding = padding,
                                        scrollBehavior = scrollBehavior,
                                        listState = statsList,
                                        calendarExpanded = statsCalendarExpanded,
                                        initialDay = assistantStatsDate,
                                        palette = palette,
                                    )
                                    else -> AssistantScreen(
                                        thread, addVm, planVm, appSettings, padding,
                                        list = assistantList, covered = showAdd, scene = scene, inputBackdrop = backdrop,
                                        headerScroll = scrollBehavior.nestedScrollConnection,
                                        stats = statsVm,
                                        onStats = { day, month ->
                                            assistantStatsDate = day
                                            statsCalendarExpanded = month
                                            statsList.requestScrollToItem(0)
                                            selectedTab = 1
                                        },
                                        onDishes = { session.openAssistantPage(context, null) },
                                        onDetail = { session.openAssistantPage(context, it) },
                                        onFood = { showAdd = true },
                                    )
                                }
                            }
                    var sheetContentBackdrop by remember { mutableStateOf<com.kyant.backdrop.Backdrop?>(null) }
                    val statusBarsPadding = androidx.compose.foundation.layout.WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                    BlurBottomSheet(
                        show = showAdd,
                        title = when (addState.step) {
                            AddStep.PickSource -> "添加食物"
                            AddStep.Chat -> "智能识别"
                            AddStep.PresetList -> "预设食物"
                            is AddStep.PresetEdit -> "编辑预设"
                            is AddStep.Manual -> "文字录入"
                            is AddStep.ManualEdit -> "手动录入"
                            is AddStep.Review -> "识别结果"
                        },
                        liquidGlassBackdrop = if (blurGlassSupported) backdrop else null,
                        dimBackground = true,
                        sheetOffsetDp = statusBarsPadding + 5.dp,
                        resizeForIme = addState.step != AddStep.Chat,
                        extendedTopBarBlur = addState.step == AddStep.Chat,
                        snapTopBarMaterialOnScroll = addState.step == AddStep.PresetList ||
                            addState.step is AddStep.Review,
                        onDismissRequest = { if (!addState.saving) showAdd = false },
                        onSheetContentBackdropCreated = { sheetContentBackdrop = it },
                        startAction = {
                            val material = LocalSheetTopBarMaterial.current
                            LiquidTopBarButton(
                                onClick = {
                                    if (addState.saving) return@LiquidTopBarButton
                                    when {
                                        addState.step is AddStep.PickSource -> showAdd = false
                                        else -> addVm.requestSecondaryBack()
                                    }
                                },
                                backdrop = sheetContentBackdrop ?: backdrop,
                                icon = if (addState.step is AddStep.PickSource) {
                                    AppSymbols.Close
                                } else {
                                    AppSymbols.ChevronBackward
                                },
                                contentDescription = if (addState.step is AddStep.PickSource) {
                                    "关闭"
                                } else {
                                    "返回添加食物"
                                },
                                modifier = Modifier.padding(start = 18.dp),
                                iconSize = 24.dp,
                                backdropAlpha = material.backdropAlpha,
                                shadowAlpha = material.shadowAlpha,
                            )
                        },
                    ) {
                        AddFoodRoute(
                            viewModel = addVm,
                            contentPadding = PaddingValues(top = 61.dp,
                                bottom = 24.dp + if (addState.step == AddStep.Chat) statusBarsPadding + 5.dp else 0.dp),
                            scrollBehavior = null,
                            listState = addList,
                            onDone = { showAdd = false },
                            onAssistantSaved = thread::reviewSaved,
                            palette = palette,
                            pendingAddAction = pendingShortcutAdd,
                            onPendingAddActionConsumed = { activity?.consumeShortcutAddAction() },
                        )
                    }
                            TopProgressiveBlur()
                            AppUpdateDialog(
                                show = showUpdateDialog,
                                state = appUpdateState,
                                onDismiss = { showUpdateDialog = false },
                            )
                        }
                    },
                )
                ConversationPopup(
                    menu, thread, planVm, miuixBackdrop.takeIf { blurGlassSupported },
                )
            }
        }
    }
}
