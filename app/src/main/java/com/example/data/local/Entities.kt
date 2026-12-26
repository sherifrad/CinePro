package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val aspectPresetId: String = "reels_4k60_hdr",
    val driveFolderId: String? = null,
    val isActive: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "media_takes")
data class MediaTakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val mediaStoreUri: String,
    val rawDngUri: String? = null,
    val fileName: String,
    val mediaType: String, // PHOTO, RAW_PHOTO, VIDEO
    val mimeType: String,
    val durationMs: Long = 0L,
    val resolution: String,
    val fps: Int = 0,
    val hdrProfile: String = "SDR",
    val iso: Int = 0,
    val shutterDisplay: String = "AUTO",
    val lensLabel: String = "1.0×",
    val lutName: String = "Natural",
    val audioSource: String = "Internal Mic",
    val isFavorite: Boolean = false,
    val fileSizeBytes: Long = 0L,
    val capturedAt: Long = System.currentTimeMillis(),
    val status: String = "OK", // OK, FAILED
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val requestedResolution: String = "",
    val requestedFps: Int = 0,
    val requestedHdr: String = ""
)

@Entity(tableName = "lut_profiles")
data class LutProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sourceType: String, // BUILTIN, IMPORTED_CUBE, EXTRACTED_VIDEO
    val cubeFilePath: String? = null,
    val colorMatrixCsv: String, // 20 floats serialized as CSV for live GPU preview
    val paletteHexCsv: String, // 5 hex strings: shadow, low-mid, mid, high-mid, highlight
    val curvePointsCsv: String, // 8 luma curve floats 0..1
    val defaultIntensity: Float = 0.85f,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "teleprompter_scripts")
data class TeleprompterScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val bodyText: String,
    val wpmSpeed: Int = 135,
    val fontSizeSp: Float = 20f,
    val opacity: Float = 0.72f,
    val isMirrored: Boolean = false,
    val autoStartOnRecord: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "backup_queue")
data class BackupQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaTakeId: Long,
    val projectId: Long,
    val projectName: String,
    val mediaUri: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long = 0L,
    val status: String = "WAITING_WIFI", // WAITING_WIFI, QUEUED, UPLOADING, SYNCED, FAILED, PAUSED
    val progressPercent: Int = 0,
    val driveFileId: String? = null,
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
