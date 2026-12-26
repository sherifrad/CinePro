package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY isActive DESC, createdAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE isActive = 1 LIMIT 1")
    fun observeActiveProject(): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ProjectEntity?

    @Query("SELECT COUNT(*) FROM projects")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(project: ProjectEntity): Long

    @Query("UPDATE projects SET isActive = 0")
    suspend fun clearActiveFlags()

    @Query("UPDATE projects SET isActive = 1 WHERE id = :projectId")
    suspend fun setActive(projectId: Long)

    @Query("UPDATE projects SET driveFolderId = :folderId WHERE id = :projectId")
    suspend fun updateDriveFolderId(projectId: Long, folderId: String)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteById(projectId: Long)
}

@Dao
interface MediaTakeDao {
    @Query("SELECT * FROM media_takes ORDER BY capturedAt DESC")
    fun observeAll(): Flow<List<MediaTakeEntity>>

    @Query("SELECT * FROM media_takes WHERE projectId = :projectId ORDER BY capturedAt DESC")
    fun observeByProject(projectId: Long): Flow<List<MediaTakeEntity>>

    @Query("SELECT * FROM media_takes ORDER BY capturedAt DESC LIMIT 1")
    fun observeLatest(): Flow<MediaTakeEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(take: MediaTakeEntity): Long

    @Query("UPDATE media_takes SET isFavorite = :favorite WHERE id = :takeId")
    suspend fun setFavorite(takeId: Long, favorite: Boolean)

    @Query(
        "UPDATE media_takes SET resolution = :resolution, fps = :fps, hdrProfile = :hdrProfile, " +
            "audioSource = :audioSource, fileSizeBytes = :fileSizeBytes WHERE id = :takeId"
    )
    suspend fun updateProbeMetadata(
        takeId: Long,
        resolution: String,
        fps: Int,
        hdrProfile: String,
        audioSource: String,
        fileSizeBytes: Long
    )

    @Query("SELECT * FROM media_takes WHERE id = :takeId LIMIT 1")
    suspend fun getById(takeId: Long): MediaTakeEntity?

    @Query("DELETE FROM media_takes WHERE id = :takeId")
    suspend fun deleteById(takeId: Long)
}

@Dao
interface LutProfileDao {
    @Query("SELECT * FROM lut_profiles ORDER BY CASE WHEN sourceType = 'EXTRACTED_VIDEO' THEN 0 WHEN sourceType = 'IMPORTED_CUBE' THEN 1 ELSE 2 END, createdAt DESC")
    fun observeAll(): Flow<List<LutProfileEntity>>

    @Query("SELECT COUNT(*) FROM lut_profiles")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lut: LutProfileEntity): Long

    @Query("DELETE FROM lut_profiles WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TeleprompterScriptDao {
    @Query("SELECT * FROM teleprompter_scripts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<TeleprompterScriptEntity>>

    @Query("SELECT COUNT(*) FROM teleprompter_scripts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(script: TeleprompterScriptEntity): Long

    @Update
    suspend fun update(script: TeleprompterScriptEntity)

    @Query("DELETE FROM teleprompter_scripts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface BackupQueueDao {
    @Query("SELECT * FROM backup_queue ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<BackupQueueEntity>>

    @Query("SELECT * FROM backup_queue WHERE status IN ('QUEUED', 'WAITING_WIFI', 'FAILED') ORDER BY updatedAt ASC")
    suspend fun getPendingItems(): List<BackupQueueEntity>

    @Query("SELECT * FROM backup_queue WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BackupQueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: BackupQueueEntity): Long

    @Query("UPDATE backup_queue SET status = :status, progressPercent = :progress, driveFileId = :driveFileId, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: String,
        progress: Int,
        driveFileId: String? = null,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE backup_queue SET status = 'PAUSED', updatedAt = :updatedAt WHERE status IN ('QUEUED', 'WAITING_WIFI')")
    suspend fun pauseAllPending(updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE backup_queue SET status = 'QUEUED', errorMessage = NULL, updatedAt = :updatedAt WHERE status IN ('PAUSED', 'FAILED', 'WAITING_WIFI')")
    suspend fun resumeAllPending(updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM backup_queue WHERE mediaTakeId = :takeId")
    suspend fun deleteByTakeId(takeId: Long)
}
