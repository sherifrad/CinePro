package com.example.ui.colorlab

import androidx.core.graphics.toColorInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.LutProfileEntity
import com.example.engine.LutColorEngine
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
import com.example.viewmodel.ColorLabViewModel

@Composable
fun ColorLabScreen(
    viewModel: ColorLabViewModel,
    activeCameraLutId: Long?,
    onApplyLutToCamera: (Long?, Float) -> Unit,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val luts by viewModel.luts.collectAsStateWithLifecycle()

    val selectedLut = remember(luts, uiState.selectedLutId, activeCameraLutId) {
        luts.firstOrNull { it.id == uiState.selectedLutId }
            ?: luts.firstOrNull { it.id == activeCameraLutId }
            ?: luts.firstOrNull()
    }

    var pendingVideoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var customLutName by remember { mutableStateOf("Reference Cinema Grade") }

    // Zero-permission Android Photo Picker for Reference Video selection
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingVideoUri = uri
            customLutName = "Video Match ${luts.size + 1}"
        }
    }

    // SAF Document Picker for importing .cube 3D LUT files
    val cubeImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCubeFile(uri, "Imported_${luts.size + 1}")
        }
    }

    // SAF CreateDocument for exporting any extracted/custom LUT as standard .cube
    val cubeExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null && selectedLut != null) {
            viewModel.exportSelectedLut(selectedLut, uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpticalBlack)
            .statusBarsPadding()
    ) {
        // Top Header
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
                    modifier = Modifier.testTag("color_lab_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Camera",
                        tint = ChalkWhite
                    )
                }
                Column {
                    Text("Color Lab & LUT Extractor", style = MaterialTheme.typography.headlineSmall, color = ChalkWhite)
                    Text("On-device video grade extraction & .cube export (video preview only)", style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Interactive Before / After Graded Reference Monitor
            item {
                val previewMatrix = remember(selectedLut, uiState.previewIntensity) {
                    selectedLut?.let {
                        ColorMatrix(LutColorEngine.parseColorMatrix(it.colorMatrixCsv, uiState.previewIntensity))
                    }
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = DarkroomSlate,
                    border = BorderStroke(1.dp, HairlineOptical),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures { change, _ ->
                                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0.05f, 0.95f)
                                        viewModel.setSplitPosition(frac)
                                    }
                                }
                                .testTag("lut_split_preview")
                        ) {
                            // Graded layer (full width)
                            Image(
                                painter = painterResource(id = R.drawable.img_lut_preview_scene_1797009375327),
                                contentDescription = "Graded LUT preview scene",
                                contentScale = ContentScale.Crop,
                                colorFilter = previewMatrix?.let { ColorFilter.colorMatrix(it) },
                                modifier = Modifier.fillMaxSize()
                            )
                            // Original ungraded left half
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(uiState.splitPosition)
                                    .clipToBounds()
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_lut_preview_scene_1797009375327),
                                    contentDescription = "Original ungraded reference scene",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            // Split divider handle
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val x = size.width * uiState.splitPosition
                                drawLine(
                                    color = CinemaAmber,
                                    start = Offset(x, 0f),
                                    end = Offset(x, size.height),
                                    strokeWidth = 3f
                                )
                                drawCircle(
                                    color = CinemaAmber,
                                    radius = 12f,
                                    center = Offset(x, size.height / 2f)
                                )
                            }
                            // Labels
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = OpticalBlack.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = "ORIGINAL",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CoolTitanium,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CinemaAmber.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = selectedLut?.name?.uppercase() ?: "GRADED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OpticalBlack,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }

                        // Intensity slider + Tonal curve & Palette swatches
                        if (selectedLut != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("LUT INTENSITY", style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
                                Slider(
                                    value = uiState.previewIntensity,
                                    onValueChange = viewModel::setPreviewIntensity,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(thumbColor = CinemaAmber, activeTrackColor = CinemaAmber)
                                )
                                Text(
                                    text = "${(uiState.previewIntensity * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CinemaAmber
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 5-tone extracted palette strip
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("TONAL PALETTE (SHADOWS → HIGHLIGHTS)", style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        selectedLut.paletteHexCsv.split(",").take(5).forEach { hex ->
                                            val parsedColor = runCatching { Color(hex.trim().toColorInt()) }
                                                .getOrDefault(GunmetalSurface)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(26.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(parsedColor)
                                                    .border(1.dp, HairlineOptical, RoundedCornerShape(6.dp))
                                            )
                                        }
                                    }
                                }

                                // Mini RGB Luma Tonal Curve Graph
                                TonalCurveWidget(
                                    curvePoints = LutColorEngine.parseCurvePoints(selectedLut.curvePointsCsv),
                                    modifier = Modifier
                                        .width(86.dp)
                                        .height(50.dp)
                                )
                            }

                            // Action row: Apply to Camera + Export .cube
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val isApplied = activeCameraLutId == selectedLut.id
                                Button(
                                    onClick = { onApplyLutToCamera(selectedLut.id, uiState.previewIntensity) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isApplied) SafeGreen else CinemaAmber,
                                        contentColor = OpticalBlack
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("apply_lut_to_camera_button")
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (isApplied) "Active on Camera" else "Apply LUT",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        val clean = selectedLut.name.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                        cubeExporter.launch("$clean.cube")
                                    },
                                    border = BorderStroke(1.dp, OpticalCyan),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("export_cube_lut_button")
                                ) {
                                    Icon(Icons.Default.FileDownload, contentDescription = "Export .cube LUT", tint = OpticalCyan)
                                    Spacer(Modifier.width(4.dp))
                                    Text(".cube", style = MaterialTheme.typography.labelMedium, color = OpticalCyan)
                                }
                            }
                        }
                    }
                }
            }

            // Reference Video Extractor + .cube Importer Action Card
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GunmetalSurface,
                    border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.MovieFilter, contentDescription = null, tint = OpticalCyan)
                            Column {
                                Text("Extract Color Grade from Reference Video", style = MaterialTheme.typography.titleMedium, color = ChalkWhite)
                                Text(
                                    text = "Analyzes keyframes offline to export a 17³ 3D .cube LUT (baked into photos only; preview only in video)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoolTitanium
                                )
                            }
                        }

                        if (uiState.isExtracting) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                CircularProgressIndicator(color = OpticalCyan, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = uiState.statusMessage ?: "Analyzing color distribution...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OpticalCyan
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        videoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = OpticalCyan, contentColor = OpticalBlack),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("extract_video_grade_button")
                                ) {
                                    Text(
                                        text = "Pick Video",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                OutlinedButton(
                                    onClick = { cubeImporter.launch(arrayOf("*/*")) },
                                    border = BorderStroke(1.dp, HairlineOptical),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("import_cube_file_button")
                                ) {
                                    Icon(Icons.Default.FileUpload, contentDescription = "Import .cube file", tint = ChalkWhite, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Import .cube", style = MaterialTheme.typography.labelMedium, color = ChalkWhite)
                                }
                            }
                        }

                        // Sampled keyframes strip after extraction
                        if (uiState.extractedSampleFrames.isNotEmpty()) {
                            Text("SAMPLED REFERENCE KEYFRAMES", style = MaterialTheme.typography.labelSmall, color = CoolTitanium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(uiState.extractedSampleFrames) { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Sampled reference video frame",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .width(86.dp)
                                            .height(50.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(1.dp, HairlineOptical, RoundedCornerShape(8.dp))
                                    )
                                }
                            }
                        }

                        uiState.statusMessage?.takeIf { !uiState.isExtracting }?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.labelMedium, color = SafeGreen)
                        }
                        uiState.errorMessage?.let { err ->
                            Text(err, style = MaterialTheme.typography.labelMedium, color = TallyCrimson)
                        }
                    }
                }
            }

            // LUT Library Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("LUT LIBRARY (${luts.size})", style = MaterialTheme.typography.labelMedium, color = CoolTitanium)
                    if (activeCameraLutId != null) {
                        Text(
                            text = "Clear Active LUT",
                            style = MaterialTheme.typography.labelMedium,
                            color = TallyCrimson,
                            modifier = Modifier.clickable { onApplyLutToCamera(null, 0.85f) }
                        )
                    }
                }
            }

            items(luts, key = { it.id }) { lut ->
                LutProfileCard(
                    lut = lut,
                    isSelected = selectedLut?.id == lut.id,
                    isCameraActive = activeCameraLutId == lut.id,
                    onClick = { viewModel.selectLut(lut) },
                    onDelete = if (lut.sourceType != "BUILTIN") ({ viewModel.deleteLut(lut) }) else null
                )
            }
        }
    }

    // Name & confirm dialog when user picks a reference video
    pendingVideoUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingVideoUri = null },
            containerColor = DarkroomSlate,
            title = { Text("Name Extracted 3D LUT", color = ChalkWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "CineReel Pro will sample 6 keyframes from your reference video to export a 17×17×17 .cube LUT (baked into photos only; preview only in video).",
                        style = MaterialTheme.typography.bodySmall,
                        color = CoolTitanium
                    )
                    OutlinedTextField(
                        value = customLutName,
                        onValueChange = { customLutName = it },
                        label = { Text("LUT Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.extractFromReferenceVideo(uri, customLutName)
                        pendingVideoUri = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OpticalBlack)
                ) {
                    Text("Extract Grade")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVideoUri = null }) {
                    Text("Cancel", color = CoolTitanium)
                }
            }
        )
    }
}

@Composable
private fun TonalCurveWidget(
    curvePoints: List<Float>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = OpticalBlack,
        border = BorderStroke(1.dp, HairlineOptical)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val w = size.width
            val h = size.height
            // Neutral diagonal reference
            drawLine(HairlineOptical, Offset(0f, h), Offset(w, 0f), strokeWidth = 1f)
            if (curvePoints.size >= 2) {
                val path = Path()
                curvePoints.forEachIndexed { idx, v ->
                    val x = (idx.toFloat() / (curvePoints.size - 1)) * w
                    val y = h - (v.coerceIn(0f, 1f) * h)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, CinemaAmber, style = Stroke(width = 2.4f))
            }
        }
    }
}

@Composable
private fun LutProfileCard(
    lut: LutProfileEntity,
    isSelected: Boolean,
    isCameraActive: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) GunmetalSurface else DarkroomSlate,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = when {
                isCameraActive -> SafeGreen
                isSelected -> CinemaAmber
                else -> HairlineOptical
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("lut_card_${lut.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Palette dot cluster
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    lut.paletteHexCsv.split(",").take(5).forEach { hex ->
                        val c = runCatching { Color(hex.trim().toColorInt()) }.getOrDefault(CinemaAmber)
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(c)
                        )
                    }
                }
                val badge = when (lut.sourceType) {
                    "EXTRACTED_VIDEO" -> "VIDEO LUT"
                    "IMPORTED_CUBE" -> ".CUBE 3D"
                    else -> "CINEMA"
                }
                Text(badge, style = MaterialTheme.typography.labelSmall, color = OpticalCyan)
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(lut.name, style = MaterialTheme.typography.titleSmall, color = ChalkWhite)
                    if (isCameraActive) {
                        Text("• LIVE", style = MaterialTheme.typography.labelSmall, color = SafeGreen)
                    }
                }
                Text(lut.description, style = MaterialTheme.typography.bodySmall, color = CoolTitanium)
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete custom LUT", tint = TallyCrimson)
                }
            }
        }
    }
}
