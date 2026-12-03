package com.click.lightmemo.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.click.lightmemo.FoodApp
import com.click.lightmemo.R
import com.click.lightmemo.data.BackupDocuments
import com.click.lightmemo.data.PreparedWebDavRestore
import com.click.lightmemo.data.WebDavPreferences
import com.click.lightmemo.network.WebDavConfig
import com.click.lightmemo.network.WebDavException
import com.click.lightmemo.network.WebDavProblem
import com.click.lightmemo.network.WebDavVersion
import com.click.lightmemo.notification.MealReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import javax.net.ssl.SSLException

internal enum class WebDavField { ADDRESS, USERNAME, PASSWORD }

internal data class WebDavDraft(val address: String = "", val username: String = "", val password: String = "") {
    fun config(): WebDavConfig = WebDavConfig.create(address, username, password)
}

internal data class WebDavBackupState(
    val preferences: WebDavPreferences = WebDavPreferences(),
    val draft: WebDavDraft = WebDavDraft(),
    val versions: List<WebDavVersion> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val historyStatus: WebDavHistoryStatus = WebDavHistoryStatus.NOT_REQUESTED,
    val feedback: String? = null,
    val preview: WebDavRestorePreview? = null,
)

internal enum class WebDavHistoryStatus { NOT_REQUESTED, LOADING, LOADED, FAILED }

internal data class WebDavRestorePreview(val version: WebDavVersion, val recordCount: Int)

internal class WebDavBackupViewModel(private val app: Application) : AndroidViewModel(app) {
    private val foodApp = app as FoodApp
    private val logs = foodApp.foodLogRepository
    private val settings = foodApp.settingsRepository
    private val documents = BackupDocuments(logs, settings)
    private val configStore = foodApp.webDavConfigStore
    private val client = foodApp.webDavClient
    private val mutableState = MutableStateFlow(WebDavBackupState())
    val state = mutableState.asStateFlow()
    private var preparedRestore: PreparedWebDavRestore? = null

    init {
        reload()
        viewModelScope.launch {
            foodApp.webDavBackups.latestUpload.collect { upload ->
                upload?.let { updateLatestBackup(it.connection, it.createdAt) }
            }
        }
    }

    fun reload() = perform(R.string.webdav_config_read_error) {
        try {
            val preferences = withContext(Dispatchers.IO) { configStore.read() }
            val connection = preferences.connection
            val draft = connection?.let { WebDavDraft(it.directory.toString(), it.username, it.password) }
                ?: WebDavDraft()
            mutableState.update { it.copy(preferences = preferences, draft = draft) }
        } finally {
            mutableState.update { it.copy(ready = true) }
        }
    }

    fun setDailyBackupEnabled(enabled: Boolean) = perform(R.string.webdav_config_write_error) {
        val preferences = withContext(Dispatchers.IO) { configStore.update { it.copy(dailyBackupEnabled = enabled) } }
        mutableState.update { it.copy(preferences = preferences) }
    }

    fun edit(field: WebDavField, value: String) {
        if (state.value.busy) return
        mutableState.update { current ->
            val draft = when (field) {
                WebDavField.ADDRESS -> current.draft.copy(address = value)
                WebDavField.USERNAME -> current.draft.copy(username = value)
                WebDavField.PASSWORD -> current.draft.copy(password = value)
            }
            current.copy(draft = draft, feedback = null)
        }
    }

    fun test(onResult: (String) -> Unit) = perform(R.string.webdav_network_error, onError = onResult) {
        val connection = state.value.draft.config()
        withContext(Dispatchers.IO) { client.list(connection) }
        onResult(app.getString(R.string.webdav_test_success))
    }

    fun save(onSaved: () -> Unit) = perform(R.string.webdav_config_write_error) {
        val connection = state.value.draft.config()
        val preferences = withContext(Dispatchers.IO) { configStore.saveConnection(connection) }
        mutableState.update { it.copy(preferences = preferences) }
        onSaved()
    }

    suspend fun fetchLatestBackup() {
        val preferences = state.value.preferences
        val connection = preferences.connection ?: return
        val latest = try {
            withContext(Dispatchers.IO) {
                client.list(connection).firstOrNull()?.createdAt?.also {
                    runCatching { configStore.recordBackup(connection, it) }
                }
            }
        } catch (_: IOException) {
            null
        }
        latest?.let { updateLatestBackup(connection, it) }
    }

    fun backup() = perform(R.string.webdav_backup_error) {
        val result = foodApp.webDavBackups.upload(automatic = false) ?: return@perform
        val message = when {
            !result.pruned -> R.string.webdav_pruning_error
            !result.timeSaved -> R.string.webdav_backup_time_write_error
            else -> R.string.webdav_backup_success
        }
        showMessage(app.getString(message))
    }

    private fun updateLatestBackup(connection: WebDavConfig, createdAt: Instant) {
        mutableState.update { current ->
            val preferences = current.preferences
            val previous = preferences.lastBackupAt
            if (connection.sameFolderAs(preferences.connection) && (previous == null || createdAt > previous)) {
                current.copy(preferences = preferences.copy(lastBackupAt = createdAt))
            } else current
        }
    }

    fun loadHistory() {
        val connection = state.value.preferences.connection ?: return
        perform(R.string.webdav_network_error) {
            preparedRestore = null
            mutableState.update { it.copy(preview = null, historyStatus = WebDavHistoryStatus.LOADING) }
            try {
                val versions = withContext(Dispatchers.IO) { client.list(connection) }
                mutableState.update { it.copy(versions = versions, historyStatus = WebDavHistoryStatus.LOADED) }
            } finally {
                mutableState.update {
                    if (it.historyStatus == WebDavHistoryStatus.LOADING) {
                        it.copy(historyStatus = WebDavHistoryStatus.FAILED)
                    } else it
                }
            }
        }
    }

    fun preview(version: WebDavVersion) = perform(R.string.webdav_invalid_backup) {
        val connection = requireNotNull(state.value.preferences.connection)
        val prepared = withContext(Dispatchers.IO) {
            val payload = client.download(connection, version)
            documents.prepareWebDavRestore(payload.toString(Charsets.UTF_8))
        }
        preparedRestore = prepared
        mutableState.update { it.copy(preview = WebDavRestorePreview(version, prepared.logs.size)) }
    }

    fun cancelPreview() {
        if (state.value.busy) return
        preparedRestore = null
        mutableState.update { it.copy(preview = null, feedback = null) }
    }

    fun restore() = perform(R.string.webdav_restore_error) {
        val prepared = requireNotNull(preparedRestore)
        val added = withContext(Dispatchers.IO + NonCancellable) {
            val count = logs.mergeBackupLogs(prepared.logs)
            // The stores can be retried independently because log merging is idempotent.
            settings.applyBackupSettings(prepared.settings)
            MealReminderScheduler.schedule(app, settings.settings.first())
            count
        }
        preparedRestore = null
        mutableState.update { it.copy(preview = null) }
        showMessage(app.getString(R.string.webdav_restore_success, added))
    }

    private fun perform(fallback: Int, onError: (String) -> Unit = ::showMessage, action: suspend () -> Unit) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, feedback = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onError(errorMessage(error, fallback))
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun errorMessage(error: Exception, fallback: Int): String {
        if (error is WebDavException && error.problem == WebDavProblem.STATUS) {
            return when (error.status) {
                401, 403 -> app.getString(R.string.webdav_permission_error)
                404, 410 -> app.getString(R.string.webdav_not_found)
                else -> app.getString(R.string.webdav_http_error, error.status ?: 0)
            }
        }
        val resource = when (error) {
            is WebDavException -> when (error.problem) {
                WebDavProblem.ADDRESS -> R.string.webdav_address_error
                WebDavProblem.CREDENTIALS -> R.string.webdav_credentials_error
                WebDavProblem.DIRECTORY -> R.string.webdav_directory_error
                WebDavProblem.BACKUP_SIZE -> R.string.webdav_backup_size_error
            WebDavProblem.BACKUP_FORMAT -> R.string.webdav_invalid_backup
                WebDavProblem.STATUS -> fallback
            }
            is SSLException -> R.string.webdav_tls_error
            is IOException -> if (fallback == R.string.webdav_invalid_backup || fallback == R.string.webdav_backup_error) {
                R.string.webdav_network_error
            } else fallback
            else -> fallback
        }
        return app.getString(resource)
    }

    private fun showMessage(message: String) {
        mutableState.update { it.copy(feedback = message) }
    }
}
