package com.example.sync

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject

class DriveUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val database = StudioDatabase.getInstance(appContext)
    private val preferences = StudioPreferences(appContext)
    private val driveApi = DriveApiService.create()
    private val progressScope = CoroutineScope(Dispatchers.IO)

    override suspend fun doWork(): Result {
        val settings = preferences.settingsFlow.first()
        val token = settings.driveAccessToken
        if (token.isNullOrBlank()) {
            return Result.success()
        }

        val bearer = "Bearer $token"
        val pendingItems = database.backupQueueDao().getPendingItems()
        if (pendingItems.isEmpty()) return Result.success()

        val rootFolderId = settings.driveRootFolderId ?: ensureFolder(
            bearer = bearer,
            folderName = "CineReel Pro Backups",
            parentId = null
        )?.also { preferences.saveDriveRootFolderId(it) }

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
                val contentResolver = applicationContext.contentResolver
                val totalBytes = resolveContentSize(uri).coerceAtLeast(item.fileSizeBytes)
                val safeFileName = InputSanitizer.sanitizeFileStem(
                    item.fileName.substringBeforeLast("."),
                    "CineReel_Take"
                ) + "." + item.fileName.substringAfterLast(".", "bin").take(8)

                val metadataJson = JSONObject().apply {
                    put("name", safeFileName)
                    put("parents", JSONArray().put(projectFolderId))
                }.toString()

                val metadataBody = metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaType())
                val streamingBody = object : RequestBody() {
                    override fun contentType() = item.mimeType.toMediaTypeOrNull()
                        ?: "application/octet-stream".toMediaType()

                    override fun contentLength(): Long = if (totalBytes > 0L) totalBytes else -1L

                    override fun writeTo(sink: BufferedSink) {
                        val buffer = ByteArray(64 * 1024)
                        var uploaded = 0L
                        var lastReportedPct = 5

                        contentResolver.openInputStream(uri)?.use { input ->
                            while (true) {
                                if (isStopped) {
                                    throw CancellationException("Backup worker stopped")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                sink.write(buffer, 0, read)
                                uploaded += read
                                if (totalBytes > 0L) {
                                    val pct = ((uploaded * 92L) / totalBytes + 5L).toInt().coerceIn(5, 97)
                                    if (pct - lastReportedPct >= 8) {
                                        lastReportedPct = pct
                                        progressScope.launch {
                                            database.backupQueueDao().updateStatus(
                                                id = item.id,
                                                status = "UPLOADING",
                                                progress = pct
                                            )
                                        }
                                    }
                                }
                            }
                        } ?: throw IllegalStateException("Local footage file is no longer accessible.")
                    }
                }

                val mediaPart = MultipartBody.Part.createFormData(
                    "file",
                    safeFileName,
                    streamingBody
                )

                val response = driveApi.uploadFileMultipart(
                    bearerToken = bearer,
                    metadata = metadataBody,
                    media = mediaPart
                )

                if (response.isSuccessful) {
                    database.backupQueueDao().updateStatus(
                        id = item.id,
                        status = "SYNCED",
                        progress = 100,
                        driveFileId = response.body()?.id
                    )
                } else {
                    val code = response.code()
                    val msg = when {
                        code == 401 -> "Google Drive session expired. Tap Authorize to reconnect."
                        code == 403 -> "Google Drive permission denied or quota exceeded."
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
    }

    private fun resolveContentSize(uri: android.net.Uri): Long {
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
