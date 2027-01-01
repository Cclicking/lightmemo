package com.click.lightmemo.ui.secondary

import com.click.lightmemo.ui.components.AppSymbols
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.OnBackInvokedDefaultInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.click.lightmemo.LocalGlassSupported
import com.click.lightmemo.R
import com.click.lightmemo.data.TeachingTip
import com.click.lightmemo.ui.basic.LiquidTopBarButton
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.components.TopBarTeachingBubble
import com.click.lightmemo.ui.components.shouldShow
import com.click.lightmemo.ui.components.teachingTips
import com.click.lightmemo.ui.nav.SecondaryPageShell
import com.click.lightmemo.network.AppUpdate
import com.click.lightmemo.ui.screens.AboutScreen
import com.click.lightmemo.ui.screens.AppUpdateScreen
import com.click.lightmemo.ui.screens.ApiSettingsScreen
import com.click.lightmemo.ui.screens.ApiConfigurationScreen
import com.click.lightmemo.ui.screens.PromptSettingsScreen
import com.click.lightmemo.ui.screens.AppearanceSettingsScreen
import com.click.lightmemo.ui.screens.BackupAndRestoreScreen
import com.click.lightmemo.ui.screens.DataManagementScreen
import com.click.lightmemo.ui.screens.WebDavBackupScreen
import com.click.lightmemo.ui.screens.WebDavConnectionScreen
import com.click.lightmemo.ui.screens.WebDavRestoreScreen
import com.click.lightmemo.ui.screens.PersonalFoodMemoryScreen
import com.click.lightmemo.viewmodel.PersonalFoodMemoryViewModel
import com.click.lightmemo.ui.screens.FoodDatabaseScreen
import com.click.lightmemo.ui.screens.FoodDatabaseSearchOverlay
import com.click.lightmemo.ui.screens.EditFoodScreen
import com.click.lightmemo.ui.screens.PersonalInfoScreen
import com.click.lightmemo.ui.screens.PermissionManagementScreen
import com.click.lightmemo.ui.screens.NotificationSettingsScreen
import com.click.lightmemo.ui.screens.MineHubScreen
import com.click.lightmemo.ui.theme.FoodTheme
import com.click.lightmemo.ui.theme.toComposeColors
import com.click.lightmemo.ui.utils.LocalOverScrollState
import com.click.lightmemo.ui.utils.OverScrollState
import com.click.lightmemo.viewmodel.BackupViewModel
import com.click.lightmemo.viewmodel.AppUpdateViewModel
import com.click.lightmemo.viewmodel.SettingsViewModel
import com.click.lightmemo.viewmodel.WebDavBackupViewModel
import com.click.lightmemo.viewmodel.EditFoodViewModel
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.isRenderEffectSupported

/**
 * Real Activity host for a settings page. The system window transition applies
 * automatically — same model as NexioSchedule secondary screens.
 */
abstract class SecondarySettingsActivity : ComponentActivity() {
    protected abstract val pageTitle: String
    protected open val hasPageEndAction: Boolean = false
    protected open val headerBlurOverhang: Dp = Dp.Unspecified
    protected open val hasPageHeader: Boolean = false
    @Composable
    protected open fun PageOverlay() {}

    protected open fun onPageBack() = finish()

    @Composable
    protected open fun PageHeader(scrollBehavior: SharedScrollBehavior) = Unit

    @Composable
    protected open fun PageEndAction(
        backdrop: Backdrop,
        backdropAlpha: Float,
        shadowAlpha: Float,
    ) = Unit

    @Composable
    protected abstract fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                LocalGlassSupported provides isRenderEffectSupported(),
                LocalOverScrollState provides remember { OverScrollState() },
            ) {
                FoodTheme {
                    val settingsVm: SettingsViewModel = viewModel()
                    val backupVm: BackupViewModel = viewModel()
                    val settings by settingsVm.settings.collectAsState()
                    CompositionLocalProvider(
                        LocalGlassSupported provides (isRenderEffectSupported() && settings.glassEffectsEnabled),
                    ) {
                        SecondaryPageShell(
                            title = pageTitle,
                            onBack = ::onPageBack,
                            headerBlurOverhang = headerBlurOverhang,
                            headerBelowTitle = if (hasPageHeader) { scroll -> PageHeader(scroll) } else null,
                            endAction = if (hasPageEndAction) {
                                { backdrop, backdropAlpha, shadowAlpha ->
                                    PageEndAction(backdrop, backdropAlpha, shadowAlpha)
                                }
                            } else {
                                null
                            },
                        ) { padding, scroll ->
                            PageContent(settingsVm, backupVm, padding, scroll)
                        }
                        PageOverlay()
                    }
                }
            }
        }
    }
}

class SettingsHubActivity : SecondarySettingsActivity() {
    override val pageTitle = "设置"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        MineHubScreen(
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
            viewModel = settingsVm,
        )
    }
}

class PersonalInfoActivity : SecondarySettingsActivity() {
    override val pageTitle = "个人信息"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        PersonalInfoScreen(
            viewModel = settingsVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
        )
    }
}

class ApiSettingsActivity : SecondarySettingsActivity() {
    override val pageTitle = "AI设置"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        ApiSettingsScreen(
            viewModel = settingsVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
        )
    }
}

class ApiConfigurationActivity : SecondarySettingsActivity() {
    override val pageTitle = "配置设置"

    @Composable
    override fun PageContent(settingsVm: SettingsViewModel, backupVm: BackupViewModel, contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior) {
        ApiConfigurationScreen(settingsVm, contentPadding, scrollBehavior, rememberLazyListState(), onDeleted = { finish() })
    }
}

class PromptSettingsActivity : SecondarySettingsActivity() {
    override val pageTitle = "Prompt 修改"

    @Composable
    override fun PageContent(settingsVm: SettingsViewModel, backupVm: BackupViewModel, contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior) {
        PromptSettingsScreen(settingsVm, contentPadding, scrollBehavior, rememberLazyListState())
    }
}

class DataManagementActivity : SecondarySettingsActivity() {
    override val pageTitle = "数据管理"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        DataManagementScreen(
            viewModel = settingsVm,
            backupViewModel = backupVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
        )
    }
}

class BackupAndRestoreActivity : SecondarySettingsActivity() {
    override val pageTitle: String get() = getString(R.string.backup_and_restore)

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        BackupAndRestoreScreen(backupVm, contentPadding, scrollBehavior)
    }
}

class WebDavBackupActivity : SecondarySettingsActivity() {
    override val pageTitle: String get() = getString(R.string.webdav_title)
    private val webDavBackup: WebDavBackupViewModel by viewModels()
    private val connectionPage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) webDavBackup.reload()
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        WebDavBackupScreen(
            backup = webDavBackup,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            onRestore = { startActivity(Intent(this, WebDavRestoreActivity::class.java)) },
            onSettings = { connectionPage.launch(Intent(this, WebDavConnectionActivity::class.java)) },
        )
    }
}

class WebDavConnectionActivity : SecondarySettingsActivity() {
    override val pageTitle: String get() = getString(R.string.webdav_settings)
    override val hasPageEndAction = true
    private val webDavBackup: WebDavBackupViewModel by viewModels()

    @Composable
    override fun PageEndAction(backdrop: Backdrop, backdropAlpha: Float, shadowAlpha: Float) {
        val state by webDavBackup.state.collectAsState()
        val focus = LocalFocusManager.current
        LiquidTopBarButton(
            onClick = {
                if (state.ready && !state.busy) {
                    focus.clearFocus()
                    webDavBackup.test { message -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
                }
            },
            backdrop = backdrop,
            icon = AppSymbols.Link,
            contentDescription = stringResource(R.string.webdav_test),
            backdropAlpha = backdropAlpha,
            shadowAlpha = shadowAlpha,
        )
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        WebDavConnectionScreen(webDavBackup, contentPadding, scrollBehavior) {
            setResult(RESULT_OK)
            finish()
        }
    }
}

class WebDavRestoreActivity : SecondarySettingsActivity() {
    override val pageTitle: String get() = getString(R.string.webdav_restore_from_backup)
    override val hasPageEndAction = true
    private val webDavBackup: WebDavBackupViewModel by viewModels()

    override fun onPageBack() {
        if (webDavBackup.state.value.preview != null) webDavBackup.cancelPreview() else super.onPageBack()
    }

    @Composable
    override fun PageEndAction(backdrop: Backdrop, backdropAlpha: Float, shadowAlpha: Float) {
        val state by webDavBackup.state.collectAsState()
        if (state.preview != null) return
        LiquidTopBarButton(
            onClick = webDavBackup::loadHistory,
            backdrop = backdrop,
            icon = AppSymbols.Refresh,
            contentDescription = stringResource(R.string.webdav_refresh),
            backdropAlpha = backdropAlpha,
            shadowAlpha = shadowAlpha,
        )
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        WebDavRestoreScreen(webDavBackup, contentPadding, scrollBehavior)
    }
}

class McpSettingsActivity : SecondarySettingsActivity() {
    override val pageTitle = "MCP 服务"

    @Composable
    override fun PageContent(settingsVm: SettingsViewModel, backupVm: BackupViewModel,
        contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior) {
        val mcpVm: com.click.lightmemo.viewmodel.McpViewModel = viewModel()
        com.click.lightmemo.ui.screens.McpSettingsScreen(mcpVm, contentPadding, scrollBehavior, rememberLazyListState())
    }
}

class PersonalFoodMemoryActivity : SecondarySettingsActivity() {
    override val pageTitle = "个人食物记忆"

    @Composable
    override fun PageContent(settingsVm: SettingsViewModel, backupVm: BackupViewModel, contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior) {
        val memoryVm: PersonalFoodMemoryViewModel = viewModel()
        PersonalFoodMemoryScreen(memoryVm, contentPadding, scrollBehavior, rememberLazyListState())
    }
}

class FoodDatabaseActivity : SecondarySettingsActivity() {
    override val pageTitle = "数据库浏览"
    override val hasPageEndAction = true
    private var searchVisible by mutableStateOf(false)
    private var sourceIndex by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        sourceIndex = savedInstanceState?.getInt("databaseSource") ?: 0
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("databaseSource", sourceIndex)
        super.onSaveInstanceState(outState)
    }

    @Composable
    override fun PageOverlay() {
        FoodDatabaseSearchOverlay(
            expanded = searchVisible,
            onDismiss = { searchVisible = false },
            sourceIndex = sourceIndex,
            onSourceChange = { sourceIndex = it },
        )
    }

    @Composable
    override fun PageEndAction(
        backdrop: Backdrop,
        backdropAlpha: Float,
        shadowAlpha: Float,
    ) {
        LiquidTopBarButton(
            onClick = { searchVisible = !searchVisible },
            backdrop = backdrop,
            icon = if (searchVisible) AppSymbols.Close else AppSymbols.Search,
            contentDescription = if (searchVisible) "关闭搜索" else "搜索",
            backdropAlpha = backdropAlpha,
            shadowAlpha = shadowAlpha,
        )
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        FoodDatabaseScreen(
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
            sourceIndex = sourceIndex,
            onSourceChange = { sourceIndex = it },
        )
    }
}

class AppearanceSettingsActivity : SecondarySettingsActivity() {
    override val pageTitle = "个性化设置"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        AppearanceSettingsScreen(
            viewModel = settingsVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
        )
    }
}

class DiagnosticsActivity : SecondarySettingsActivity() {
    override val pageTitle = "诊断信息"
    @Composable
    override fun PageContent(settingsVm: SettingsViewModel, backupVm: BackupViewModel,
        contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior) {
        val diagnosticsVm: com.click.lightmemo.viewmodel.DiagnosticsViewModel = viewModel()
        com.click.lightmemo.ui.screens.DiagnosticsScreen(diagnosticsVm, contentPadding, scrollBehavior, rememberLazyListState())
    }
}

class AboutActivity : SecondarySettingsActivity() {
    override val pageTitle = "关于"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        AboutScreen(contentPadding, scrollBehavior, rememberLazyListState())
    }
}

class AppUpdateActivity : SecondarySettingsActivity() {
    companion object {
        const val EXTRA_UPDATE = "com.click.lightmemo.UPDATE"
    }

    override val pageTitle = "检查更新"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        val updateVm = viewModel<AppUpdateViewModel> {
            val update = androidx.core.content.IntentCompat.getSerializableExtra(
                intent, EXTRA_UPDATE, AppUpdate::class.java,
            )
            AppUpdateViewModel(application, update)
        }
        AppUpdateScreen(
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
            updateViewModel = updateVm,
        )
    }
}

class PermissionManagementActivity : SecondarySettingsActivity() {
    override val pageTitle = "权限管理"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        PermissionManagementScreen(
            viewModel = settingsVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
            onNotificationClick = {
                startActivity(Intent(this@PermissionManagementActivity, NotificationSettingsActivity::class.java))
            },
            onHealthConnectClick = {
                startActivity(Intent(this@PermissionManagementActivity, HealthConnectSettingsActivity::class.java))
            },
        )
    }
}

class NotificationSettingsActivity : SecondarySettingsActivity() {
    override val pageTitle = "通知"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        NotificationSettingsScreen(
            viewModel = settingsVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
        )
    }
}

class EditFoodActivity : SecondarySettingsActivity() {
    override val pageTitle = "编辑记录"
    override val hasPageEndAction: Boolean = true

    private val editVm: EditFoodViewModel by viewModels()

    override fun onPageBack() = editVm.requestBack { finish() }

    companion object {
        const val EXTRA_ENTRY_ID = "entry_id"
    }

    @Composable
    override fun PageEndAction(
        backdrop: Backdrop,
        backdropAlpha: Float,
        shadowAlpha: Float,
    ) {
        val state by editVm.uiState.collectAsState()
        val name = state.draft?.food?.name?.trim().orEmpty()
        val pinned = name.isNotEmpty() && state.pinnedNames.contains(name)
        val tips = teachingTips()
        val tip = TeachingTip.ADD_PRESET
        val canAddPreset = !pinned && !state.loading && !state.saving && !state.pinning &&
            state.draft?.validatedFood() != null
        val showTip = tips.shouldShow(tip) && canAddPreset && !state.showLeaveConfirm && state.databaseSearch == null
        TopBarTeachingBubble(text = if (showTip) stringResource(R.string.teaching_add_preset) else null) {
            LiquidTopBarButton(
                onClick = {
                    if (canAddPreset) tips.complete(tip)
                    editVm.toggleDraftPreset()
                },
                backdrop = backdrop,
                icon = if (pinned) AppSymbols.Unpin else AppSymbols.Pin,
                contentDescription = if (pinned) "取消预设" else "加入预设",
                iconSize = 24.dp,
                backdropAlpha = backdropAlpha,
                shadowAlpha = shadowAlpha,
            )
        }
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        val settings by settingsVm.settings.collectAsState()
        val entryId = intent.getLongExtra(EXTRA_ENTRY_ID, -1L)
        LaunchedEffect(entryId) {
            editVm.load(entryId)
        }
        EditFoodScreen(
            viewModel = editVm,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            listState = rememberLazyListState(),
            settings = settings,
            palette = settings.colorPalette.toComposeColors(),
            onSaved = { finish() },
            onExit = { finish() },
        )
    }
}
