package com.omniconvert.app.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.omniconvert.app.engine.*
import com.omniconvert.app.ui.theme.*
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OmniConvertApp(viewModel: OmniConvertViewModel) {
    val state by viewModel.state.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current

    val singlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.loadSingleUri(it) }
    }

    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addBatchUris(uris)
    }

    Scaffold(
        containerColor = StudioBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioSurface),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(StudioAccent, StudioCyan))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = Color.Black)
                        }
                        Column {
                            Text("OmniConvert Studio", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("Universal Media, Image, PDF & Data Engine", color = StudioMuted, fontSize = 11.sp)
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = StudioSurface) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null) },
                    label = { Text("Studio") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Default.LibraryAdd, contentDescription = null) },
                    label = { Text("Batch & Merge") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Default.GridView, contentDescription = null) },
                    label = { Text("Formats & History") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (activeTab) {
                0 -> SingleStudioScreen(
                    state = state,
                    onPickFile = { singlePicker.launch(arrayOf("*/*")) },
                    onSelectTarget = viewModel::selectTarget,
                    onSearchChange = viewModel::updateTargetSearch,
                    onUpdateOptions = viewModel::updateOptions,
                    onResetOptions = viewModel::resetOptions,
                    onConvert = viewModel::convertSingle,
                    onSave = { viewModel.saveResultToDownloads(it) },
                    onShare = { shareFile(context, it) }
                )
                1 -> BatchMergeScreen(
                    state = state,
                    onPickFiles = { batchPicker.launch(arrayOf("*/*")) },
                    onModeChange = viewModel::setBatchMode,
                    onTargetChange = viewModel::setBatchTarget,
                    onClear = viewModel::clearBatch,
                    onRunBatch = viewModel::runBatch,
                    onSave = { viewModel.saveResultToDownloads(it) },
                    onShare = { shareFile(context, it) }
                )
                2 -> FormatsHistoryScreen(
                    history = state.history,
                    onSave = { viewModel.saveResultToDownloads(it) },
                    onShare = { shareFile(context, it) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleStudioScreen(
    state: StudioUiState,
    onPickFile: () -> Unit,
    onSelectTarget: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onUpdateOptions: ((ConversionOptions) -> ConversionOptions) -> Unit,
    onResetOptions: () -> Unit,
    onConvert: () -> Unit,
    onSave: (ConversionResult) -> Unit,
    onShare: (ConversionResult) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // File Drop / Picker Card
        Card(
            colors = CardDefaults.cardColors(containerColor = StudioSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, StudioAccent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .clickable { onPickFile() }
        ) {
            Column(
                modifier = Modifier.padding(20.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(38.dp))
                Text(
                    text = state.metadata?.filename ?: "Tap to Pick Any File",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (state.metadata == null) "Video (MKV, MP4, WEBM), Audio (MP3, WAV, FLAC), Images, PDF, JSON/YAML/CSV, ZIP"
                    else "${state.metadata.category.label} • ${formatBytes(state.metadata.sizeBytes)}",
                    color = StudioMuted,
                    fontSize = 12.sp
                )
                FilledTonalButton(onClick = onPickFile) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.metadata == null) "Browse Device Storage" else "Change File")
                }
            }
        }

        // Quick Recipes
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "MKV → MP4" to "mp4",
                "Extract MP3" to "mp3",
                "MP3 ↔ WAV" to if (state.metadata?.extension == "wav") "mp3" else "wav",
                "Image → WEBP" to "webp",
                "Image → PDF" to "pdf",
                "PDF → PNG" to "png"
            ).forEach { (label, target) ->
                AssistChip(
                    onClick = {
                        if (state.metadata == null) onPickFile()
                        else if (target in state.compatibleTargets) onSelectTarget(target)
                    },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }

        // Metadata + Preview
        state.metadata?.let { meta ->
            Card(colors = CardDefaults.cardColors(containerColor = StudioSurface2), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetaBadge(meta.category.label.uppercase())
                        MetaBadge(".${meta.extension}")
                        MetaBadge(formatBytes(meta.sizeBytes))
                        if (meta.width != null && meta.height != null) MetaBadge("${meta.width}×${meta.height}")
                        meta.durationMs?.let { MetaBadge("${it / 1000}s") }
                        meta.videoCodec?.let { MetaBadge("V:$it") }
                        meta.audioCodec?.let { MetaBadge("A:$it") }
                        meta.pageCount?.let { MetaBadge("$it pages") }
                        meta.lineCount?.let { MetaBadge("$it lines") }
                    }
                    if (meta.category == FileCategory.IMAGE && state.selectedFile != null) {
                        AsyncImage(
                            model = state.selectedFile,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                }
            }

            // Target Formats Picker
            Card(colors = CardDefaults.cardColors(containerColor = StudioSurface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("1. Target Format", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = state.targetSearch,
                            onValueChange = onSearchChange,
                            placeholder = { Text("Filter…", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.width(140.dp).height(48.dp)
                        )
                    }

                    val filtered = state.compatibleTargets.filter { it.contains(state.targetSearch.trim(), ignoreCase = true) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filtered.forEach { ext ->
                            FilterChip(
                                selected = state.selectedTarget == ext,
                                onClick = { onSelectTarget(ext) },
                                label = { Text(ext.uppercase(), fontWeight = FontWeight.Bold) }
                            )
                        }
                    }
                }
            }

            // Contextual Resize / Compress / Edit Panel
            state.selectedTarget?.let { tgt ->
                EditOptionsCard(
                    meta = meta,
                    targetExt = tgt,
                    options = state.options,
                    onUpdate = onUpdateOptions,
                    onReset = onResetOptions
                )
            }

            // Convert Button
            Button(
                onClick = onConvert,
                enabled = !state.isConverting && state.selectedTarget != null,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StudioAccent, contentColor = Color.Black)
            ) {
                Icon(Icons.Default.Bolt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (state.isConverting) "Converting… ${(state.progress * 100).roundToInt()}%"
                    else "Convert to ${state.selectedTarget?.uppercase() ?: ""}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            if (state.isConverting) {
                LinearProgressIndicator(
                    progress = { state.progress.coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                )
            }
        }

        state.errorMessage?.let { err ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3F1D24))) {
                Text(err, color = Color(0xFFFECACA), modifier = Modifier.padding(12.dp), fontSize = 12.sp)
            }
        }

        state.result?.let { res ->
            ResultCard(
                res = res,
                savedMessage = state.savedMessage,
                onSave = { onSave(res) },
                onShare = { onShare(res) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditOptionsCard(
    meta: FileMetadata,
    targetExt: String,
    options: ConversionOptions,
    onUpdate: ((ConversionOptions) -> ConversionOptions) -> Unit,
    onReset: () -> Unit
) {
    val audioTargets = FormatRegistry.audioTargets.toSet()
    val isAudioOut = (meta.category == FileCategory.AUDIO || meta.category == FileCategory.VIDEO) && targetExt in audioTargets
    val isVideoOut = meta.category == FileCategory.VIDEO && !isAudioOut && targetExt !in setOf("png", "jpg", "webp", "zip")
    val isImageOut = meta.category == FileCategory.IMAGE && targetExt in setOf("png", "jpg", "webp", "bmp", "pdf")
    val isPdfIn = meta.extension == "pdf"

    if (!isAudioOut && !isVideoOut && !isImageOut && !isPdfIn) return

    Card(colors = CardDefaults.cardColors(containerColor = StudioSurface), shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("2. Resize, Compress & Edit", fontWeight = FontWeight.Bold)
                TextButton(onClick = onReset, contentPadding = PaddingValues(0.dp)) {
                    Text("Reset", color = StudioCyan)
                }
            }

            if (isImageOut) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width px", options.width?.toString() ?: "", Modifier.weight(1f)) { v ->
                        onUpdate { it.copy(width = v.toIntOrNull()) }
                    }
                    NumberField("Height px", options.height?.toString() ?: "", Modifier.weight(1f)) { v ->
                        onUpdate { it.copy(height = v.toIntOrNull()) }
                    }
                }
                Text("Scale: ${options.scalePercent}%  •  Quality: ${options.quality}", fontSize = 12.sp, color = StudioMuted)
                Slider(
                    value = options.scalePercent.toFloat(),
                    onValueChange = { s -> onUpdate { it.copy(scalePercent = s.roundToInt()) } },
                    valueRange = 10f..200f
                )
                Slider(
                    value = options.quality.toFloat(),
                    onValueChange = { q -> onUpdate { it.copy(quality = q.roundToInt()) } },
                    valueRange = 5f..100f
                )
                NumberField("Target Max Size (KB, optional)", options.targetKb?.toString() ?: "", Modifier.fillMaxWidth()) { v ->
                    onUpdate { it.copy(targetKb = v.toIntOrNull()) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(options.grayscale, { onUpdate { o -> o.copy(grayscale = !o.grayscale) } }, { Text("Grayscale") })
                    FilterChip(options.sepia, { onUpdate { o -> o.copy(sepia = !o.sepia) } }, { Text("Sepia") })
                    FilterChip(options.invert, { onUpdate { o -> o.copy(invert = !o.invert) } }, { Text("Invert") })
                    FilterChip(options.flipH, { onUpdate { o -> o.copy(flipH = !o.flipH) } }, { Text("Flip H") })
                    FilterChip(
                        options.rotateDeg != 0,
                        { onUpdate { o -> o.copy(rotateDeg = (o.rotateDeg + 90) % 360) } },
                        { Text("Rotate ${options.rotateDeg}°") }
                    )
                }
            }

            if (isVideoOut) {
                Text("Resolution Preset", fontSize = 12.sp, color = StudioMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Original" to null, "1080p" to 1920, "720p" to 1280, "480p" to 854, "360p" to 640).forEach { (lbl, w) ->
                        FilterChip(
                            selected = options.width == w,
                            onClick = { onUpdate { it.copy(width = w, height = null) } },
                            label = { Text(lbl) }
                        )
                    }
                }
                Text("Compression", fontSize = 12.sp, color = StudioMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoQuality.entries.forEach { q ->
                        FilterChip(
                            selected = options.videoQuality == q,
                            onClick = { onUpdate { it.copy(videoQuality = q) } },
                            label = { Text(q.name) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = options.startTime,
                        onValueChange = { s -> onUpdate { it.copy(startTime = s) } },
                        label = { Text("Trim Start (00:00:05)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = options.endTime,
                        onValueChange = { e -> onUpdate { it.copy(endTime = e) } },
                        label = { Text("Trim End") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(options.removeAudio, { onUpdate { o -> o.copy(removeAudio = !o.removeAudio) } }, { Text("Mute Audio") })
                    FilterChip(options.flipH, { onUpdate { o -> o.copy(flipH = !o.flipH) } }, { Text("Flip H") })
                    FilterChip(
                        options.rotateDeg != 0,
                        { onUpdate { o -> o.copy(rotateDeg = (o.rotateDeg + 90) % 360) } },
                        { Text("Rotate ${options.rotateDeg}°") }
                    )
                }
            }

            if (isAudioOut) {
                Text("Audio Bitrate", fontSize = 12.sp, color = StudioMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("320k", "256k", "192k", "128k", "96k").forEach { br ->
                        FilterChip(
                            selected = options.audioBitrate == br,
                            onClick = { onUpdate { it.copy(audioBitrate = br) } },
                            label = { Text(br) }
                        )
                    }
                }
                Text("Volume Boost: ${options.volumeDb} dB", fontSize = 12.sp, color = StudioMuted)
                Slider(
                    value = options.volumeDb.toFloat(),
                    onValueChange = { db -> onUpdate { it.copy(volumeDb = db.roundToInt()) } },
                    valueRange = -12f..12f
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(options.channels == null, { onUpdate { it.copy(channels = null) } }, { Text("Orig Ch") })
                    FilterChip(options.channels == 2, { onUpdate { it.copy(channels = 2) } }, { Text("Stereo") })
                    FilterChip(options.channels == 1, { onUpdate { it.copy(channels = 1) } }, { Text("Mono") })
                    FilterChip(options.normalizeAudio, { onUpdate { o -> o.copy(normalizeAudio = !o.normalizeAudio) } }, { Text("Normalize") })
                }
            }

            if (isPdfIn) {
                OutlinedTextField(
                    value = options.pageRange,
                    onValueChange = { r -> onUpdate { it.copy(pageRange = r) } },
                    label = { Text("Page Range (e.g. 1-3, 5)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(72, 150, 300).forEach { d ->
                        FilterChip(
                            selected = options.dpi == d,
                            onClick = { onUpdate { it.copy(dpi = d) } },
                            label = { Text("$d DPI") }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchMergeScreen(
    state: StudioUiState,
    onPickFiles: () -> Unit,
    onModeChange: (BatchMode) -> Unit,
    onTargetChange: (String) -> Unit,
    onClear: () -> Unit,
    onRunBatch: () -> Unit,
    onSave: (ConversionResult) -> Unit,
    onShare: (ConversionResult) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = StudioSurface), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Batch Convert & Merge", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "Convert multiple files at once into a ZIP, merge images into one PDF, or pack files into an archive.",
                    color = StudioMuted,
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickFiles) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Files (${state.batchInputs.size})")
                    }
                    if (state.batchInputs.isNotEmpty()) {
                        OutlinedButton(onClick = onClear) { Text("Clear") }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BatchMode.entries.forEach { m ->
                        FilterChip(
                            selected = state.batchMode == m,
                            onClick = { onModeChange(m) },
                            label = { Text(m.label, fontSize = 12.sp) }
                        )
                    }
                }

                if (state.batchMode == BatchMode.INDIVIDUAL_ZIP) {
                    Text("Target Format for All Files", fontSize = 12.sp, color = StudioMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("mp4", "mp3", "wav", "webp", "jpg", "png", "pdf").forEach { ext ->
                            FilterChip(
                                selected = state.batchTargetExt == ext,
                                onClick = { onTargetChange(ext) },
                                label = { Text(ext.uppercase()) }
                            )
                        }
                    }
                }

                state.batchInputs.forEachIndexed { idx, (file, name) ->
                    Text("${idx + 1}. $name (${formatBytes(file.length())})", fontSize = 12.sp, color = StudioText)
                }

                Button(
                    onClick = onRunBatch,
                    enabled = state.batchInputs.isNotEmpty() && !state.isConverting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.isConverting) "Processing… ${(state.progress * 100).roundToInt()}%" else "Run Batch Job")
                }
            }
        }

        state.batchError?.let { err ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3F1D24))) {
                Text(err, color = Color(0xFFFECACA), modifier = Modifier.padding(12.dp), fontSize = 12.sp)
            }
        }
        state.batchResult?.let { res ->
            ResultCard(res = res, savedMessage = state.savedMessage, onSave = { onSave(res) }, onShare = { onShare(res) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatsHistoryScreen(
    history: List<ConversionResult>,
    onSave: (ConversionResult) -> Unit,
    onShare: (ConversionResult) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (history.isNotEmpty()) {
            item { Text("Recent Conversions", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
            items(history) { res ->
                ResultCard(res = res, savedMessage = null, onSave = { onSave(res) }, onShare = { onShare(res) })
            }
        }
        item { Text("Supported Format Matrix", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
        val grouped = FormatRegistry.formats.values.groupBy { it.category }
        grouped.forEach { (cat, list) ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = StudioSurface), shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${cat.label} (${list.size})", color = StudioCyan, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            list.forEach { fmt -> MetaBadge(".${fmt.ext}") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(
    res: ConversionResult,
    savedMessage: String?,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    val pct = if (res.originalSize > 0) {
        (((res.outputSize - res.originalSize).toDouble() / res.originalSize.toDouble()) * 100.0).roundToInt()
    } else 0
    val deltaLabel = if (pct <= 0) "${kotlin.math.abs(pct)}% smaller" else "+$pct% larger"

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18160B)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().border(1.dp, StudioAccent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(res.outputFilename, fontWeight = FontWeight.Bold, color = Color.White)
            Text("${formatBytes(res.originalSize)} → ${formatBytes(res.outputSize)} ($deltaLabel)", color = Color(0xFFFDE047), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSave, colors = ButtonDefaults.buttonColors(containerColor = StudioAccent, contentColor = Color.Black)) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share / Open")
                }
            }
            savedMessage?.let { Text(it, color = StudioCyan, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun MetaBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(StudioBg)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, fontSize = 11.sp, color = StudioText, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 11.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier
    )
}

private fun shareFile(context: Context, result: ConversionResult) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", result.outputFile)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = result.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share ${result.outputFilename}"))
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var valNum = bytes.toDouble() / 1024.0
    var idx = 0
    while (valNum >= 1024.0 && idx < units.lastIndex) {
        valNum /= 1024.0
        idx++
    }
    return String.format(Locale.US, "%.2f %s", valNum, units[idx])
}
