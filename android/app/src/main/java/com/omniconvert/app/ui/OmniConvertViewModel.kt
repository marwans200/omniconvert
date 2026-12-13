package com.omniconvert.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omniconvert.app.engine.BatchMode
import com.omniconvert.app.engine.ConversionOptions
import com.omniconvert.app.engine.ConversionResult
import com.omniconvert.app.engine.FileMetadata
import com.omniconvert.app.engine.FormatRegistry
import com.omniconvert.app.engine.UniversalConverter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class StudioUiState(
    val selectedFile: File? = null,
    val metadata: FileMetadata? = null,
    val compatibleTargets: List<String> = emptyList(),
    val selectedTarget: String? = null,
    val targetSearch: String = "",
    val options: ConversionOptions = ConversionOptions(),
    val isConverting: Boolean = false,
    val progress: Float = 0f,
    val result: ConversionResult? = null,
    val savedMessage: String? = null,
    val errorMessage: String? = null,

    // Batch
    val batchInputs: List<Pair<File, String>> = emptyList(),
    val batchMode: BatchMode = BatchMode.INDIVIDUAL_ZIP,
    val batchTargetExt: String = "mp4",
    val batchResult: ConversionResult? = null,
    val batchError: String? = null,

    // History
    val history: List<ConversionResult> = emptyList()
)

class OmniConvertViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    fun loadSingleUri(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(errorMessage = null, result = null, savedMessage = null) }
            runCatching {
                val (file, name) = UniversalConverter.copyUriToCache(getApplication(), uri)
                val meta = UniversalConverter.probe(file, name)
                val targets = FormatRegistry.targetsFor(meta.extension)
                val defaultTarget = targets.firstOrNull { it != meta.extension } ?: targets.firstOrNull()
                _state.update {
                    it.copy(
                        selectedFile = file,
                        metadata = meta,
                        compatibleTargets = targets,
                        selectedTarget = defaultTarget,
                        options = ConversionOptions()
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(errorMessage = err.message ?: "Failed to load file") }
            }
        }
    }

    fun selectTarget(ext: String) {
        _state.update { it.copy(selectedTarget = ext, result = null, errorMessage = null, savedMessage = null) }
    }

    fun updateTargetSearch(q: String) {
        _state.update { it.copy(targetSearch = q) }
    }

    fun updateOptions(transform: (ConversionOptions) -> ConversionOptions) {
        _state.update { it.copy(options = transform(it.options)) }
    }

    fun resetOptions() {
        _state.update { it.copy(options = ConversionOptions()) }
    }

    fun convertSingle() {
        val st = _state.value
        val file = st.selectedFile ?: return
        val meta = st.metadata ?: return
        val target = st.selectedTarget ?: return

        viewModelScope.launch {
            _state.update { it.copy(isConverting = true, progress = 0f, errorMessage = null, result = null, savedMessage = null) }
            runCatching {
                UniversalConverter.convertSingle(
                    context = getApplication(),
                    inputFile = file,
                    meta = meta,
                    targetExt = target,
                    options = st.options,
                    onProgress = { p -> _state.update { it.copy(progress = p) } }
                )
            }.onSuccess { res ->
                _state.update {
                    it.copy(
                        isConverting = false,
                        progress = 1f,
                        result = res,
                        history = (listOf(res) + it.history).take(20)
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(isConverting = false, errorMessage = err.message ?: "Conversion failed") }
            }
        }
    }

    fun saveResultToDownloads(res: ConversionResult) {
        viewModelScope.launch {
            val saved = UniversalConverter.saveToDownloads(getApplication(), res)
            _state.update {
                it.copy(
                    savedMessage = if (saved != null) "Saved to Downloads/OmniConvert/${res.outputFilename}"
                    else "Use Share to export file on this Android version"
                )
            }
        }
    }

    fun addBatchUris(uris: List<Uri>) {
        viewModelScope.launch {
            _state.update { it.copy(batchError = null, batchResult = null) }
            runCatching {
                val copied = uris.map { UniversalConverter.copyUriToCache(getApplication(), it) }
                _state.update { it.copy(batchInputs = it.batchInputs + copied) }
            }.onFailure { err ->
                _state.update { it.copy(batchError = err.message) }
            }
        }
    }

    fun setBatchMode(mode: BatchMode) {
        _state.update { it.copy(batchMode = mode) }
    }

    fun setBatchTarget(ext: String) {
        _state.update { it.copy(batchTargetExt = ext) }
    }

    fun clearBatch() {
        _state.update { it.copy(batchInputs = emptyList(), batchResult = null, batchError = null) }
    }

    fun runBatch() {
        val st = _state.value
        if (st.batchInputs.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isConverting = true, progress = 0f, batchError = null, batchResult = null) }
            runCatching {
                UniversalConverter.runBatch(
                    context = getApplication(),
                    inputs = st.batchInputs,
                    mode = st.batchMode,
                    targetExt = st.batchTargetExt,
                    options = st.options,
                    onProgress = { p -> _state.update { it.copy(progress = p) } }
                )
            }.onSuccess { res ->
                _state.update {
                    it.copy(
                        isConverting = false,
                        progress = 1f,
                        batchResult = res,
                        history = (listOf(res) + it.history).take(20)
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(isConverting = false, batchError = err.message ?: "Batch failed") }
            }
        }
    }
}
