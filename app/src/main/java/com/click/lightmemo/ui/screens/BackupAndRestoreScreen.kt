package com.click.lightmemo.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.click.lightmemo.R
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.secondary.WebDavBackupActivity
import com.click.lightmemo.ui.utils.overScrollVertical
import com.click.lightmemo.viewmodel.BackupViewModel
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate

@Composable
internal fun BackupAndRestoreScreen(
    backup: BackupViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: SharedScrollBehavior,
) {
    val context = LocalContext.current
    val busy by backup.busy.collectAsStateWithLifecycle()
    val message by backup.message.collectAsStateWithLifecycle()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(backup::export) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(backup::import) }
    val exportFoodDataLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(backup::exportFoodData) }

    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "导出全部数据",
                        summary = "记录、预设、个人信息、目标、模型/数据库配置和主题色",
                        enabled = !busy,
                        onClick = { exportLauncher.launch("轻食记-完整备份-${LocalDate.now()}.json") },
                    )
                    ArrowPreference(
                        title = "导入数据备份",
                        summary = "恢复设置与预设食物，并合并饮食记录",
                        enabled = !busy,
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        },
                    )
                    ArrowPreference(
                        title = "导出食物数据",
                        summary = "仅导出饮食记录及营养数据，便于 AI 分析，不含配置和个人信息",
                        enabled = !busy,
                        onClick = { exportFoodDataLauncher.launch("轻食记-食物数据-${LocalDate.now()}.json") },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.webdav_title),
                        enabled = !busy,
                        onClick = { context.startActivity(Intent(context, WebDavBackupActivity::class.java)) },
                    )
                }
            }
        }
        item {
            Text(
                text = "完整备份包含模型和数据库 API Key，请妥善保存；导出食物数据仅包含饮食记录。两种导出均不包含照片。",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (busy) {
            item { Text("正在处理，请稍候…", modifier = Modifier.padding(horizontal = 16.dp)) }
        }
    }
}
