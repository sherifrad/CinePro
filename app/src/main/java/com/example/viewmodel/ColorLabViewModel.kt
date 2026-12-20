package com.example.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.LutProfileEntity
import com.example.data.repository.StudioRepository
import com.example.engine.LutColorEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ColorLabUiState(
    val selectedLutId: Long? = null,
    val previewIntensity: Float = 0.85f,
    val splitPosition: Float = 0.55f,
    val isExtracting: Boolean = false,
    val extractedSampleFrames: List<Bitmap> = emptyList(),
    val extractedWarmth: Float? = null,
    val extractedContrast: Float? = null,
    val extractedSaturation: Float? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class ColorLabViewModel(
    private val repository: StudioRepository,
    private val lutColorEngine: LutColorEngine
) : ViewModel() {

    private val _uiState = MutableStateFlow(ColorLabUiState())
    val uiState: StateFlow<ColorLabUiState> = _uiState.asStateFlow()

    val luts: StateFlow<List<LutProfileEntity>> = repository.lutProfiles.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    fun selectLut(lut: LutProfileEntity) {
        _uiState.update {
            it.copy(
                selectedLutId = lut.id,
                previewIntensity = lut.defaultIntensity,
                errorMessage = null
            )
        }
    }

    fun setPreviewIntensity(intensity: Float) {
        _uiState.update { it.copy(previewIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun setSplitPosition(pos: Float) {
        _uiState.update { it.copy(splitPosition = pos.coerceIn(0.05f, 0.95f)) }
    }

    fun extractFromReferenceVideo(videoUri: Uri, customName: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExtracting = true,
                    errorMessage = null,
                    statusMessage = "Sampling scaled keyframes & building 17³ 3D LUT..."
                )
            }
            try {
                val summary = lutColorEngine.extractLutFromReferenceVideo(videoUri, customName)
                val savedId = repository.saveLut(summary.lutEntity)
                val oldFrames = _uiState.value.extractedSampleFrames
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        selectedLutId = savedId,
                        previewIntensity = summary.lutEntity.defaultIntensity,
                        extractedSampleFrames = summary.sampleFrames,
                        extractedWarmth = summary.avgWarmth,
                        extractedContrast = summary.avgContrast,
                        extractedSaturation = summary.avgSaturation,
                        statusMessage = "Extracted 3D .cube LUT \"${summary.lutEntity.name}\" ready for camera!"
                    )
                }
                recycleBitmapsSafely(oldFrames)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        errorMessage = e.localizedMessage ?: "Failed to extract color grade from video.",
                        statusMessage = null
                    )
                }
            }
        }
    }

    fun importCubeFile(uri: Uri, fallbackName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isExtracting = true, errorMessage = null) }
            try {
                val entity = lutColorEngine.importCubeLut(uri, fallbackName)
                val savedId = repository.saveLut(entity)
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        selectedLutId = savedId,
                        previewIntensity = entity.defaultIntensity,
                        statusMessage = "Imported .cube LUT \"${entity.name}\""
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        errorMessage = e.localizedMessage ?: "Invalid .cube LUT file."
                    )
                }
            }
        }
    }

    fun exportSelectedLut(lut: LutProfileEntity, destinationUri: Uri) {
        viewModelScope.launch {
            try {
                lutColorEngine.exportCubeLutToUri(lut, destinationUri)
                _uiState.update { it.copy(statusMessage = "Exported ${lut.name}.cube") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.localizedMessage ?: "Export failed.") }
            }
        }
    }

    fun deleteLut(lut: LutProfileEntity) {
        if (lut.sourceType == "BUILTIN") return
        viewModelScope.launch {
            lutColorEngine.deleteConfinedCubeFile(lut.cubeFilePath)
            repository.deleteLut(lut.id)
            _uiState.update { cur ->
                cur.copy(
                    selectedLutId = if (cur.selectedLutId == lut.id) null else cur.selectedLutId,
                    statusMessage = "Removed ${lut.name}"
                )
            }
        }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun recycleBitmapsSafely(bitmaps: List<Bitmap>) {
        bitmaps.forEach { bmp ->
            if (!bmp.isRecycled) runCatching { bmp.recycle() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        recycleBitmapsSafely(_uiState.value.extractedSampleFrames)
    }

    class Factory(
        private val repository: StudioRepository,
        private val lutColorEngine: LutColorEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ColorLabViewModel(repository, lutColorEngine) as T
        }
    }
}
