package com.click.lightmemo.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.click.lightmemo.network.WebDavBackupClient
import com.click.lightmemo.network.WebDavConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

internal class WebDavBackupRepository(
    private val configStore: WebDavConfigStore,
    private val documents: BackupDocuments,
    private val client: WebDavBackupClient,
) {
    private val uploadMutex = Mutex()
    private val latestUploadState = MutableStateFlow<WebDavUpload?>(null)
    val latestUpload = latestUploadState.asStateFlow()

    suspend fun backupOnOpen(context: Context) {
        try {
            val due = withContext(Dispatchers.IO) {
                configStore.read().isDailyBackupDue(Instant.now(), ZoneId.systemDefault())
            }
            if (!due) return
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
            callbackFlow {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        trySend(Unit)
                    }
                }
                connectivity.registerDefaultNetworkCallback(callback)
                awaitClose { connectivity.unregisterNetworkCallback(callback) }
            }.first()
            delay(2_000)
            upload(automatic = true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("WebDavBackup", "Automatic backup did not complete (${error.javaClass.simpleName})")
        }
    }

    suspend fun upload(automatic: Boolean): WebDavUploadResult? = uploadMutex.withLock {
        withContext(Dispatchers.IO) {
            val preferences = configStore.read()
            val connection = preferences.connection ?: return@withContext null
            val now = Instant.now()
            if (automatic && !preferences.isDailyBackupDue(now, ZoneId.systemDefault())) {
                return@withContext null
            }

            val payload = documents.create(includeApiConfiguration = false, createdAt = now)
                .toString().toByteArray(Charsets.UTF_8)
            coroutineContext.ensureActive()
            var timeSaved = false
            val uploaded = client.upload(connection, now, payload) { published ->
                timeSaved = runCatching {
                    configStore.recordBackup(connection, published.createdAt, uploadedAt = Instant.now())
                }.isSuccess
                latestUploadState.value = WebDavUpload(connection, published.createdAt)
            }
            val pruned = try {
                client.prune(connection, uploaded)
                true
            } catch (_: IOException) {
                false
            }
            WebDavUploadResult(timeSaved, pruned)
        }
    }
}

internal data class WebDavUpload(val connection: WebDavConfig, val createdAt: Instant)
internal data class WebDavUploadResult(val timeSaved: Boolean, val pruned: Boolean)
