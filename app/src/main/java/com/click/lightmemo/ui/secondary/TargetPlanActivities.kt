package com.click.lightmemo.ui.secondary

import android.app.Application
import android.content.Context
import androidx.compose.foundation.lazy.rememberLazyListState
import com.click.lightmemo.ui.screens.RecommendScreen
import com.click.lightmemo.viewmodel.StatsViewModel
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.click.lightmemo.FoodApp
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.screens.DailyGoalsScreen
import com.click.lightmemo.ui.screens.PlanPage
import com.click.lightmemo.ui.screens.TargetGoalTabs
import com.click.lightmemo.ui.screens.TargetPlanDetailsScreen
import com.click.lightmemo.viewmodel.BackupViewModel
import com.click.lightmemo.viewmodel.SettingsViewModel
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import java.time.LocalDate
import java.util.UUID

private const val ExtraSession = "targetPlanSession"
private const val ExtraPage = "targetPlanPage"
private const val ExtraDay = "targetPlanDay"
private const val ExtraFromChat = "targetPlanFromChat"

// The daily-goals activity owns the conversation while each detail page has its own window.
internal class TargetPlanSessionOwner(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    val id: String = state.get<String>(ExtraSession) ?: UUID.randomUUID().toString().also { state[ExtraSession] = it }
    private val models by lazy {
        val app = getApplication<FoodApp>()
        ViewModelProvider.create(app.targetPlanSessions.getOrPut(id) { ViewModelStore() },
            ViewModelProvider.AndroidViewModelFactory.getInstance(app))
    }
    val assistantPlan get() = models[TargetPlanViewModel::class]
    val stats get() = models[StatsViewModel::class]

    fun openAssistantPage(context: Context, page: PlanPage?) {
        val target = if (page == null) AssistantDishesActivity::class.java else TargetPlanActivity::class.java
        context.startActivity(Intent(context, target)
            .putExtra(ExtraSession, id)
            .putExtra(ExtraPage, page?.name)
            .putExtra(ExtraFromChat, true)
            .putExtra("assistantPage", true))
    }

    val advanced = state.getStateFlow("advancedTargets", false)
    val day = state.getStateFlow("selectedTargetDay", LocalDate.now().toEpochDay())
    val calendarRevision = state.getStateFlow("calendarRevision", 0)

    fun selectTab(advanced: Boolean) { state["advancedTargets"] = advanced }
    fun selectDay(day: Long) { state["selectedTargetDay"] = day }

    fun showAppliedPlan(day: Long) {
        selectDay(day)
        selectTab(true)
        state["calendarRevision"] = calendarRevision.value + 1
    }

    override fun onCleared() {
        getApplication<FoodApp>().targetPlanSessions.remove(id)?.clear()
    }
}

private fun FoodApp.targetPlan(id: String): TargetPlanViewModel {
    val store = targetPlanSessions.getOrPut(id) { ViewModelStore() }
    return ViewModelProvider.create(store, ViewModelProvider.AndroidViewModelFactory.getInstance(this))[
        TargetPlanViewModel::class
    ]
}

class CalorieTargetActivity : SecondarySettingsActivity() {
    companion object {
        fun browse(context: android.content.Context) {
            context.startActivity(Intent(context, CalorieTargetActivity::class.java)
                .putExtra("advancedTargets", true))
        }
    }

    override val pageTitle = "每日目标"
    override val headerBlurOverhang = 24.dp
    override val hasPageHeader = true
    private val session: TargetPlanSessionOwner by viewModels()
    private val plan by lazy { (application as FoodApp).targetPlan(session.id) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra(ExtraSession) == session.id && intent.hasExtra(ExtraDay)) {
            plan.clearMessage()
            session.showAppliedPlan(intent.getLongExtra(ExtraDay, LocalDate.now().toEpochDay()))
        }
    }

    @Composable
    override fun PageHeader(scrollBehavior: SharedScrollBehavior) {
        val advanced by session.advanced.collectAsState()
        val busy by plan.busy.collectAsState()
        TargetGoalTabs(advanced, busy, scrollBehavior, session::selectTab)
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        val advanced by session.advanced.collectAsState()
        val day by session.day.collectAsState()
        val calendarRevision by session.calendarRevision.collectAsState()
        DailyGoalsScreen(
            settingsVm, plan, contentPadding, scrollBehavior, advanced, day, calendarRevision, session::selectDay,
        ) { page ->
            plan.clearMessage()
            startActivity(Intent(this, TargetPlanActivity::class.java)
                .putExtra(ExtraSession, session.id)
                .putExtra(ExtraPage, page.name)
                .putExtra(ExtraDay, day))
        }
    }
}

class TargetPlanActivity : SecondarySettingsActivity() {
    private val page by lazy {
        PlanPage.entries.firstOrNull { it.name == intent.getStringExtra(ExtraPage) }
    }
    private val sessionId by lazy { intent.getStringExtra(ExtraSession) }
    private val plan by lazy { sessionId?.let { (application as FoodApp).targetPlan(it) } }
    override val pageTitle: String get() = page?.title.orEmpty()
    override val headerBlurOverhang = 24.dp
    // The conversation can scroll to an answer without dispatching a scroll gesture to the header.
    override val alwaysShowHeaderBlur: Boolean get() = page == PlanPage.Chat

    override fun onPageBack() {
        if (plan?.busy?.value == true) return
        plan?.clearMessage()
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) plan?.clearMessage()
    }

    private fun open(next: PlanPage) {
        plan?.clearMessage()
        startActivity(Intent(this, TargetPlanActivity::class.java)
            .putExtra(ExtraSession, sessionId)
            .putExtra(ExtraPage, next.name)
            .putExtra(ExtraDay, intent.getLongExtra(ExtraDay, LocalDate.now().toEpochDay()))
            .putExtra(ExtraFromChat, page == PlanPage.Chat))
    }

    private fun returnToCalendar(focusDay: Long? = null) {
        plan?.clearMessage()
        startActivity(Intent(this, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(ExtraSession, sessionId)
            .apply { if (focusDay != null) putExtra(ExtraDay, focusDay) })
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        val currentPage = page ?: return
        val viewModel = plan ?: return
        val settings by settingsVm.settings.collectAsState()
        val ready by settingsVm.settingsReady.collectAsState()
        val busy by viewModel.busy.collectAsState()
        val fromChat = intent.getBooleanExtra(ExtraFromChat, false)
        val hasLargeTitle = LocalConfiguration.current.screenWidthDp < 600
        val pagePadding = remember(contentPadding, scrollBehavior, hasLargeTitle) {
            object : PaddingValues by contentPadding {
                override fun calculateTopPadding() = contentPadding.calculateTopPadding() +
                    if (hasLargeTitle) {
                        val expanded = 1f - (scrollBehavior.state.collapsedFraction / 0.45f).coerceIn(0f, 1f)
                        16.dp * expanded
                    } else 0.dp
            }
        }
        BackHandler(enabled = busy) {}
        if (ready) TargetPlanDetailsScreen(
            currentPage, settings, viewModel, pagePadding, scrollBehavior,
            selected = intent.getLongExtra(ExtraDay, LocalDate.now().toEpochDay()),
            fromChat = fromChat, showRange = intent.getBooleanExtra("assistantPage", false),
            onOpen = ::open,
            onBack = ::onPageBack,
            onChatReady = {
                if (!fromChat) open(PlanPage.Chat)
                finish()
            },
            onDayEdited = { returnToCalendar() },
            onApplied = {
                if (intent.getBooleanExtra("assistantPage", false)) {
                    CalorieTargetActivity.browse(this)
                    finish()
                } else returnToCalendar(it)
            },
        )
    }
}

class AssistantDishesActivity : SecondarySettingsActivity() {
    override val pageTitle = "吃什么"

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel, backupVm: BackupViewModel,
        contentPadding: PaddingValues, scrollBehavior: SharedScrollBehavior,
    ) {
        val app = application as FoodApp
        val store = app.targetPlanSessions[intent.getStringExtra(ExtraSession)]
        if (store == null) {
            androidx.compose.runtime.LaunchedEffect(Unit) { finish() }
            return
        }
        val stats = remember(store) {
            ViewModelProvider.create(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[StatsViewModel::class]
        }
        RecommendScreen(stats, contentPadding, scrollBehavior, rememberLazyListState())
    }
}
