package com.click.lightmemo.widget

import android.app.AppOpsManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import android.widget.Toast
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.click.lightmemo.FoodApp
import com.click.lightmemo.domain.Nutrition
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.secondary.SecondarySettingsActivity
import com.click.lightmemo.ui.utils.overScrollVertical
import com.click.lightmemo.viewmodel.BackupViewModel
import com.click.lightmemo.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*

internal enum class InstallStep { SETTINGS, SEND, MANUAL }

internal fun installStep(supported: Boolean, allowed: Boolean?, returning: Boolean) = when {
    !supported -> InstallStep.MANUAL
    allowed == false && !returning -> InstallStep.SETTINGS
    returning && allowed != true -> InstallStep.MANUAL
    else -> InstallStep.SEND
}

internal fun hasNewWidget(before: Set<Int>, after: IntArray) = after.any { it !in before }

class HyperWidgetActivity : SecondarySettingsActivity() {
    override val pageTitle = "澎湃 OS 小组件"

    private val receiver = ComponentName("com.miui.home", "com.miui.home.launcher.InstallWidgetReceiver")

    private fun supported() = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val info = packageManager.getReceiverInfo(receiver, 0)
        val required = info.permission
        val granted = required == null || checkSelfPermission(required) == android.content.pm.PackageManager.PERMISSION_GRANTED
        info.enabled && info.exported && granted &&
            home.resolveActivity(packageManager)?.packageName == receiver.packageName
    }.getOrDefault(false)

    // Some ROMs hide the numeric vendor AppOp. Unknown is not proof of denial.
    private fun shortcutAllowed(): Boolean? = runCatching {
        val method = AppOpsManager::class.java.getMethod("checkOpNoThrow",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        method.invoke(getSystemService(AppOpsManager::class.java), 10017, Process.myUid(), packageName) ==
            AppOpsManager.MODE_ALLOWED
    }.getOrNull()

    private suspend fun install(kind: WidgetKind): Boolean {
        val provider = ComponentName(this, kind.hyperProvider)
        val manager = AppWidgetManager.getInstance(this)
        val before = manager.getAppWidgetIds(provider).toSet()
        sendBroadcast(Intent("com.miui.home.launcher.action.INSTALL_WIDGET")
            .setComponent(receiver)
            .putExtra("miui.intent.extra.provider_component_name", provider)
            .putExtra("android.intent.extra.UID", Process.myUid())
            .putExtra("packageName", packageName)
            .putExtra("className", provider.className)
            .putExtra("skipConfirmDialog", true)
            .putExtra("install-widget", true))
        repeat(12) {
            delay(250)
            if (hasNewWidget(before, manager.getAppWidgetIds(provider))) return true
        }
        return false
    }

    @Composable
    override fun PageContent(
        settingsVm: SettingsViewModel,
        backupVm: BackupViewModel,
        contentPadding: PaddingValues,
        scrollBehavior: SharedScrollBehavior,
    ) {
        val settings by settingsVm.settings.collectAsState()
        val repository = (application as FoodApp).foodLogRepository
        val logs by remember(repository) { repository.allLogs() }.collectAsState(initial = emptyList())
        val totals = remember(logs) {
            logs.groupBy { it.dateEpochDay }.mapValues { (_, entries) ->
                entries.fold(Nutrition()) { sum, entry -> sum + entry.nutrition }
            }
        }
        val scope = rememberCoroutineScope()
        val manual = "长按桌面，选择「添加小部件」，搜索「轻食记」。"
        var pending by rememberSaveable { mutableStateOf<WidgetKind?>(null) }
        var adding by remember { mutableStateOf<WidgetKind?>(null) }
        var toast by remember { mutableStateOf<Toast?>(null) }
        fun notifyUser(message: String) {
            toast?.cancel()
            toast = Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).also { it.show() }
        }
        fun send(kind: WidgetKind) {
            adding = kind
            scope.launch {
                try {
                    if (install(kind)) notifyUser("已添加到桌面")
                    else notifyUser("请查看桌面并检查「桌面快捷方式」权限。")
                } catch (_: SecurityException) {
                    notifyUser("桌面拒绝添加，请长按桌面手动添加。")
                } finally {
                    adding = null
                }
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val kind = pending
            pending = null
            if (kind != null) {
                if (installStep(supported(), shortcutAllowed(), true) == InstallStep.SEND) send(kind)
                else notifyUser("请允许「桌面快捷方式」权限后重试。")
            }
        }
        val available = remember { supported() }
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(16.dp, contentPadding.calculateTopPadding() + 16.dp,
                16.dp, contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = if (available) "首次添加时，请按提示允许「桌面快捷方式」。" else manual,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            WidgetKind.entries.forEach { kind ->
                item(key = kind.name) {
                    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        BasicComponent(title = kind.title)
                        WidgetInstancePreview(AppWidgetManager.INVALID_APPWIDGET_ID, kind, settings, totals, hyper = true)
                        Button(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            enabled = pending == null && adding == null,
                            onClick = {
                                when (installStep(supported(), if (available) shortcutAllowed() else null, false)) {
                                    InstallStep.MANUAL -> notifyUser(manual)
                                    InstallStep.SEND -> send(kind)
                                    InstallStep.SETTINGS -> {
                                        pending = kind
                                        notifyUser("请开启「桌面快捷方式」，返回后将自动添加。")
                                        runCatching {
                                            permission.launch(Intent("miui.intent.action.APP_PERM_EDITOR")
                                                .setPackage("com.miui.securitycenter")
                                                .putExtra("extra_pkgname", packageName))
                                        }.onFailure {
                                            pending = null
                                            notifyUser("无法打开权限设置，请长按桌面手动添加。")
                                        }
                                    }
                                }
                            },
                        ) {
                            Text(when {
                                adding == kind -> "正在确认…"
                                available -> "添加到桌面"
                                else -> "查看手动添加步骤"
                            })
                        }
                    }
                }
            }
        }
    }
}
