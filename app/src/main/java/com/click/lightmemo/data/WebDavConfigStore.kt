package com.click.lightmemo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.click.lightmemo.network.WebDavConfig
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class WebDavPreferences(
    val connection: WebDavConfig? = null,
    val dailyBackupEnabled: Boolean = false,
    val lastBackupAt: Instant? = null,
    val lastUploadAt: Instant? = null,
) {
    fun isDailyBackupDue(now: Instant, zone: ZoneId): Boolean =
        dailyBackupEnabled && connection != null &&
            lastUploadAt?.atZone(zone)?.toLocalDate() != now.atZone(zone).toLocalDate()
}

internal class WebDavConfigStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "webdav-connection.enc"))

    fun read(): WebDavPreferences = synchronized(lock) { readPreferences() }

    fun update(transform: (WebDavPreferences) -> WebDavPreferences): WebDavPreferences = synchronized(lock) {
        val current = readPreferences()
        val next = transform(current)
        if (next != current) write(next)
        next
    }

    fun saveConnection(connection: WebDavConfig): WebDavPreferences = synchronized(lock) {
        // Saving a new connection also lets the user recover an unreadable local configuration.
        val current = runCatching { readPreferences() }.getOrDefault(WebDavPreferences())
        val sameFolder = connection.sameFolderAs(current.connection)
        current.copy(
            connection = connection,
            lastBackupAt = current.lastBackupAt.takeIf { sameFolder },
            lastUploadAt = current.lastUploadAt.takeIf { sameFolder },
        ).also(::write)
    }

    fun recordBackup(
        connection: WebDavConfig,
        createdAt: Instant,
        uploadedAt: Instant? = null,
    ): WebDavPreferences = update { current ->
        if (!connection.sameFolderAs(current.connection)) return@update current
        current.copy(
            lastBackupAt = maxOf(createdAt, current.lastBackupAt ?: createdAt),
            lastUploadAt = uploadedAt ?: current.lastUploadAt,
        )
    }

    private fun readPreferences(): WebDavPreferences {
        val bytes = try {
            file.readFully()
        } catch (_: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw IllegalStateException("Cannot read WebDAV configuration")
            return WebDavPreferences()
        }
        require(bytes.size > IV_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(findKey()), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        val json = JSONObject(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).toString(Charsets.UTF_8))
        val connection = if (json.has("directory")) {
            WebDavConfig.create(json.getString("directory"), json.getString("username"), json.getString("password"))
        } else null
        return WebDavPreferences(
            connection = connection,
            // The previous manual-backup switch did not grant permission for automatic uploads.
            dailyBackupEnabled = json.optBoolean("dailyBackupEnabled"),
            lastBackupAt = json.optLong("lastBackupAt").takeIf { it > 0L }?.let(Instant::ofEpochMilli),
            lastUploadAt = json.optLong("lastUploadAt").takeIf { it > 0L }?.let(Instant::ofEpochMilli),
        )
    }

    private fun write(preferences: WebDavPreferences) {
        val json = JSONObject().put("dailyBackupEnabled", preferences.dailyBackupEnabled)
        preferences.connection?.let { config ->
            json.put("directory", config.directory.toString())
                .put("username", config.username)
                .put("password", config.password)
        }
        preferences.lastBackupAt?.let { json.put("lastBackupAt", it.toEpochMilli()) }
        preferences.lastUploadAt?.let { json.put("lastUploadAt", it.toEpochMilli()) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, findKey() ?: createKey())
        check(cipher.iv.size == IV_SIZE)
        val bytes = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun findKey(): SecretKey? =
        KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(KEY_ALIAS, null) as? SecretKey

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }
        .generateKey()

    companion object {
        private val lock = Any()
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lightmemo-webdav-configuration"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
    }
}
