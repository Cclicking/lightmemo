package com.click.lightmemo.data

import androidx.datastore.preferences.core.Preferences
import com.click.lightmemo.domain.FoodLog
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant

internal const val WEBDAV_BACKUP_FORMAT = "food-calorie-webdav-backup"

internal class BackupDocuments(
    private val logs: FoodLogRepository,
    private val settings: SettingsRepository,
) {
    suspend fun create(includeApiConfiguration: Boolean, createdAt: Instant = Instant.now()): JSONObject {
        val exportedLogs = JSONObject(logs.exportJson())
        val exportedSettings = settings.exportBackupJson(includeApiConfiguration)
        return JSONObject().apply {
            put("format", if (includeApiConfiguration) "food-calorie-backup" else WEBDAV_BACKUP_FORMAT)
            put("version", 1)
            put("exportedAtMillis", createdAt.toEpochMilli())
            put("logs", exportedLogs.getJSONArray("logs"))
            put("foodPresets", exportedSettings.getJSONArray("foodPresets"))
            put("settings", exportedSettings.getJSONObject("settings"))
        }
    }

    fun prepareWebDavRestore(raw: String): PreparedWebDavRestore {
        val input = JSONTokener(raw)
        val root = input.nextValue() as? JSONObject ?: error("Expected a backup object")
        require(input.nextClean() == '\u0000')
        val version = root.get("version")
        require(root.getString("format") == WEBDAV_BACKUP_FORMAT && (version == 1 || version == 1L))
        require(root.get("exportedAtMillis") is Number)
        val logRecords = logs.parseBackupLogs(root.getJSONArray("logs"))
        val preferences = settings.prepareBackupSettings(
            root.getJSONObject("settings"),
            root.getJSONArray("foodPresets"),
            includeApiConfiguration = false,
        )
        return PreparedWebDavRestore(logRecords, preferences)
    }
}

internal class PreparedWebDavRestore(val logs: List<FoodLog>, val settings: Preferences)
