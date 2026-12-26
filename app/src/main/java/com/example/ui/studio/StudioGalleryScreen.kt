package com.example.ui.studio

import android.app.Activity
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.BackupQueueEntity
import com.example.data.local.MediaTakeEntity
import com.example.data.local.StudioSettings
import com.example.data.model.ReelPresets
import com.example.ui.theme.ChalkWhite
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CoolTitanium
import com.example.ui.theme.DarkroomSlate
import com.example.ui.theme.GunmetalSurface
import com.example.ui.theme.HairlineOptical
import com.example.ui.theme.OpticalBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.SafeGreen
import com.example.ui.theme.TallyCrimson
import com.example.viewmodel.GalleryFilter
import com.example.viewmodel.StudioGalleryViewModel

@Composable
fun StudioGalleryScreen(
    viewModel: StudioGalleryViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val allTakes by viewModel.allTakes.collectAsStateWithLifecycle()
    val backupQueue by viewModel.backupQueue.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    // Launch Google Drive OAuth resolution sheet when AuthorizationClient requests user consent
    val oauthResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.handleDriveAuthActivityResult(result.data)
        } else {
            viewModel.handleDriveAuthActivityResult(null)
        }
    }

    LaunchedEffect(uiState.pendingOAuthResolution) {
        val pending = uiState.pendingOAuthResolution ?: return@LaunchedEffect
        viewModel.consumePendingOAuthResolution()
        oauthResolutionLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
    }

    val activeProjectId = uiState.selectedProjectId
        ?: projects.firstOrNull { it.isActive }?.id
        ?: projects.firstOrNull()?.id

    val filteredTakes = remember(allTakes, activeProjectId, uiState.activeFilter) {
        allTakes.filter { take ->
            val projectMatch = activeProjectId == null || take.projectId == activeProjectId
            val filterMatch = when (uiState.activeFilter) {
                GalleryFilter.ALL -> true
                GalleryFilter.VIDEO -> take.mediaType == "VIDEO"
                GalleryFilter.RAW -> take.mediaType == "RAW_PHOTO" || !take.rawDngUri.isNullOrBlank()
                GalleryFilter.FAVORITES -> take.isFavorite
            }
            projectMatch && filterMatch
        }
    }

    val pendingBackupCount = remember(backupQueue) {
        backupQueue.count { it.status != "SYNCED" }
    }
    val syncedCount = remember(backupQueue) {
        backupQueue.count { it.status == "SYNCED" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpticalBlack)
            .statusBarsPadding()
    ) {
        // Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("studio_gallery_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Camera",
                        tint = ChalkWhite
                    )
                }
                Column {
                    Text("Studio Projects", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)
                    Text("${allTakes.size} captures • $syncedCount synced to Drive", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
            }

            // Google Drive Auto-Backup Pill
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (settings.isDriveConnected) SafeGreen.copy(alpha = 0.16f) else GunmetalSurface,
                border = BorderStroke(1.dp, if (settings.isDriveConnected) SafeGreen else OpticalCyan),
                modifier = Modifier
                    .clickable { viewModel.setShowDriveQueueSheet(true) }
                    .testTag("open_drive_queue_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (settings.isDriveConnected) Icons.Default.CloudDone else Icons.Default.CloudUpload,
                        contentDescription = "Google Drive Backup Queue",
                        tint = if (settings.isDriveConnected) SafeGreen else OpticalCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (pendingBackupCount > 0) "Drive ($pendingBackupCount)" else "Drive",
                        style = MaterialTheme.typography.labelMedium,
                        color = ChalkWhite
                    )
                }
            }
        }

        // Status banner
        uiState.statusBanner?.let { banner ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GunmetalSurface,
                border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable { viewModel.clearBanner() }
            ) {
                Text(
                    text = banner,
                    style = MaterialTheme.typography.labelMedium,
                    color = CinemaAmber,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Horizontal Project Folders Strip + New Project Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CinemaAmber.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, CinemaAmber),
                modifier = Modifier
                    .clickable { viewModel.setShowCreateProjectDialog(true) }
                    .testTag("create_project_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Project", tint = CinemaAmber, modifier = Modifier.size(16.dp))
                    Text("New Project", style = MaterialTheme.typography.labelMedium, color = CinemaAmber)
                }
            }

            projects.forEach { project ->
                val selected = project.id == activeProjectId
                val takeCount = allTakes.count { it.projectId == project.id }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) GunmetalSurface else DarkroomSlate,
                    border = BorderStroke(1.dp, if (selected) CinemaAmber else HairlineOptical),
                    modifier = Modifier
                        .clickable { viewModel.selectProject(project.id) }
                        .testTag("project_chip_${project.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (selected) CinemaAmber else CoolTitanium,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${project.name} ($takeCount)",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) ChalkWhite else CoolTitanium
                        )
                    }
                }
            }
        }

        // Media Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GalleryFilter.entries.forEach { filter ->
                val selected = filter == uiState.activeFilter
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) OpticalCyan.copy(alpha = 0.18f) else DarkroomSlate,
                    border = BorderStroke(1.dp, if (selected) OpticalCyan else HairlineOptical),
                    modifier = Modifier
                        .clickable { viewModel.setFilter(filter) }
                        .testTag("filter_${filter.name.lowercase()}")
                ) {
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) OpticalCyan else CoolTitanium,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Takes Grid or Friendly Empty State
        if (filteredTakes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = GunmetalSurface,
                        border = BorderStroke(1.dp, HairlineOptical),
                        modifier = Modifier.size(68.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Videocam, contentDescription = null, tint = CinemaAmber, modifier = Modifier.size(32.dp))
                        }
                    }
                    Text("No Takes in This Project Yet", style = MaterialTheme.typography.titleMedium, color = ChalkWhite)
                    Text(
                        text = "Capture RAW DNG photos or 4K HDR reels from the camera viewfinder. They will organize here and automatically queue for Wi-Fi Google Drive backup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CoolTitanium
                    )
                    Button(
                        onClick = onNavigateBack,
                        colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text("Return to Camera")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredTakes, key = { it.id }) { take ->
                    val backupStatus = backupQueue.firstOrNull { it.mediaTakeId == take.id }?.status
                    MediaTakeCard(
                        take = take,
                        backupStatus = backupStatus,
                        onClick = { viewModel.inspectTake(take) }
                    )
                }
            }
        }
    }

    // Create Project Dialog
    if (uiState.showCreateProjectDialog) {
        CreateProjectDialog(
            onDismiss = { viewModel.setShowCreateProjectDialog(false) },
            onCreate = { name, desc, presetId -> viewModel.createProject(name, desc, presetId) }
        )
    }

    // Full Take Inspector & EXIF Telemetry Sheet
    uiState.selectedTakeForInspection?.let { take ->
        TakeInspectorSheet(
            take = take,
            backupItem = backupQueue.firstOrNull { it.mediaTakeId == take.id },
            onToggleFavorite = { viewModel.toggleFavorite(take) },
            onQueueBackup = { viewModel.enqueueManualBackup(take) },
            onDelete = { viewModel.deleteTake(take) },
            onDismiss = { viewModel.inspectTake(null) }
        )
    }

    // Google Drive Auto-Backup Queue Sheet
    if (uiState.showDriveQueueSheet) {
        DriveBackupQueueSheet(
            settings = settings,
            queue = backupQueue,
            onConnectDrive = viewModel::startDriveAuthorization,
            onDisconnectDrive = viewModel::disconnectDrive,
            onToggleAutoBackup = viewModel::setAutoBackupEnabled,
            onToggleWifiOnly = viewModel::setWifiOnlyBackup,
            onPauseAll = viewModel::pauseQueue,
            onSyncNow = viewModel::syncNow,
            onRetryItem = viewModel::retryQueueItem,
            onDismiss = { viewModel.setShowDriveQueueSheet(false) }
        )
    }
}

@Composable
private fun MediaTakeCard(
    take: MediaTakeEntity,
    backupStatus: String?,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = DarkroomSlate,
        border = BorderStroke(1.dp, HairlineOptical),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.82f)
            .clickable(onClick = onClick)
            .testTag("take_card_${take.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = take.mediaStoreUri,
                contentDescription = take.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, OpticalBlack.copy(alpha = 0.86f))))
            )

            // Top badges: RAW / HDR / Sync icon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = OpticalBlack.copy(alpha = 0.78f)
                ) {
                    Text(
                        text = when (take.mediaType) {
                            "RAW_PHOTO" -> "RAW+JPG"
                            "VIDEO" -> when {
                                take.hdrProfile == "Unverified" -> "UNVERIFIED"
                                take.fps <= 0 -> take.hdrProfile
                                else -> "${take.fps}P ${take.hdrProfile}"
                            }
                            else -> "PHOTO"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (take.mediaType == "RAW_PHOTO") OpticalCyan else CinemaAmber,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                Icon(
                    imageVector = when (backupStatus) {
                        "SYNCED" -> Icons.Default.CloudDone
                        "UPLOADING" -> Icons.Default.CloudUpload
                        "FAILED" -> Icons.Default.CloudOff
                        else -> Icons.Default.CloudQueue
                    },
                    contentDescription = "Backup status ${backupStatus ?: "Local"}",
                    tint = when (backupStatus) {
                        "SYNCED" -> SafeGreen
                        "UPLOADING" -> OpticalCyan
                        "FAILED" -> TallyCrimson
                        else -> CoolTitanium
                    },
                    modifier = Modifier.size(18.dp)
                )
            }

            // Bottom telemetry footer
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = take.fileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = ChalkWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (take.isFavorite) {
                        Icon(Icons.Default.Star, contentDescription = "Favorite", tint = CinemaAmber, modifier = Modifier.size(15.dp))
                    }
                }
                Text(
                    text = "${take.lensLabel} • ${take.lutName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CoolTitanium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (take.status == "FAILED") {
                    Text(
                        text = "Failed: ${take.errorMessage ?: "Capture error"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TallyCrimson,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TakeInspectorSheet(
    take: MediaTakeEntity,
    backupItem: BackupQueueEntity?,
    onToggleFavorite: () -> Unit,
    onQueueBackup: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(take.fileName, style = MaterialTheme.typography.titleMedium, color = ChalkWhite)
                    Text("${take.resolution} • ${take.hdrProfile}", style = MaterialTheme.typography.bodySmall, color = OpticalCyan)
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (take.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Toggle favorite",
                        tint = if (take.isFavorite) CinemaAmber else CoolTitanium
                    )
                }
            }

            val requestedParts = buildList {
                if (take.requestedResolution.isNotBlank()) add(take.requestedResolution)
                if (take.requestedFps > 0 && take.mediaType == "VIDEO") add("${take.requestedFps}fps")
                if (take.requestedHdr.isNotBlank()) add(take.requestedHdr)
            }
            val recordedParts = buildList {
                if (take.resolution.isNotBlank()) add(take.resolution)
                if (take.fps > 0 && take.mediaType == "VIDEO") add("${take.fps}fps")
                if (take.hdrProfile.isNotBlank()) add(take.hdrProfile)
            }
            val resolutionMismatch = !resolutionLabelMatchesMeasured(
                take.requestedResolution,
                take.resolution
            )
            if (
                take.hdrProfile != "Unknown" &&
                take.hdrProfile != "Unverified" &&
                requestedParts.isNotEmpty() &&
                recordedParts.isNotEmpty() &&
                (
                    take.requestedHdr != take.hdrProfile ||
                        (
                            take.mediaType == "VIDEO" &&
                                (
                                    take.requestedFps != take.fps ||
                                        resolutionMismatch
                                    )
                            )
                    )
            ) {
                Text(
                    text = "Requested ${requestedParts.joinToString(" ")}, recorded ${recordedParts.joinToString(" ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CinemaAmber
                )
            }

            if (take.status == "FAILED") {
                Text(
                    text = "Failed: ${take.errorMessage ?: "Capture error"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TallyCrimson
                )
            }

            // Media Preview (Lifecycle-safe VideoView with error fallback & Play/Pause for Videos, Coil AsyncImage for Photos)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(OpticalBlack),
                contentAlignment = Alignment.Center
            ) {
                if (take.mediaType == "VIDEO") {
                    var videoViewRef by remember(take.mediaStoreUri) { mutableStateOf<VideoView?>(null) }
                    var isPlaying by remember(take.mediaStoreUri) { mutableStateOf(true) }
                    var playbackFailed by remember(take.mediaStoreUri) { mutableStateOf(false) }

                    DisposableEffect(take.mediaStoreUri) {
                        onDispose {
                            videoViewRef?.stopPlayback()
                            videoViewRef = null
                        }
                    }

                    if (!playbackFailed) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoURI(take.mediaStoreUri.toUri())
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = true
                                        start()
                                        isPlaying = true
                                    }
                                    setOnErrorListener { _, _, _ ->
                                        playbackFailed = true
                                        true
                                    }
                                    videoViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = CircleShape,
                            color = OpticalBlack.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, HairlineOptical),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .size(48.dp)
                                .clickable {
                                    val vv = videoViewRef
                                    if (vv != null) {
                                        if (vv.isPlaying) {
                                            vv.pause()
                                            isPlaying = false
                                        } else {
                                            vv.start()
                                            isPlaying = true
                                        }
                                    }
                                }
                                .testTag("inspector_video_play_pause")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause video preview" else "Play video preview",
                                    tint = ChalkWhite
                                )
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = take.mediaStoreUri,
                                contentDescription = take.fileName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OpticalBlack.copy(alpha = 0.8f),
                                border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = "Preview unavailable on this codec",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaAmber,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                } else {
                    AsyncImage(
                        model = take.mediaStoreUri,
                        contentDescription = take.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Cinema EXIF Telemetry Grid
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OpticalBlack,
                border = BorderStroke(1.dp, HairlineOptical),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("CAPTURE TELEMETRY", style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TelemetryCell("LENS", take.lensLabel)
                        TelemetryCell("SHUTTER", take.shutterDisplay)
                        TelemetryCell("ISO", if (take.iso > 0) "${take.iso}" else "AUTO")
                        TelemetryCell("HDR", take.hdrProfile)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TelemetryCell("COLOR LUT", take.lutName)
                        TelemetryCell("AUDIO", take.audioSource)
                        TelemetryCell(
                            "DRIVE",
                            if (take.status == "FAILED" && take.mediaStoreUri.isBlank()) {
                                "NOT SAVED"
                            } else {
                                backupItem?.status ?: "LOCAL"
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onQueueBackup,
                    enabled = take.status == "OK" && take.mediaStoreUri.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = OpticalCyan, contentColor = OpticalBlack),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Backup to Drive", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    border = BorderStroke(1.dp, TallyCrimson),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete take", tint = TallyCrimson)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DarkroomSlate,
            title = { Text("Delete this take?", color = ChalkWhite) },
            text = {
                Text(
                    text = "This removes the take from the project gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CoolTitanium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TallyCrimson,
                        contentColor = ChalkWhite
                    ),
                    modifier = Modifier.testTag("confirm_delete_take_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = ChalkWhite)
                }
            }
        )
    }
}

@Composable
private fun TelemetryCell(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
        Text(value, style = MaterialTheme.typography.labelMedium, color = ChalkWhite)
    }
}

internal fun resolutionLabelMatchesMeasured(requested: String, measured: String): Boolean {
    if (requested.isBlank() || measured.isBlank()) return true
    if (requested.equals(measured, ignoreCase = true)) return true
    val dims = Regex("""(\d+)\s*[xX]\s*(\d+)""").find(measured) ?: return true
    val w = dims.groupValues[1].toIntOrNull() ?: return true
    val h = dims.groupValues[2].toIntOrNull() ?: return true
    val longSide = maxOf(w, h)
    val shortSide = minOf(w, h)
    val req = requested.uppercase(java.util.Locale.US)
    return when {
        "4K" in req || "UHD" in req -> longSide >= 3840 && shortSide >= 2160
        "1080" in req || "FHD" in req -> longSide in 1900..1940 && shortSide in 1060..1100
        "720" in req || "HD" in req -> longSide in 1260..1300 && shortSide in 700..740
        "480" in req || "SD" in req -> longSide in 630..860 && shortSide in 460..500
        else -> true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveBackupQueueSheet(
    settings: StudioSettings,
    queue: List<BackupQueueEntity>,
    onConnectDrive: () -> Unit,
    onDisconnectDrive: () -> Unit,
    onToggleAutoBackup: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onPauseAll: () -> Unit,
    onSyncNow: () -> Unit,
    onRetryItem: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Google Drive Auto-Backup", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)

            // Connection Status Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OpticalBlack,
                border = BorderStroke(1.dp, if (settings.isDriveConnected) SafeGreen else OpticalCyan),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (settings.isDriveConnected) "Google Drive Connected" else "Connect Google Drive",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (settings.isDriveConnected) SafeGreen else ChalkWhite
                        )
                        Text(
                            text = settings.driveAccountEmail
                                ?: "Uploads RAW DNG & 4K reels into CineReel Pro Backups/<Project>",
                            style = MaterialTheme.typography.bodySmall,
                            color = CoolTitanium
                        )
                    }
                    if (settings.isDriveConnected) {
                        TextButton(onClick = onDisconnectDrive) {
                            Text("Disconnect", color = TallyCrimson)
                        }
                    } else {
                        Button(
                            onClick = onConnectDrive,
                            colors = ButtonDefaults.buttonColors(containerColor = OpticalCyan, contentColor = OpticalBlack),
                            modifier = Modifier.testTag("connect_google_drive_button")
                        ) {
                            Text("Authorize")
                        }
                    }
                }
            }

            // Auto-backup & Wi-Fi-only switches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Backup New Footage", style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                    Text("Automatically enqueue RAW photos & reels on capture", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
                Switch(checked = settings.autoBackupEnabled, onCheckedChange = onToggleAutoBackup)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = null, tint = OpticalCyan)
                    Column {
                        Text("Wi-Fi Only Upload Queue", style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                        Text("Waits for unmetered Wi-Fi before uploading large RAW/4K files", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                    }
                }
                Switch(checked = settings.wifiOnlyBackup, onCheckedChange = onToggleWifiOnly)
            }

            // Queue Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSyncNow,
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("sync_now_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync Now", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedButton(
                    onClick = onPauseAll,
                    border = BorderStroke(1.dp, HairlineOptical),
                    modifier = Modifier.height(46.dp)
                ) {
                    Icon(Icons.Default.Pause, contentDescription = "Pause queue", tint = ChalkWhite, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pause", color = ChalkWhite)
                }
            }

            // Queue Items List
            Text("UPLOAD QUEUE (${queue.size})", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
            if (queue.isEmpty()) {
                Text(
                    text = "No queued footage yet. Captured RAW photos and video takes will appear here automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CoolTitanium,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(queue, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GunmetalSurface,
                            border = BorderStroke(1.dp, HairlineOptical),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.fileName, style = MaterialTheme.typography.labelLarge, color = ChalkWhite)
                                        Text(
                                            text = "${item.projectName} • ${item.status.replace("_", " ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when (item.status) {
                                                "SYNCED" -> SafeGreen
                                                "UPLOADING" -> OpticalCyan
                                                "FAILED" -> TallyCrimson
                                                else -> CinemaAmber
                                            }
                                        )
                                    }
                                    if (item.status == "FAILED" || item.status == "PAUSED") {
                                        IconButton(onClick = { onRetryItem(item.id) }) {
                                            Icon(Icons.Default.Refresh, contentDescription = "Retry upload", tint = OpticalCyan)
                                        }
                                    }
                                }
                                if (item.status == "UPLOADING") {
                                    LinearProgressIndicator(
                                        progress = { (item.progressPercent / 100f).coerceIn(0.1f, 1f) },
                                        color = OpticalCyan,
                                        trackColor = OpticalBlack,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item.errorMessage?.let { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = TallyCrimson)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf(ReelPresets.all.first().id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkroomSlate,
        title = { Text("New Studio Project", color = ChalkWhite) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    placeholder = { Text("e.g., Tokyo Night Reels") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Shoot Notes (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Default Preset", style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReelPresets.all.forEach { preset ->
                        val active = preset.id == selectedPreset
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) CinemaAmber.copy(alpha = 0.2f) else OpticalBlack,
                            border = BorderStroke(1.dp, if (active) CinemaAmber else HairlineOptical),
                            modifier = Modifier.clickable { selectedPreset = preset.id }
                        ) {
                            Text(
                                text = preset.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) CinemaAmber else ChalkWhite,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.ifBlank { "New Reel Project" }, desc, selectedPreset) },
                colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack),
                modifier = Modifier.testTag("confirm_create_project_button")
            ) {
                Text("Create Project")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = CoolTitanium)
            }
        }
    )
}
