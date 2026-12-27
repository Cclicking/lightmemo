package com.click.lightmemo.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.click.lightmemo.R
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.utils.overScrollVertical
import com.click.lightmemo.viewmodel.WebDavBackupViewModel
import com.click.lightmemo.viewmodel.WebDavField
import com.click.lightmemo.viewmodel.WebDavHistoryStatus
import com.click.lightmemo.viewmodel.WebDavRestorePreview
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.UploadCloud
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.DateFormat
import java.time.Instant
import java.util.Date

@Composable
internal fun WebDavBackupScreen(
    backup: WebDavBackupViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: SharedScrollBehavior,
    onRestore: () -> Unit,
    onSettings: () -> Unit,
) {
    val state by backup.state.collectAsStateWithLifecycle()
    val preferences = state.preferences
    val enabled = state.ready && !state.busy
    val connection = preferences.connection
    LaunchedEffect(connection?.directory, connection?.username, connection?.password) { backup.fetchLatestBackup() }

    WebDavPage(contentPadding, scrollBehavior) {
        item {
            PlanActionGroup {
                Column {
                    SwitchPreference(
                        title = stringResource(R.string.webdav_daily_backup),
                        summary = if (preferences.dailyBackupEnabled && connection == null) {
                            stringResource(R.string.webdav_connection_required)
                        } else stringResource(R.string.webdav_backup_on_open),
                        checked = preferences.dailyBackupEnabled,
                        enabled = enabled,
                        onCheckedChange = backup::setDailyBackupEnabled,
                    )
                    val time = preferences.lastBackupAt?.displayDate() ?: stringResource(R.string.webdav_no_backup)
                    val status = if (state.busy) stringResource(R.string.webdav_working) else state.feedback
                    BasicComponent(
                        title = stringResource(R.string.webdav_latest_backup),
                        summary = listOfNotNull(time, status).joinToString("\n"),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        item {
            PlanActionGroup {
                Column {
                    PlanAction(
                        title = stringResource(R.string.webdav_backup_now),
                        icon = MiuixIcons.UploadCloud,
                        enabled = enabled && connection != null,
                        onClick = backup::backup,
                    )
                    PlanAction(
                        title = stringResource(R.string.webdav_restore_from_backup),
                        icon = MiuixIcons.Download,
                        enabled = enabled && preferences.connection != null,
                        onClick = onRestore,
                    )
                    PlanAction(
                        title = stringResource(R.string.webdav_settings),
                        icon = MiuixIcons.Settings,
                        enabled = enabled,
                        onClick = onSettings,
                    )
                }
            }
        }
    }
}

@Composable
internal fun WebDavConnectionScreen(
    backup: WebDavBackupViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: SharedScrollBehavior,
    onSaved: () -> Unit,
) {
    val state by backup.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf<WebDavField?>(null) }
    val enabled = state.ready && !state.busy

    WebDavPage(contentPadding, scrollBehavior) {
        item {
            PlanActionGroup {
                Column {
                    WebDavField.entries.forEach { field ->
                        val title = stringResource(
                            when (field) {
                                WebDavField.ADDRESS -> R.string.webdav_address
                                WebDavField.USERNAME -> R.string.webdav_username
                                WebDavField.PASSWORD -> R.string.webdav_password
                            },
                        )
                        val value = when (field) {
                            WebDavField.ADDRESS -> state.draft.address
                            WebDavField.USERNAME -> state.draft.username
                            WebDavField.PASSWORD -> state.draft.password
                        }
                        WebDavConnectionField(
                            field = field,
                            title = title,
                            value = value,
                            enabled = enabled,
                            editing = editing == field && enabled,
                            onEdit = { editing = field },
                            onValueChange = { backup.edit(field, it) },
                            onFinish = { if (editing == field) editing = null },
                        )
                    }
                }
            }
        }
        state.feedback?.let { message -> item { WebDavMessage(message) } }
        item {
            Button(
                onClick = {
                    focus.clearFocus()
                    editing = null
                    backup.save(onSaved)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text(stringResource(R.string.webdav_save)) }
        }
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SmallTitle(
                    text = stringResource(R.string.webdav_backup_hint_title),
                    insideMargin = PaddingValues(0.dp),
                )
                Text(
                    text = stringResource(R.string.webdav_backup_hint),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Text(
                    text = stringResource(R.string.webdav_backup_hint_example),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun WebDavConnectionField(
    field: WebDavField,
    title: String,
    value: String,
    enabled: Boolean,
    editing: Boolean,
    onEdit: () -> Unit,
    onValueChange: (String) -> Unit,
    onFinish: () -> Unit,
) {
    val isPassword = field == WebDavField.PASSWORD
    val valueStyle = MiuixTheme.textStyles.body2.copy(textAlign = TextAlign.End)
    val valueHeight = with(LocalDensity.current) { 28.sp.toDp() }.coerceAtLeast(32.dp)

    BasicComponent(
        title = title,
        enabled = enabled,
        onClick = onEdit.takeUnless { editing },
        endActions = {
            Box(
                modifier = Modifier.width(176.dp).height(valueHeight)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (editing) {
                    val requester = remember { FocusRequester() }
                    val focus = LocalFocusManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    var hadFocus by remember { mutableStateOf(false) }
                    LaunchedEffect(requester) {
                        requester.requestFocus()
                        keyboard?.show()
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier.fillMaxWidth()
                            .focusRequester(requester)
                            .onFocusChanged {
                                if (it.isFocused) hadFocus = true else if (hadFocus) onFinish()
                            }
                            .semantics { contentDescription = title },
                        textStyle = valueStyle.copy(color = MiuixTheme.colorScheme.onSurface),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = when (field) {
                                WebDavField.ADDRESS -> KeyboardType.Uri
                                WebDavField.USERNAME -> KeyboardType.Text
                                WebDavField.PASSWORD -> KeyboardType.Password
                            },
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    )
                } else {
                    Text(
                        text = when {
                            value.isBlank() -> stringResource(R.string.webdav_unset)
                            isPassword -> "••••••••"
                            else -> value
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = valueStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    )
}

@Composable
internal fun WebDavRestoreScreen(
    backup: WebDavBackupViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: SharedScrollBehavior,
) {
    val state by backup.state.collectAsStateWithLifecycle()
    val preview = state.preview
    LaunchedEffect(state.preferences.connection, state.busy, state.historyStatus) {
        if (!state.busy && state.historyStatus == WebDavHistoryStatus.NOT_REQUESTED) backup.loadHistory()
    }
    BackHandler(enabled = preview != null) { backup.cancelPreview() }

    val status = when {
        state.busy -> stringResource(
            if (state.historyStatus == WebDavHistoryStatus.LOADING) R.string.webdav_loading_history
            else R.string.webdav_working,
        )
        state.feedback != null -> state.feedback
        state.historyStatus == WebDavHistoryStatus.LOADED && state.versions.isEmpty() ->
            stringResource(R.string.webdav_history_empty)
        state.ready && state.preferences.connection == null -> stringResource(R.string.webdav_connection_required)
        else -> null
    }
    WebDavPage(contentPadding, scrollBehavior) {
        if (preview != null) {
            item { WebDavRestorePreviewCard(preview, state.busy, state.feedback, backup::cancelPreview, backup::restore) }
        } else {
            status?.let { message -> item { WebDavMessage(message) } }
            items(state.versions, key = { it.filename }) { version ->
                PlanActionGroup {
                    ArrowPreference(
                        title = version.createdAt.displayDate(),
                        enabled = !state.busy,
                        onClick = { backup.preview(version) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WebDavRestorePreviewCard(
    preview: WebDavRestorePreview,
    busy: Boolean,
    feedback: String?,
    onCancel: () -> Unit,
    onRestore: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.webdav_restore_title), style = MiuixTheme.textStyles.title4)
                Text(preview.version.createdAt.displayDate(), style = MiuixTheme.textStyles.main)
                Text(stringResource(R.string.webdav_restore_record_count, preview.recordCount))
                Text(stringResource(R.string.webdav_restore_summary), style = MiuixTheme.textStyles.body2)
            }
        }
        if (busy) WebDavMessage(stringResource(R.string.webdav_working)) else feedback?.let { WebDavMessage(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onCancel, modifier = Modifier.weight(1f), enabled = !busy) {
                Text(stringResource(R.string.webdav_cancel))
            }
            Button(
                onClick = onRestore,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text(stringResource(R.string.webdav_restore)) }
        }
    }
}

@Composable
private fun WebDavPage(
    padding: PaddingValues,
    scrollBehavior: SharedScrollBehavior,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 12.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun WebDavMessage(message: String) {
    Text(
        text = message,
        modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

private fun Instant.displayDate(): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date.from(this))
