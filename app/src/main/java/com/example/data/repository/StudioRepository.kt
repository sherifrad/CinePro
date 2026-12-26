package com.example.data.repository

import android.content.Context
import androidx.core.net.toUri
import com.example.data.local.BackupQueueEntity
import com.example.data.local.LutProfileEntity
import com.example.data.local.MediaTakeEntity
import com.example.data.local.ProjectEntity
import com.example.data.local.StudioDatabase
import com.example.data.local.StudioPreferences
import com.example.data.local.StudioSettings
import com.example.data.local.TeleprompterScriptEntity
import com.example.sync.DriveUploadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.File

class StudioRepository(
    private val context: Context,
    private val database: StudioDatabase,
    val preferences: StudioPreferences
) {
    val projects: Flow<List<ProjectEntity>> = database.projectDao().observeAll()
    val activeProject: Flow<ProjectEntity?> = database.projectDao().observeActiveProject()
    val allTakes: Flow<List<MediaTakeEntity>> = database.mediaTakeDao().observeAll()
    val latestTake: Flow<MediaTakeEntity?> = database.mediaTakeDao().observeLatest()
    val lutProfiles: Flow<List<LutProfileEntity>> = database.lutProfileDao().observeAll()
    val scripts: Flow<List<TeleprompterScriptEntity>> = database.teleprompterScriptDao().observeAll()
    val backupQueue: Flow<List<BackupQueueEntity>> = database.backupQueueDao().observeAll()
    val settings: Flow<StudioSettings> = preferences.settingsFlow

    suspend fun ensureSeeded() {
        if (database.projectDao().count() == 0) {
            database.projectDao().insert(
                ProjectEntity(
                    name = "Reel Production 01",
                    description = "Primary 9:16 HDR reel & RAW still captures",
                    aspectPresetId = "reels_4k60_hdr",
                    isActive = true
                )
            )
            database.projectDao().insert(
                ProjectEntity(
                    name = "B-Roll & Street Cinema",
                    description = "Handheld 4K60 & Golden Hour LUT sequences",
                    aspectPresetId = "cinema_log_24",
                    isActive = false
                )
            )
        }

        if (database.lutProfileDao().count() == 0) {
            defaultBuiltInLuts().forEach { database.lutProfileDao().insert(it) }
        }

        if (database.teleprompterScriptDao().count() == 0) {
            database.teleprompterScriptDao().insert(
                TeleprompterScriptEntity(
                    title = "60s Viral Hook Template",
                    bodyText = "Stop scrolling, here is how I shoot cinema-grade vertical reels right on my phone.\n\n" +
                        "First, lock your shutter to double your frame rate for natural motion blur. Next, enable Focus Peaking so your subject stays tack-sharp even at wide apertures.\n\n" +
                        "Finally, apply a custom extracted 3D LUT so your color grade is consistent from clip one to export. Follow for part two!",
                    wpmSpeed = 140,
                    fontSizeSp = 20f,
                    opacity = 0.72f,
                    autoStartOnRecord = true
                )
            )
            database.teleprompterScriptDao().insert(
                TeleprompterScriptEntity(
                    title = "Product Showcase Pitch",
                    bodyText = "Welcome back to the studio. Today we are putting this gear through a real-world golden hour test.\n\n" +
                        "Notice the highlight roll-off in 10-bit HLG HDR and the clean audio separation from our external USB-C mic.\n\n" +
                        "Drop a comment below with which look you prefer!",
                    wpmSpeed = 130,
                    fontSizeSp = 19f,
                    opacity = 0.70f,
                    autoStartOnRecord = true
                )
            )
        }
    }

    suspend fun createProject(name: String, description: String, presetId: String): Long {
        val cleanName = com.example.security.InputSanitizer.sanitizeFolderName(name, "Untitled Project")
        database.projectDao().clearActiveFlags()
        return database.projectDao().insert(
            ProjectEntity(
                name = cleanName,
                description = description.trim().take(160),
                aspectPresetId = presetId,
                isActive = true
            )
        )
    }

    suspend fun setActiveProject(projectId: Long) {
        database.projectDao().clearActiveFlags()
        database.projectDao().setActive(projectId)
    }

    suspend fun deleteProject(projectId: Long) {
        database.projectDao().deleteById(projectId)
    }

    suspend fun recordCapturedTake(take: MediaTakeEntity): Long {
        val takeId = database.mediaTakeDao().insert(take)
        if (take.status != "OK" || take.mediaStoreUri.isBlank()) {
            return takeId
        }
        val currentSettings = preferences.settingsFlow.first()
        if (currentSettings.autoBackupEnabled) {
            val projectName = database.projectDao().getById(take.projectId)?.name ?: "Reel Production 01"
            val initialStatus = if (currentSettings.wifiOnlyBackup) "WAITING_WIFI" else "QUEUED"
            database.backupQueueDao().insert(
                BackupQueueEntity(
                    mediaTakeId = takeId,
                    projectId = take.projectId,
                    projectName = projectName,
                    mediaUri = take.mediaStoreUri,
                    fileName = take.fileName,
                    mimeType = take.mimeType,
                    fileSizeBytes = take.fileSizeBytes,
                    status = initialStatus
                )
            )
            // Also enqueue companion RAW DNG if captured alongside JPEG
            if (!take.rawDngUri.isNullOrBlank()) {
                val dngName = take.fileName.substringBeforeLast(".") + ".dng"
                database.backupQueueDao().insert(
                    BackupQueueEntity(
                        mediaTakeId = takeId,
                        projectId = take.projectId,
                        projectName = projectName,
                        mediaUri = take.rawDngUri,
                        fileName = dngName,
                        mimeType = "image/x-adobe-dng",
                        fileSizeBytes = take.fileSizeBytes,
                        status = initialStatus
                    )
                )
            }
            if (currentSettings.isDriveConnected) {
                DriveUploadWorker.schedule(context, wifiOnly = currentSettings.wifiOnlyBackup)
            }
        }
        return takeId
    }

    suspend fun enqueueTakeForBackup(take: MediaTakeEntity) {
        val currentSettings = preferences.settingsFlow.first()
        val projectName = database.projectDao().getById(take.projectId)?.name ?: "Reel Production 01"
        database.backupQueueDao().insert(
            BackupQueueEntity(
                mediaTakeId = take.id,
                projectId = take.projectId,
                projectName = projectName,
                mediaUri = take.mediaStoreUri,
                fileName = take.fileName,
                mimeType = take.mimeType,
                fileSizeBytes = take.fileSizeBytes,
                status = "QUEUED"
            )
        )
        if (currentSettings.isDriveConnected) {
            DriveUploadWorker.schedule(context, wifiOnly = currentSettings.wifiOnlyBackup, immediateOverride = true)
        }
    }

    suspend fun updateTakeProbeMetadata(take: MediaTakeEntity) {
        database.mediaTakeDao().updateProbeMetadata(
            takeId = take.id,
            resolution = take.resolution,
            fps = take.fps,
            hdrProfile = take.hdrProfile,
            audioSource = take.audioSource,
            fileSizeBytes = take.fileSizeBytes
        )
    }

    suspend fun toggleTakeFavorite(takeId: Long, favorite: Boolean) {
        database.mediaTakeDao().setFavorite(takeId, favorite)
    }

    suspend fun deleteTake(takeId: Long) {
        val existing = database.mediaTakeDao().getById(takeId)
        if (existing != null) {
            deleteBackingMedia(existing.mediaStoreUri)
            existing.rawDngUri?.let { deleteBackingMedia(it) }
        }
        database.backupQueueDao().deleteByTakeId(takeId)
        database.mediaTakeDao().deleteById(takeId)
    }

    private fun deleteBackingMedia(uriString: String) {
        if (uriString.isBlank()) return
        runCatching {
            val uri = uriString.toUri()
            if (uri.scheme == "file") {
                val path = uri.path ?: return
                val target = File(path)
                val allowedRoots = listOfNotNull(
                    context.getExternalFilesDir(null),
                    context.filesDir
                )
                if (allowedRoots.any { root -> com.example.security.InputSanitizer.isFileConfinedInDir(target, root) }) {
                    target.delete()
                }
            } else if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }

    suspend fun saveLut(lut: LutProfileEntity): Long = database.lutProfileDao().insert(lut)

    suspend fun deleteLut(lutId: Long) = database.lutProfileDao().deleteById(lutId)

    suspend fun saveScript(script: TeleprompterScriptEntity): Long =
        database.teleprompterScriptDao().insert(script)

    suspend fun deleteScript(scriptId: Long) =
        database.teleprompterScriptDao().deleteById(scriptId)

    suspend fun pauseBackupQueue() {
        database.backupQueueDao().pauseAllPending()
    }

    suspend fun resumeAndSyncNow(immediateOverride: Boolean = true) {
        database.backupQueueDao().resumeAllPending()
        val currentSettings = preferences.settingsFlow.first()
        if (currentSettings.isDriveConnected) {
            DriveUploadWorker.schedule(
                context = context,
                wifiOnly = currentSettings.wifiOnlyBackup,
                immediateOverride = immediateOverride
            )
        }
    }

    suspend fun retryBackupItem(itemId: Long) {
        database.backupQueueDao().updateStatus(
            id = itemId,
            status = "QUEUED",
            progress = 0,
            errorMessage = null
        )
        val currentSettings = preferences.settingsFlow.first()
        if (currentSettings.isDriveConnected) {
            DriveUploadWorker.schedule(
                context = context,
                wifiOnly = currentSettings.wifiOnlyBackup,
                immediateOverride = true
            )
        }
    }

    private fun defaultBuiltInLuts(): List<LutProfileEntity> = listOf(
        LutProfileEntity(
            name = "Rec.709 Natural",
            sourceType = "BUILTIN",
            colorMatrixCsv = "1,0,0,0,0, 0,1,0,0,0, 0,0,1,0,0, 0,0,0,1,0",
            paletteHexCsv = "#161920,#3D4554,#7B8698,#C4CBD6,#F2F5FA",
            curvePointsCsv = "0.0,0.14,0.29,0.44,0.58,0.73,0.87,1.0",
            defaultIntensity = 1.0f,
            description = "Clean optical reference with accurate skin tones"
        ),
        LutProfileEntity(
            name = "Teal & Orange Cinema",
            sourceType = "BUILTIN",
            colorMatrixCsv = "1.14,-0.04,-0.02,0,6, -0.02,1.02,0.03,0,-2, -0.06,0.05,1.12,0,8, 0,0,0,1,0",
            paletteHexCsv = "#0B2630,#1B5464,#4E7A82,#D98C4A,#F7C582",
            curvePointsCsv = "0.02,0.12,0.26,0.45,0.64,0.80,0.92,0.99",
            defaultIntensity = 0.85f,
            description = "Blockbuster warm skin highlights with cool cyan shadows"
        ),
        LutProfileEntity(
            name = "Kodak 2383 Print",
            sourceType = "BUILTIN",
            colorMatrixCsv = "1.18,0.02,-0.06,0,-8, 0.01,1.08,-0.02,0,-4, -0.05,0.03,1.05,0,-6, 0,0,0,1,0",
            paletteHexCsv = "#14110F,#3B2F27,#7A624D,#C79E6B,#F4DFBA",
            curvePointsCsv = "0.0,0.10,0.24,0.47,0.68,0.84,0.95,1.0",
            defaultIntensity = 0.80f,
            description = "Classic 35mm film print contrast with golden highlight roll-off"
        ),
        LutProfileEntity(
            name = "Golden Hour HDR",
            sourceType = "BUILTIN",
            colorMatrixCsv = "1.16,0.05,-0.04,0,10, 0.02,1.04,-0.03,0,4, -0.04,-0.02,0.88,0,-6, 0,0,0,1,0",
            paletteHexCsv = "#1F1410,#593221,#A85D32,#E59E49,#FFE09E",
            curvePointsCsv = "0.03,0.17,0.34,0.52,0.69,0.83,0.94,1.0",
            defaultIntensity = 0.78f,
            description = "Sun-drenched amber warmth tailored for lifestyle reels"
        ),
        LutProfileEntity(
            name = "Moody Matte Noir",
            sourceType = "BUILTIN",
            colorMatrixCsv = "0.94,0.02,0.02,0,12, 0.01,0.94,0.03,0,12, 0.02,0.04,0.98,0,16, 0,0,0,1,0",
            paletteHexCsv = "#1C1F26,#333845,#586073,#949EB2,#D8DFEA",
            curvePointsCsv = "0.08,0.19,0.32,0.47,0.61,0.75,0.87,0.95",
            defaultIntensity = 0.85f,
            description = "Lifted matte shadows and restrained saturation for editorial shorts"
        )
    )
}
