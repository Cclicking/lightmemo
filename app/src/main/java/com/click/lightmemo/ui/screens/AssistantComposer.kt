package com.click.lightmemo.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.click.lightmemo.ui.basic.fadeOnPress
import com.click.lightmemo.ui.components.AppSymbols
import com.click.lightmemo.ui.components.LocalGlassControlsBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.draw.clip
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape

import com.click.lightmemo.ui.components.NavigationAddWidth
import com.click.lightmemo.ui.components.NavigationGap
import com.click.lightmemo.ui.components.NavigationTabFraction
import java.time.LocalTime
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class WelcomeExamples(val record: String, val report: String, val suggestion: String)

internal val localExamples = listOf(
    WelcomeExamples("今天早餐和昨天一样", "今天还差多少蛋白质？", "晚餐吃什么好？"),
    WelcomeExamples("昨天午餐吃了什么？", "看看本周饮食周报", "今天还能吃多少热量？"),
    WelcomeExamples("把今天午餐的米饭改成150克", "近三天的热量统计", "推荐一份早餐"),
    WelcomeExamples("刚才那顿算午餐", "昨天和今天晚餐热量对比", "本周计划执行得怎么样？"),
    WelcomeExamples("删除今天早餐的牛奶", "分析最近一周的饮食", "今天还缺哪些营养？"),
)

internal val allExamples = listOf(
    WelcomeExamples("早餐吃了两个鸡蛋和一杯牛奶", "今天摄入了多少热量？", "制定一周减脂计划"),
) + localExamples

@Composable
internal fun AssistantWelcome(enabled: Boolean, examples: WelcomeExamples, onExample: (String) -> Unit) {
    val hour by produceState(LocalTime.now().hour) {
        while (true) {
            value = LocalTime.now().hour
            delay(60_000)
        }
    }
    val greeting = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        else -> "晚上好"
    }
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp, 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val width = Modifier.widthIn(max = 416.dp).fillMaxWidth()
        Column(width.padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.padding(bottom = 6.dp).size(36.dp)) {
                val r = size.minDimension / 2
                val star = Path().apply {
                    moveTo(r, 0f)
                    quadraticTo(r * 1.12f, r * 0.88f, 2 * r, r)
                    quadraticTo(r * 1.12f, r * 1.12f, r, 2 * r)
                    quadraticTo(r * 0.88f, r * 1.12f, 0f, r)
                    quadraticTo(r * 0.88f, r * 0.88f, r, 0f)
                    close()
                }
                drawPath(star, Brush.linearGradient(listOf(Color(0xFF72D9FF), Color(0xFF3968FF))))
            }
            Text("$greeting，今天吃了什么？", style = MiuixTheme.textStyles.title2, fontSize = 26.sp)
            Text("记录饮食、分析营养，或一起规划下一餐。", fontSize = 14.sp,
                color = colors.onSurfaceVariantSummary)
        }
        @Composable
        fun Example(example: String, icon: ImageVector, tint: Color) {
            val interaction = remember { MutableInteractionSource() }
            Row(
                width.heightIn(min = 48.dp)
                    .fadeOnPress(interaction)
                    .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                        onExample(example)
                    }.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, null, Modifier.size(20.dp), tint = tint)
                Text(example, fontSize = 15.sp, modifier = Modifier.weight(1f),
                    color = colors.onSurface.copy(alpha = if (enabled) 0.84f else 0.42f))
                val arrow = colors.onSurfaceVariantSummary.copy(alpha = 0.75f)
                Canvas(Modifier.size(16.dp)) {
                    val u = size.width / 16
                    val end = Offset(13 * u, 3 * u)
                    for (start in listOf(Offset(3 * u, 13 * u), Offset(4 * u, 3 * u), Offset(13 * u, 12 * u))) {
                        drawLine(arrow, start, end, 1.5.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
        Example(examples.record, AppSymbols.Notes, Color(0xFFE7A448))
        Example(examples.report, AppSymbols.Years, Color(0xFF42B79A))
        Example(examples.suggestion, AppSymbols.Messages, colors.primary)
    }
}

@Composable
internal fun AssistantComposer(
    thread: AssistantThread, enabled: Boolean, focus: FocusRequester, imeVisible: Boolean,
    exampleRevision: Int,
    configured: Boolean, onDishes: () -> Unit, onStats: () -> Unit, onBrowse: () -> Unit, onPlan: () -> Unit,
    onSend: () -> Unit, onStop: (() -> Unit)?,
) {
    var focused by remember { mutableStateOf(false) }
    var menuOpen by remember(thread.id) { mutableStateOf(false) }
    val showShortcuts = thread.turns.isEmpty() && onStop == null && !thread.loading
    val manager = LocalFocusManager.current
    LaunchedEffect(imeVisible) {
        if (!imeVisible && focused) manager.clearFocus()
    }
    LaunchedEffect(showShortcuts) {
        if (!showShortcuts) menuOpen = false
    }
    BackHandler(menuOpen) { menuOpen = false }
    val rotation by animateFloatAsState(if (menuOpen) 45f else 0f, tween(200), label = "shortcutToggle")
    val corner = CornerSize(50)
    val shape = remember { GlassShape(corner, corner, corner, corner) }
    val tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val restingWidth = maxWidth * NavigationTabFraction + NavigationGap + NavigationAddWidth
        val expandedWidth = maxWidth - 32.dp
        val width by animateDpAsState(
            if (focused || imeVisible || menuOpen) expandedWidth else minOf(restingWidth, expandedWidth),
            tween(200), label = "assistantComposerWidth",
        )
        Column(Modifier.width(expandedWidth), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(
                visible = showShortcuts && menuOpen,
                enter = fadeIn(tween(200)) + expandVertically(tween(200), expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200), shrinkTowards = Alignment.Bottom),
            ) {
                val shortcutSize = with(androidx.compose.ui.platform.LocalDensity.current) {
                    minOf(14f, ((expandedWidth - 104.dp) / 13f).toSp().value).sp
                }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    @Composable
                    fun Shortcut(label: String, icon: ImageVector, active: Boolean = true, action: () -> Unit) {
                        val press = remember { MutableInteractionSource() }
                        val color = if (active) tint else tint.copy(alpha = 0.35f)
                        Row(
                            Modifier.heightIn(min = 48.dp).fadeOnPress(press).clickable(
                                interactionSource = press, indication = null, enabled = active, role = Role.Button,
                            ) {
                                menuOpen = false
                                action()
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(icon, null, Modifier.size(16.dp), tint = color)
                            Text(label, fontSize = shortcutSize, color = color, maxLines = 1)
                        }
                    }
                    Shortcut("吃什么", AppSymbols.AiScan, action = onDishes)
                    Shortcut("统计", AppSymbols.Years, action = onStats)
                    Shortcut("我的计划", AppSymbols.Months, action = onBrowse)
                    Shortcut("制定计划", AppSymbols.Edit, enabled && configured, onPlan)
                }
            }
            Box(Modifier.width(width)) {
                AssistantChatInput(
                    thread.input, when {
                        thread.pendingDates != null -> "输入目标、日期或回复…"
                        thread.planning -> "回复助手…"
                        else -> "记录饮食，安排下一餐"
                    },
                    enabled = enabled, onInputChange = { thread.input = it },
                    selectionRevision = exampleRevision, onSend = onSend, floating = true, capsule = true, glass = true,
                    modifier = Modifier.onFocusChanged {
                        focused = it.isFocused
                        if (focused) menuOpen = false
                    }.focusRequester(focus).glassPanel(
                        backdrop = LocalGlassControlsBackdrop.current,
                        shape = shape,
                        material = GlassNavigationBarDefaults.material(),
                        stroke = GlassNavigationBarDefaults.stroke(),
                        shadow = GlassShadows.Float,
                        shading = false,
                        fallback = Modifier.clip(shape).background(MiuixTheme.colorScheme.surfaceContainer),
                    ),
                    beforeSend = if (!showShortcuts) null else ({
                        val press = remember { MutableInteractionSource() }
                        Box(
                            Modifier.size(44.dp).clickable(interactionSource = press, indication = null, role = Role.Button) {
                                manager.clearFocus()
                                menuOpen = !menuOpen
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(AppSymbols.Add, if (menuOpen) "收起快捷菜单" else "展开快捷菜单",
                                Modifier.size(21.dp).rotate(rotation).fadeOnPress(press), tint = tint)
                        }
                    }),
                    onStop = onStop, animateAction = true,
                )
            }
        }
    }
}
