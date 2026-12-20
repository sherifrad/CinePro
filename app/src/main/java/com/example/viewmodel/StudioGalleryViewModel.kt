package com.example.viewmodel

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.BackupQueueEntity
import com.example.data.local.MediaTakeEntity
import com.example.data.local.ProjectEntity
import com.example.data.local.StudioSettings
import com.example.data.repository.StudioRepository
import com.example.sync.DriveAuthManager
import com.example.sync.DriveAuthOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GalleryFilter(val label: String) {
    ALL("All Takes"),
    VIDEO("Reels"),
    RAW("RAW DNG"),
    FAVORITES("Starred")
}

data class StudioGalleryUiState(
    val selectedProjectId: Long? = null,
    val activeFilter: GalleryFilter = GalleryFilter.ALL,
    val selectedTakeForInspection: MediaTakeEntity? = null,
    val showCreateProjectDialog: Boolean = false,
    val showDriveQueueSheet: Boolean = false,
    val pendingOAuthResolution: PendingIntent? = null,
    val statusBanner: String? = null
)

class StudioGalleryViewModel(
    private val repository: StudioRepository,
    private val driveAuthManager: DriveAuthManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudioGalleryUiState())
    val uiState: StateFlow<StudioGalleryUiState> = _uiState.asStateFlow()

    val projects: StateFlow<List<ProjectEntity>> = repository.projects.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val allTakes: StateFlow<List<MediaTakeEntity>> = repository.allTakes.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val backupQueue: StateFlow<List<BackupQueueEntity>> = repository.backupQueue.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    val settings: StateFlow<StudioSettings> = repository.settings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), StudioSettings()
    )

    fun selectProject(projectId: Long?) {
        _uiState.update { it.copy(selectedProjectId = projectId) }
        if (projectId != null) {
            viewModelScope.launch { repository.setActiveProject(projectId) }
        }
    }

    fun setFilter(filter: GalleryFilter) {
        _uiState.update { it.copy(activeFilter = filter) }
    }

    fun inspectTake(take: MediaTakeEntity?) {
        _uiState.update { it.copy(selectedTakeForInspection = take) }
    }

    fun setShowCreateProjectDialog(show: Boolean) {
        _uiState.update { it.copy(showCreateProjectDialog = show) }
    }

    fun setShowDriveQueueSheet(show: Boolean) {
        _uiState.update { it.copy(showDriveQueueSheet = show) }
    }

    fun createProject(name: String, description: String, presetId: String) {
        viewModelScope.launch {
            val id = repository.createProject(name, description, presetId)
            _uiState.update {
                it.copy(
                    selectedProjectId = id,
                    showCreateProjectDialog = false,
                    statusBanner = "Active project switched to $name"
                )
            }
        }
    }

    fun toggleFavorite(take: MediaTakeEntity) {
        viewModelScope.launch {
            val updated = !take.isFavorite
            repository.toggleTakeFavorite(take.id, updated)
            _uiState.update { state ->
                if (state.selectedTakeForInspection?.id == take.id) {
                    state.copy(selectedTakeForInspection = take.copy(isFavorite = updated))
                } else state
            }
        }
    }

    fun deleteTake(take: MediaTakeEntity) {
        viewModelScope.launch {
            repository.deleteTake(take.id)
            _uiState.update { it.copy(selectedTakeForInspection = null, statusBanner = "Removed ${take.fileName}") }
        }
    }

    fun enqueueManualBackup(take: MediaTakeEntity) {
        viewModelScope.launch {
            repository.enqueueTakeForBackup(take)
            _uiState.update { it.copy(statusBanner = "Queued ${take.fileName} for Google Drive upload") }
        }
    }

    // Google Drive OAuth & Wi-Fi Queue Controls
    fun startDriveAuthorization() {
        viewModelScope.launch {
            when (val outcome = driveAuthManager.requestDriveAuthorization()) {
                is DriveAuthOutcome.Authorized -> {
                    repository.preferences.saveDriveAuth(outcome.accountEmail, outcome.accessToken)
                    repository.resumeAndSyncNow(immediateOverride = !settings.value.wifiOnlyBackup)
                    _uiState.update { it.copy(statusBanner = "Connected Google Drive (${outcome.accountEmail})") }
                }
                is DriveAuthOutcome.ResolutionRequired -> {
                    _uiState.update { it.copy(pendingOAuthResolution = outcome.pendingIntent) }
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(statusBanner = outcome.message) }
                }
            }
        }
    }

    fun consumePendingOAuthResolution() {
        _uiState.update { it.copy(pendingOAuthResolution = null) }
    }

    fun handleDriveAuthActivityResult(data: Intent?) {
        viewModelScope.launch {
            when (val outcome = driveAuthManager.parseAuthorizationIntent(data)) {
                is DriveAuthOutcome.Authorized -> {
                    repository.preferences.saveDriveAuth(outcome.accountEmail, outcome.accessToken)
                    repository.resumeAndSyncNow(immediateOverride = !settings.value.wifiOnlyBackup)
                    _uiState.update { it.copy(statusBanner = "Google Drive connected — Wi-Fi backup armed") }
                }
                is DriveAuthOutcome.Error -> {
                    _uiState.update { it.copy(statusBanner = outcome.message) }
                }
                is DriveAuthOutcome.ResolutionRequired -> Unit
            }
        }
    }

    fun disconnectDrive() {
        viewModelScope.launch {
            repository.preferences.disconnectDrive()
            _uiState.update { it.copy(statusBanner = "Google Drive disconnected") }
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.preferences.setAutoBackup(enabled) }
    }

    fun setWifiOnlyBackup(enabled: Boolean) {
        viewModelScope.launch { repository.preferences.setWifiOnly(enabled) }
    }

    fun pauseQueue() {
        viewModelScope.launch {
            repository.pauseBackupQueue()
            _uiState.update { it.copy(statusBanner = "Backup queue paused") }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            if (!settings.value.isDriveConnected) {
                _uiState.update { it.copy(statusBanner = "Connect Google Drive first to start uploading.") }
                return@launch
            }
            repository.resumeAndSyncNow(immediateOverride = true)
            _uiState.update { it.copy(statusBanner = "Uploading queued takes to Google Drive...") }
        }
    }

    fun retryQueueItem(itemId: Long) {
        viewModelScope.launch { repository.retryBackupItem(itemId) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    class Factory(
        private val repository: StudioRepository,
        private val driveAuthManager: DriveAuthManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioGalleryViewModel(repository, driveAuthManager) as T
        }
    }
}
