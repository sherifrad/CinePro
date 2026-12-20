package com.example.sync

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.StudioDatabase
import com.example.data.local.StudioPreferences
import com.example.security.InputSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

class DriveUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val database = StudioDatabase.getInstance(appContext)
    private val preferences = StudioPreferences(appContext)
    private val driveApi = DriveApiService.create()
    private val driveAuthManager = DriveAuthManager(appContext)

    override suspend fun doWork(): Result {
        val settings = preferences.settingsFlow.first()
        var token = settings.driveAccessToken
        if (token.isNullOrBlank()) {
            return Result.success()
        }

        val pendingItems = database.backupQueueDao().getPendingItems()
        if (pendingItems.isEmpty()) return Result.success()

        // Scoped progress reporter cleanly cancelled when doWork finishes
        val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var bearer = "Bearer $token"

            suspend fun trySilentTokenRefresh(): Boolean {
                val outcome = driveAuthManager.requestDriveAuthorization()
                return if (outcome is DriveAuthOutcome.Authorized) {
                    token = outcome.accessToken
                    bearer = "Bearer ${outcome.accessToken}"
                    preferences.saveDriveAuth(outcome.accountEmail, outcome.accessToken)
                    true
                } else {
                    false
                }
            }

            var rootFolderId = settings.driveRootFolderId ?: ensureFolder(
                bearer = bearer,
                folderName = "CineReel Pro Backups",
                parentId = null
            )?.also { preferences.saveDriveRootFolderId(it) }

            if (rootFolderId == null && trySilentTokenRefresh()) {
                rootFolderId = ensureFolder(
                    bearer = bearer,
                    folderName = "CineReel Pro Backups",
                    parentId = null
                )?.also { preferences.saveDriveRootFolderId(it) }
            }

            if (rootFolderId == null) {
                pendingItems.forEach { item ->
                    database.backupQueueDao().updateStatus(
                        id = item.id,
                        status = "FAILED",
                        progress = 0,
                        errorMessage = "Could not access Google Drive folder. Tap Authorize to reconnect."
                    )
                }
                return Result.retry()
            }

            var hadRetryableFailure = false
            for (item in pendingItems) {
                if (isStopped) return Result.retry()
                try {
                    database.backupQueueDao().updateStatus(
                        id = item.id,
                        status = "UPLOADING",
                        progress = 5
                    )

                    val safeProjectName = InputSanitizer.sanitizeFolderName(item.projectName, "Reel_Project")
                    val project = database.projectDao().getById(item.projectId)
                    val projectFolderId = project?.driveFolderId ?: ensureFolder(
                        bearer = bearer,
                        folderName = safeProjectName,
                        parentId = rootFolderId
                    )?.also { folderId ->
                        database.projectDao().updateDriveFolderId(item.projectId, folderId)
                    }

                    if (projectFolderId == null) {
                        database.backupQueueDao().updateStatus(
                            id = item.id,
                            status = "FAILED",
                            progress = 0,
                            errorMessage = "Unable to create project folder on Google Drive."
                        )
                        hadRetryableFailure = true
                        continue
                    }

                    val uri = item.mediaUri.toUri()
                    val totalBytes = resolveContentSize(uri).coerceAtLeast(item.fileSizeBytes)
                    val safeFileName = InputSanitizer.sanitizeFileStem(
                        item.fileName.substringBeforeLast("."),
                        "CineReel_Take"
                    ) + "." + item.fileName.substringAfterLast(".", "bin").take(8)

                    val metadataJson = JSONObject().apply {
                        put("name", safeFileName)
                        put("parents", JSONArray().put(projectFolderId))
                    }.toString()

                    fun buildRequestBody(): RequestBody = MultipartRelatedRequestBody(
                        metadataJson = metadataJson,
                        mediaMimeType = item.mimeType.ifBlank { "application/octet-stream" },
                        mediaContentLength = totalBytes,
                        openMediaStream = { openMediaInputStream(uri) },
                        isCancelled = { isStopped },
                        onProgress = { pct ->
                            progressScope.launch {
                                database.backupQueueDao().updateStatus(
                                    id = item.id,
                                    status = "UPLOADING",
                                    progress = pct
                                )
                            }
                        }
                    )

                    var response = driveApi.uploadFileMultipartRelated(
                        bearerToken = bearer,
                        multipartRelatedBody = buildRequestBody()
                    )

                    // Transparent silent OAuth refresh if token expired (~60 min lifetime)
                    if (response.code() == 401 && trySilentTokenRefresh()) {
                        response = driveApi.uploadFileMultipartRelated(
                            bearerToken = bearer,
                            multipartRelatedBody = buildRequestBody()
                        )
                    }

                    if (response.isSuccessful) {
                        database.backupQueueDao().updateStatus(
                            id = item.id,
                            status = "SYNCED",
                            progress = 100,
                            driveFileId = response.body()?.id
                        )
                    } else {
                        val code = response.code()
                        val msg = when (code) {
                            401 -> "Google Drive session expired. Tap Authorize to reconnect."
                            403 -> "Google Drive permission denied or quota exceeded."
                            else -> "Upload failed (HTTP $code). Tap Retry."
                        }
                        database.backupQueueDao().updateStatus(
                            id = item.id,
                            status = "FAILED",
                            progress = 0,
                            errorMessage = msg
                        )
                        if (code >= 500) hadRetryableFailure = true
                    }
                } catch (_: CancellationException) {
                    database.backupQueueDao().updateStatus(
                        id = item.id,
                        status = "WAITING_WIFI",
                        progress = 0,
                        errorMessage = null
                    )
                    return Result.retry()
                } catch (_: Exception) {
                    database.backupQueueDao().updateStatus(
                        id = item.id,
                        status = "FAILED",
                        progress = 0,
                        errorMessage = "Upload interrupted. Will retry on next sync."
                    )
                    hadRetryableFailure = true
                }
            }

            return if (hadRetryableFailure) Result.retry() else Result.success()
        } finally {
            progressScope.cancel()
        }
    }

    private fun openMediaInputStream(uri: Uri): InputStream {
        return if (uri.scheme == "file") {
            val file = uri.path?.let { File(it) }
                ?: throw IllegalStateException("Local footage file is no longer accessible.")
            file.inputStream()
        } else {
            applicationContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Local footage file is no longer accessible.")
        }
    }

    private fun resolveContentSize(uri: Uri): Long {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() } ?: 0L
        }
        return runCatching {
            applicationContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private suspend fun ensureFolder(
        bearer: String,
        folderName: String,
        parentId: String?
    ): String? {
        val escapedName = InputSanitizer.escapeDriveQueryLiteral(folderName)
        val escapedParent = parentId?.let { InputSanitizer.escapeDriveQueryLiteral(it) }
        val parentClause = if (escapedParent != null) " and '$escapedParent' in parents" else ""
        val query = "mimeType='application/vnd.google-apps.folder' and name='$escapedName' and trashed=false$parentClause"

        val searchResp = driveApi.searchFiles(bearerToken = bearer, query = query)
        if (searchResp.code() == 401) return null
        val existingId = searchResp.body()?.files?.firstOrNull()?.id
        if (!existingId.isNullOrBlank()) return existingId

        val createResp = driveApi.createFolder(
            bearerToken = bearer,
            metadata = DriveFileMetadataRequest(
                name = InputSanitizer.sanitizeFolderName(folderName, "CineReel_Backups"),
                mimeType = "application/vnd.google-apps.folder",
                parents = parentId?.let { listOf(it) }
            )
        )
        return createResp.body()?.id
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "cinereel_drive_backup_queue"

        fun schedule(context: Context, wifiOnly: Boolean, immediateOverride: Boolean = false) {
            val networkType = if (wifiOnly && !immediateOverride) {
                NetworkType.UNMETERED
            } else {
                NetworkType.CONNECTED
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .build()

            val request = OneTimeWorkRequestBuilder<DriveUploadWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}

/**
 * Streaming RFC-2387 `multipart/related` RequestBody compliant with Google Drive API v3
 * (`upload/drive/v3/files?uploadType=multipart`). Computes exact contentLength when file size
 * is known and streams media in 64 KB chunks with cooperative cancellation.
 */
internal class MultipartRelatedRequestBody(
    metadataJson: String,
    mediaMimeType: String,
    private val mediaContentLength: Long,
    private val openMediaStream: () -> InputStream,
    private val isCancelled: () -> Boolean,
    private val onProgress: (Int) -> Unit,
    boundary: String = "cinereel_${UUID.randomUUID().toString().replace("-", "")}"
) : RequestBody() {

    private val mediaType: MediaType = "multipart/related; boundary=$boundary".toMediaType()
    private val headerBytes: ByteArray = buildString {
        append("--").append(boundary).append("\r\n")
        append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
        append(metadataJson).append("\r\n")
        append("--").append(boundary).append("\r\n")
        append("Content-Type: ").append(mediaMimeType).append("\r\n\r\n")
    }.toByteArray(Charsets.UTF_8)

    private val footerBytes: ByteArray = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

    override fun contentType(): MediaType = mediaType

    override fun contentLength(): Long {
        return if (mediaContentLength > 0L) {
            headerBytes.size.toLong() + mediaContentLength + footerBytes.size.toLong()
        } else {
            -1L
        }
    }

    override fun writeTo(sink: BufferedSink) {
        sink.write(headerBytes)
        val buffer = ByteArray(64 * 1024)
        var uploaded = 0L
        var lastReportedPct = 5

        openMediaStream().use { input ->
            while (true) {
                if (isCancelled()) {
                    throw CancellationException("Backup worker stopped")
                }
                val read = input.read(buffer)
                if (read == -1) break
                sink.write(buffer, 0, read)
                uploaded += read
                if (mediaContentLength > 0L) {
                    val pct = ((uploaded * 92L) / mediaContentLength + 5L).toInt().coerceIn(5, 97)
                    if (pct - lastReportedPct >= 8) {
                        lastReportedPct = pct
                        onProgress(pct)
                    }
                }
            }
        }
        sink.write(footerBytes)
    }
}
