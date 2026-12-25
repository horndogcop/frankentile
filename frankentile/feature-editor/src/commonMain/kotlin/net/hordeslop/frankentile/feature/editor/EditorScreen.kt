// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.core.horde.HordeModelCompatibility
import net.hordeslop.frankentile.core.imaging.DefaultSeamHeatmapRenderer
import net.hordeslop.frankentile.core.model.AlchemistExtraForm
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.ColorMatchMode
import net.hordeslop.frankentile.core.model.DryRunEstimate
import net.hordeslop.frankentile.core.model.EdgePaddingMode
import net.hordeslop.frankentile.core.model.FeatherCurve
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TileOverride
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UploadFormat
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.orchestrator.ActiveJobState
import net.hordeslop.frankentile.core.persistence.JobRecord
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.ui.design.FrankenTileColors
import net.hordeslop.frankentile.ui.design.FtBanner
import net.hordeslop.frankentile.ui.design.FtButton
import net.hordeslop.frankentile.ui.design.FtKeyValueRow
import net.hordeslop.frankentile.ui.design.FtOptionRow
import net.hordeslop.frankentile.ui.design.FtOutlinedButton
import net.hordeslop.frankentile.ui.design.FtSectionHeader
import net.hordeslop.frankentile.ui.design.FtSurfaceCard
import net.hordeslop.frankentile.ui.design.FtSwitchRow
import net.hordeslop.frankentile.ui.design.FtLabeledField
import net.hordeslop.frankentile.ui.design.formatDecimal
import net.hordeslop.frankentile.ui.design.formatFrankenTileError
import net.hordeslop.frankentile.ui.design.formatScaleFactor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class EditorPreviewLayer(val label: String) {
    SOURCE("Source"),
    OUTPUT("Output"),
    HEATMAP("Seam Heatmap"),
}

data class EditorUiState(
    val activeJob: JobRecord? = null,
    val sourcePreview: RawPixelImage? = null,
    val outputPreview: RawPixelImage? = null,
    val activeJobState: ActiveJobState = ActiveJobState(),
    val availableModels: List<HordeModelInfo> = emptyList(),
    val isLoadingModels: Boolean = false,
    val dryRunEstimate: DryRunEstimate? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@Composable
fun EditorScreen(
    state: EditorUiState,
    onPickImage: () -> Unit,
    onLoadSyntheticSample: () -> Unit,
    onUpdateJobConfig: (UpscaleModeConfig, TileConfig) -> Unit,
    onStartUpscale: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onReStitchOffline: () -> Unit,
    onTestTile: (TileId, TileOverride?) -> Unit,
    onRetryTile: (TileId, TileOverride?) -> Unit,
    onEstimateCost: (UpscaleModeConfig.Img2Img, TileConfig) -> Unit,
    onFetchModels: () -> Unit,
    onExportOutput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val job = state.activeJob
    if (job == null) {
        EditorEmptyState(
            isBusy = state.isBusy,
            statusMessage = state.statusMessage,
            errorMessage = state.errorMessage,
            onPickImage = onPickImage,
            onLoadSyntheticSample = onLoadSyntheticSample,
            modifier = modifier,
        )
        return
    }

    var previewLayer by remember { mutableStateOf(EditorPreviewLayer.SOURCE) }
    var showGrid by remember { mutableStateOf(true) }
    var selectedTileId by remember(job.id) { mutableStateOf(job.plan.tiles.firstOrNull()?.id) }

    val heatmapRenderer = remember { DefaultSeamHeatmapRenderer() }
    val sourceBitmap = remember(state.sourcePreview) {
        state.sourcePreview?.let { rawRgbaToImageBitmap(it.width, it.height, it.rgba) }
    }
    val outputBitmap = remember(state.outputPreview) {
        state.outputPreview?.let { rawRgbaToImageBitmap(it.width, it.height, it.rgba) }
    }
    val heatmapBitmap = remember(job.plan) {
        val previewPlan = downscalePlanForPreview(job.plan, maxSide = 640)
        val raw = heatmapRenderer.render(previewPlan)
        rawRgbaToImageBitmap(raw.width, raw.height, raw.rgba)
    }

    val effectiveJobState = if (state.activeJobState.jobId == job.id) {
        state.activeJobState
    } else {
        ActiveJobState(
            jobId = job.id,
            status = job.status,
            totalTiles = job.plan.totalTiles,
            completedTiles = job.tiles.values.count {
                it.status == TileStatus.COMPLETED || it.status == TileStatus.BLENDED
            },
            failedTiles = job.tiles.values.count { it.status == TileStatus.FAILED },
            tileStatuses = job.tiles.values.associate { it.tileId to it.status },
        )
    }

    val failedTileError = remember(job.tiles) {
        job.tiles.values
            .firstOrNull { it.status == TileStatus.FAILED && !it.lastError.isNullOrBlank() }
            ?.let { "${it.tileId.value}: ${it.lastError}" }
    }
    val visibleErrorText = state.errorMessage
        ?: effectiveJobState.lastError?.let(::formatFrankenTileError)
        ?: failedTileError

    val previewContent: @Composable (Modifier) -> Unit = { panelMod ->
        Column(
            modifier = panelMod,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EditorPreviewCard(
                job = job,
                activeState = effectiveJobState,
                sourceBitmap = sourceBitmap,
                outputBitmap = outputBitmap,
                heatmapBitmap = heatmapBitmap,
                previewLayer = previewLayer,
                showGrid = showGrid,
                selectedTileId = selectedTileId,
                onSelectLayer = { previewLayer = it },
                onToggleGrid = { showGrid = it },
                onSelectTile = { selectedTileId = it },
                onPickImage = onPickImage,
                onLoadSyntheticSample = onLoadSyntheticSample,
            )

            EditorActionBar(
                job = job,
                activeState = effectiveJobState,
                hasOutput = state.outputPreview != null,
                isBusy = state.isBusy,
                statusMessage = state.statusMessage,
                errorMessage = visibleErrorText,
                onStartUpscale = onStartUpscale,
                onPause = onPause,
                onResume = onResume,
                onCancel = onCancel,
                onReStitchOffline = onReStitchOffline,
                onExportOutput = onExportOutput,
            )
        }
    }

    val controlsContent: @Composable (Modifier) -> Unit = { panelMod ->
        Column(
            modifier = panelMod,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val selectedRect = job.plan.tiles.firstOrNull { it.id == selectedTileId }
            if (selectedRect != null) {
                TileInspectorCard(
                    job = job,
                    tile = selectedRect,
                    tileStatus = effectiveJobState.tileStatuses[selectedRect.id] ?: TileStatus.QUEUED,
                    isRunning = effectiveJobState.status == JobStatus.RUNNING,
                    onTestTile = { override -> onTestTile(selectedRect.id, override) },
                    onRetryTile = { override -> onRetryTile(selectedRect.id, override) },
                )
            }

            ModeConfigCard(
                job = job,
                availableModels = state.availableModels,
                isLoadingModels = state.isLoadingModels,
                dryRunEstimate = state.dryRunEstimate,
                onUpdateMode = { updatedMode ->
                    val nextConfig = job.plan.config.copy(scaleFactor = updatedMode.scaleFactor)
                    onUpdateJobConfig(updatedMode, nextConfig)
                },
                onEstimateCost = { i2i -> onEstimateCost(i2i, job.plan.config) },
                onFetchModels = onFetchModels,
            )

            TilingConfigCard(
                job = job,
                onUpdateTileConfig = { nextConfig ->
                    onUpdateJobConfig(job.mode, nextConfig)
                },
            )
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!visibleErrorText.isNullOrBlank()) {
            FtBanner(message = visibleErrorText, isError = true)
        }

        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (maxWidth >= 840.dp) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    previewContent(
                        Modifier
                            .weight(1.35f)
                            .verticalScroll(rememberScrollState()),
                    )
                    controlsContent(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    previewContent(Modifier.fillMaxWidth())
                    controlsContent(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun EditorEmptyState(
    isBusy: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onPickImage: () -> Unit,
    onLoadSyntheticSample: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "FrankenTile Editor",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Split large images into overlapping tiles, upscale them on AI Horde (Alchemist or img2img), and stitch them locally with linear-RGB color matching and feathered seams.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FtSurfaceCard {
            FtSectionHeader(
                title = "Open an image to start",
                subtitle = "Images stay 100% client-side until you explicitly start an AI Horde upscale.",
            )
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                if (maxWidth < 420.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FtButton(
                            label = "Pick Image",
                            onClick = onPickImage,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FtOutlinedButton(
                            label = "Load Synthetic Sample",
                            onClick = onLoadSyntheticSample,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FtButton(
                            label = "Pick Image",
                            onClick = onPickImage,
                            enabled = !isBusy,
                        )
                        FtOutlinedButton(
                            label = "Load Synthetic Sample",
                            onClick = onLoadSyntheticSample,
                            enabled = !isBusy,
                        )
                    }
                }
            }
            Text(
                text = "The synthetic sample generates a 640×480 test grid with gradients, diagonal hairlines, and an alpha cutout ring so you can inspect tiling, seam heatmaps, and offline re-stitching without an API key.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (!statusMessage.isNullOrBlank()) {
            FtBanner(message = statusMessage)
        }
        if (!errorMessage.isNullOrBlank()) {
            FtBanner(message = errorMessage, isError = true)
        }
    }
}

@Composable
private fun EditorPreviewCard(
    job: JobRecord,
    activeState: ActiveJobState,
    sourceBitmap: ImageBitmap?,
    outputBitmap: ImageBitmap?,
    heatmapBitmap: ImageBitmap?,
    previewLayer: EditorPreviewLayer,
    showGrid: Boolean,
    selectedTileId: TileId?,
    onSelectLayer: (EditorPreviewLayer) -> Unit,
    onToggleGrid: (Boolean) -> Unit,
    onSelectTile: (TileId) -> Unit,
    onPickImage: () -> Unit,
    onLoadSyntheticSample: () -> Unit,
) {
    FtSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = job.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${job.plan.sourceWidth}×${job.plan.sourceHeight} → ${job.plan.outputWidth}×${job.plan.outputHeight} px · ${job.plan.totalTiles} tile(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FtOutlinedButton(label = "Pick", onClick = onPickImage)
                FtOutlinedButton(label = "Sample", onClick = onLoadSyntheticSample)
            }
        }

        FtOptionRow(
            label = "Preview Layer",
            options = EditorPreviewLayer.entries,
            selected = previewLayer,
            optionLabel = { it.label },
            onSelect = onSelectLayer,
        )

        val aspect = (job.plan.sourceWidth.toFloat() / job.plan.sourceHeight.coerceAtLeast(1).toFloat())
            .coerceIn(0.45f, 2.4f)
        val bitmapToShow = when (previewLayer) {
            EditorPreviewLayer.SOURCE -> sourceBitmap
            EditorPreviewLayer.OUTPUT -> outputBitmap
            EditorPreviewLayer.HEATMAP -> heatmapBitmap
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 460.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .semantics { contentDescription = "Tile preview canvas showing ${previewLayer.label}" },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmapToShow != null) {
                Box(modifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = false)) {
                    Image(
                        bitmap = bitmapToShow,
                        contentDescription = previewLayer.label,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (showGrid) {
                        val accentColor = MaterialTheme.colorScheme.primary
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val srcW = job.plan.sourceWidth.coerceAtLeast(1).toFloat()
                            val srcH = job.plan.sourceHeight.coerceAtLeast(1).toFloat()
                            val sx = size.width / srcW
                            val sy = size.height / srcH
                            for (rect in job.plan.tiles) {
                                val st = activeState.tileStatuses[rect.id] ?: TileStatus.QUEUED
                                val isSelected = rect.id == selectedTileId
                                val color = if (isSelected) accentColor else tileStatusColor(st)
                                drawRect(
                                    color = color,
                                    topLeft = Offset(rect.srcX * sx, rect.srcY * sy),
                                    size = Size(rect.srcWidth * sx, rect.srcHeight * sy),
                                    style = Stroke(width = if (isSelected) 3.5f else 1.75f),
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = when (previewLayer) {
                        EditorPreviewLayer.OUTPUT -> "No stitched output yet. Complete tiles and run Re-Stitch Offline."
                        else -> "Preview image unavailable."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        if (previewLayer == EditorPreviewLayer.HEATMAP) {
            Text(
                text = "Heatmap legend: green = 1 tile · amber = 2-tile seam · red = 3+/4-tile corner overlap.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FtSwitchRow(
            label = "Show Tile Grid Overlay",
            description = "Colors borders by status: slate queued, blue active, green ready, red failed.",
            checked = showGrid,
            onCheckedChange = onToggleGrid,
        )

        if (job.plan.tiles.isNotEmpty()) {
            FtOptionRow(
                label = "Select Tile",
                options = job.plan.tiles,
                selected = job.plan.tiles.firstOrNull { it.id == selectedTileId } ?: job.plan.tiles.first(),
                optionLabel = { tile ->
                    val st = activeState.tileStatuses[tile.id] ?: TileStatus.QUEUED
                    "${tile.id.value} (${st.name.lowercase()})"
                },
                onSelect = { onSelectTile(it.id) },
            )
        }
    }
}

@Composable
private fun EditorActionBar(
    job: JobRecord,
    activeState: ActiveJobState,
    hasOutput: Boolean,
    isBusy: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onStartUpscale: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onReStitchOffline: () -> Unit,
    onExportOutput: () -> Unit,
) {
    FtSurfaceCard {
        val total = activeState.totalTiles.coerceAtLeast(1)
        val fraction = activeState.completedTiles.toFloat() / total.toFloat()
        val isRunning = activeState.status == JobStatus.RUNNING
        val isPaused = activeState.status == JobStatus.PAUSED
        val hasFailed = activeState.failedTiles > 0
        val canResume = isPaused || (activeState.completedTiles in 1 until activeState.totalTiles)
        val primaryLabel = when {
            hasFailed -> "Retry Failed"
            canResume -> "Resume"
            else -> "Start Upscale"
        }
        val primaryAction = if (canResume || hasFailed) onResume else onStartUpscale

        FtSectionHeader(
            title = "Job Controls",
            subtitle = "Status: ${activeState.status} · ${activeState.completedTiles}/${activeState.totalTiles} done" +
                if (activeState.failedTiles > 0) " · ${activeState.failedTiles} failed" else "",
        )

        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isRunning) {
                FtButton(
                    label = primaryLabel,
                    onClick = primaryAction,
                    enabled = !isBusy,
                )
            } else {
                FtButton(
                    label = "Pause",
                    onClick = onPause,
                )
            }
            if (isRunning || isPaused) {
                FtOutlinedButton(
                    label = "Cancel",
                    onClick = onCancel,
                )
            }
            FtOutlinedButton(
                label = "Re-Stitch Offline",
                onClick = onReStitchOffline,
                enabled = !isBusy && !isRunning,
            )
            FtOutlinedButton(
                label = "Export Output",
                onClick = onExportOutput,
                enabled = hasOutput && !isBusy,
            )
        }

        val rl = activeState.rateLimitState
        if (rl.limit != null || rl.remaining != null || rl.retryAfterSeconds != null) {
            val parts = buildList {
                if (rl.remaining != null && rl.limit != null) add("Rate limit ${rl.remaining}/${rl.limit}")
                if (rl.retryAfterSeconds != null) add("Retry-After ${rl.retryAfterSeconds}s")
            }
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = "Pause keeps in-flight AI Horde tasks alive for later resumption. Cancel sends DELETE and saves any partial results.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (!statusMessage.isNullOrBlank()) {
            FtBanner(message = statusMessage)
        }
        val errText = errorMessage ?: activeState.lastError?.let(::formatFrankenTileError)
        if (!errText.isNullOrBlank()) {
            FtBanner(message = errText, isError = true)
        }
        if (job.status == JobStatus.COMPLETED && !hasOutput) {
            FtBanner(message = "All tiles finished. Run Re-Stitch Offline if output preview needs regeneration.")
        }
    }
}

@Composable
private fun TileInspectorCard(
    job: JobRecord,
    tile: TileRect,
    tileStatus: TileStatus,
    isRunning: Boolean,
    onTestTile: (TileOverride?) -> Unit,
    onRetryTile: (TileOverride?) -> Unit,
) {
    val checkpoint = job.tiles[tile.id.value]
    var seedOverride by remember(tile.id, checkpoint?.override?.seed) {
        mutableStateOf(checkpoint?.override?.seed.orEmpty())
    }
    var upscalerOverride by remember(tile.id, checkpoint?.override?.upscaler) {
        mutableStateOf(checkpoint?.override?.upscaler)
    }

    FtSurfaceCard {
        FtSectionHeader(
            title = "Tile Inspector: ${tile.id.value}",
            subtitle = "Row ${tile.row}, Col ${tile.col} · ${tile.srcWidth}×${tile.srcHeight} src → ${tile.targetWidth}×${tile.targetHeight} out (req ${tile.effectiveRequestWidth}×${tile.effectiveRequestHeight}) · pad L${tile.padLeft}/T${tile.padTop}/R${tile.padRight}/B${tile.padBottom}",
        )
        FtKeyValueRow("Status", tileStatus.name)
        FtKeyValueRow("Attempts", (checkpoint?.attempts ?: 0).toString())
        checkpoint?.workerName?.let { FtKeyValueRow("Worker", it) }
        checkpoint?.latencyMs?.let { FtKeyValueRow("Latency", "${it} ms") }
        checkpoint?.hordeTaskId?.let { FtKeyValueRow("Task ID", it.value) }
        checkpoint?.lastError?.let { FtBanner(message = it, isError = true) }

        if (job.mode is UpscaleModeConfig.Img2Img) {
            FtLabeledField(
                label = "Seed override (optional)",
                value = seedOverride,
                onValueChange = { seedOverride = it },
                placeholder = "Inherit shared/random seed",
            )
        } else {
            val currentMode = job.mode as UpscaleModeConfig.Alchemist
            FtOptionRow(
                label = "Upscaler override",
                options = listOf<AlchemistUpscaler?>(null) + AlchemistUpscaler.entries.take(5),
                selected = upscalerOverride,
                optionLabel = { it?.apiName ?: "Default (${currentMode.upscaler.apiName})" },
                onSelect = { upscalerOverride = it },
            )
        }

        val override = TileOverride(
            seed = seedOverride.trim().ifEmpty { null },
            upscaler = upscalerOverride,
        ).takeIf { it.seed != null || it.upscaler != null }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FtOutlinedButton(
                label = "Test Tile",
                onClick = { onTestTile(override) },
                enabled = !isRunning,
            )
            FtOutlinedButton(
                label = "Retry Tile",
                onClick = { onRetryTile(override) },
                enabled = !isRunning,
            )
        }
    }
}

@Composable
private fun ModeConfigCard(
    job: JobRecord,
    availableModels: List<HordeModelInfo>,
    isLoadingModels: Boolean,
    dryRunEstimate: DryRunEstimate?,
    onUpdateMode: (UpscaleModeConfig) -> Unit,
    onEstimateCost: (UpscaleModeConfig.Img2Img) -> Unit,
    onFetchModels: () -> Unit,
) {
    val isAlchemist = job.mode is UpscaleModeConfig.Alchemist

    FtSurfaceCard {
        FtSectionHeader(
            title = "Upscale Mode",
            subtitle = if (isAlchemist) {
                "Alchemist (/interrogate/async) — direct upscaler models, up to 3072×3072 px."
            } else {
                "Img2Img (/generate/async) — prompt-guided detail, up to 2048×2048 input per tile."
            },
        )

        FtOptionRow(
            label = "Pipeline",
            options = listOf("Alchemist", "Img2Img"),
            selected = if (isAlchemist) "Alchemist" else "Img2Img",
            optionLabel = { it },
            onSelect = { choice ->
                if (choice == "Alchemist" && !isAlchemist) {
                    onUpdateMode(UpscaleModeConfig.Alchemist())
                } else if (choice == "Img2Img" && isAlchemist) {
                    onUpdateMode(UpscaleModeConfig.Img2Img())
                }
            },
        )

        when (val mode = job.mode) {
            is UpscaleModeConfig.Alchemist -> {
                var targetScaleDraft by remember(job.id) {
                    mutableStateOf(
                        mode.targetScaleFactor?.let { formatScaleFactor(it).removeSuffix("×") }.orEmpty(),
                    )
                }
                val alchemistScaleOptions = remember {
                    listOf<Double?>(null, 0.5, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0)
                }

                FtOptionRow(
                    label = "Alchemist Upscaler",
                    options = AlchemistUpscaler.entries,
                    selected = mode.upscaler,
                    optionLabel = { "${it.apiName} (${it.scaleFactor}×)" },
                    onSelect = { onUpdateMode(mode.copy(upscaler = it)) },
                )

                val currentTarget = mode.targetScaleFactor
                FtOptionRow(
                    label = "Target Output Scale (optional)",
                    options = alchemistScaleOptions,
                    selected = alchemistScaleOptions.firstOrNull { opt ->
                        if (opt == null) currentTarget == null
                        else currentTarget != null && abs(opt - currentTarget) < 1e-4
                    },
                    optionLabel = { it?.let(::formatScaleFactor) ?: "Native (${mode.upscaler.scaleFactor}×)" },
                    onSelect = { chosen ->
                        targetScaleDraft = chosen?.let { formatScaleFactor(it).removeSuffix("×") }.orEmpty()
                        onUpdateMode(mode.copy(targetScaleFactor = chosen))
                    },
                )

                val alchScaleInvalid = targetScaleDraft.isNotBlank() &&
                    (targetScaleDraft.toDoubleOrNull()?.let { !it.isFinite() || it !in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR } != false)
                FtLabeledField(
                    label = "Custom output scale (blank = native ${mode.upscaler.scaleFactor}×)",
                    value = targetScaleDraft,
                    onValueChange = { raw ->
                        targetScaleDraft = raw
                        val trimmed = raw.trim()
                        if (trimmed.isEmpty()) {
                            onUpdateMode(mode.copy(targetScaleFactor = null))
                        } else {
                            val parsed = trimmed.toDoubleOrNull()
                            if (parsed != null && parsed.isFinite() && parsed in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR) {
                                onUpdateMode(mode.copy(targetScaleFactor = parsed))
                            }
                        }
                    },
                    placeholder = "e.g. 1.5, 2.5, 3.0",
                )
                if (alchScaleInvalid) {
                    Text(
                        text = "Enter a number between ${AppSettings.MIN_SCALE_FACTOR} and ${AppSettings.MAX_SCALE_FACTOR}, or leave blank for native scale.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text(
                    text = "Optional Post-Processing Forms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                for (form in AlchemistExtraForm.entries) {
                    val enabled = form in mode.extraForms
                    FtSwitchRow(
                        label = form.apiName,
                        checked = enabled,
                        onCheckedChange = { checked ->
                            val next = if (checked) {
                                (mode.extraForms + form).distinct()
                            } else {
                                mode.extraForms - form
                            }
                            onUpdateMode(mode.copy(extraForms = next))
                        },
                    )
                }
            }

            is UpscaleModeConfig.Img2Img -> {
                var prompt by remember(job.id, mode.prompt) { mutableStateOf(mode.prompt) }
                var negPrompt by remember(job.id, mode.negativePrompt) { mutableStateOf(mode.negativePrompt) }
                var sharedSeed by remember(job.id, mode.sharedSeed) { mutableStateOf(mode.sharedSeed) }
                var stepsText by remember(job.id, mode.steps) { mutableStateOf(mode.steps.toString()) }
                var cfgText by remember(job.id, mode.cfgScale) { mutableStateOf(formatDecimal(mode.cfgScale.toDouble(), 1)) }

                val selectedModelInfo = remember(availableModels, mode.model) {
                    availableModels.firstOrNull { it.name == mode.model }
                }

                SearchableI2iModelDropdown(
                    selectedModelName = mode.model,
                    allModels = availableModels,
                    isLoadingModels = isLoadingModels,
                    onSelectModel = { picked ->
                        val cleaned = picked.trim().ifEmpty { "stable_diffusion" }
                        onUpdateMode(mode.copy(model = cleaned))
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FtOutlinedButton(
                        label = if (isLoadingModels) "Loading Models…" else "Refresh Models",
                        onClick = onFetchModels,
                        enabled = !isLoadingModels,
                    )
                    FtOutlinedButton(label = "Estimate Kudos", onClick = { onEstimateCost(mode) })
                }

                if (selectedModelInfo != null && (!selectedModelInfo.supportsImg2Img || selectedModelInfo.inpaintingOnly)) {
                    FtBanner(
                        message = "'${selectedModelInfo.name}' does not support maskless img2img on AI Horde. Select an i2i-compatible model.",
                        isError = true,
                    )
                } else if (selectedModelInfo != null) {
                    val reqSummary = HordeModelCompatibility.formatRequirementsSummary(selectedModelInfo.requirements)
                    if (reqSummary != null) {
                        Text(
                            text = "Model restrictions: $reqSummary",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val issues = HordeModelCompatibility.checkCompatibilityIssues(mode, selectedModelInfo)
                    if (issues.isNotEmpty()) {
                        FtBanner(message = issues.joinToString(" "))
                        FtOutlinedButton(
                            label = "Apply Model Limits",
                            onClick = {
                                onUpdateMode(HordeModelCompatibility.clampToModelRequirements(mode, selectedModelInfo))
                            },
                        )
                    }
                }

                FtLabeledField(
                    label = "Prompt",
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        onUpdateMode(mode.copy(prompt = it))
                    },
                    placeholder = "high detail, sharp focus, faithful texture",
                    singleLine = false,
                )
                if (prompt.isBlank()) {
                    Text(
                        text = "Leaving prompt blank submits '###' so AI Horde workers preserve image details without prompt guidance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FtLabeledField(
                    label = "Negative prompt",
                    value = negPrompt,
                    onValueChange = {
                        negPrompt = it
                        onUpdateMode(mode.copy(negativePrompt = it))
                    },
                    placeholder = "blur, haze, low quality (appended after '###')",
                    singleLine = false,
                )

                Text(
                    text = "Denoising strength: ${formatDecimal(mode.denoisingStrength.toDouble(), 2)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = mode.denoisingStrength,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.05f, 0.95f)
                        onUpdateMode(mode.copy(denoisingStrength = snapped))
                    },
                    valueRange = 0.05f..0.95f,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FtLabeledField(
                        label = "Steps",
                        value = stepsText,
                        onValueChange = {
                            stepsText = it
                            val parsed = it.toIntOrNull()
                            if (parsed != null && parsed in 1..150) {
                                onUpdateMode(mode.copy(steps = parsed))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    FtLabeledField(
                        label = "CFG Scale",
                        value = cfgText,
                        onValueChange = {
                            cfgText = it
                            val parsed = it.toFloatOrNull()
                            if (parsed != null && parsed in 1f..30f) {
                                onUpdateMode(mode.copy(cfgScale = parsed))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                var scaleDraft by remember(job.id) {
                    mutableStateOf(formatScaleFactor(mode.inlineUpscaleFactor).removeSuffix("×"))
                }
                val scaleOptions = remember { listOf(0.5, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0) }
                val scaleInvalid = scaleDraft.trim().toDoubleOrNull()
                    ?.let { !it.isFinite() || it !in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR } != false

                FtOptionRow(
                    label = "Output Scale Factor",
                    options = scaleOptions,
                    selected = scaleOptions.firstOrNull { abs(it - mode.inlineUpscaleFactor) < 1e-4 } ?: -1.0,
                    optionLabel = ::formatScaleFactor,
                    onSelect = { chosen ->
                        scaleDraft = formatScaleFactor(chosen).removeSuffix("×")
                        onUpdateMode(mode.copy(inlineUpscaleFactor = chosen))
                    },
                )
                FtLabeledField(
                    label = "Custom scale (${AppSettings.MIN_SCALE_FACTOR}–${AppSettings.MAX_SCALE_FACTOR})",
                    value = scaleDraft,
                    onValueChange = { raw ->
                        scaleDraft = raw
                        val parsed = raw.trim().toDoubleOrNull()
                        if (parsed != null && parsed.isFinite() && parsed in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR) {
                            onUpdateMode(mode.copy(inlineUpscaleFactor = parsed))
                        }
                    },
                    placeholder = "e.g. 1.5, 2.25, 3.0",
                )
                Text(
                    text = if (scaleInvalid) {
                        "Enter a number between ${AppSettings.MIN_SCALE_FACTOR} and ${AppSettings.MAX_SCALE_FACTOR}."
                    } else {
                        "Output ${job.plan.outputWidth}×${job.plan.outputHeight} px · sent directly to AI Horde i2i (rounded to multiples of 64, cropped locally without resizing)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (scaleInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FtSwitchRow(
                    label = "Use shared seed across tiles",
                    checked = mode.useSharedSeed,
                    onCheckedChange = { onUpdateMode(mode.copy(useSharedSeed = it)) },
                )
                if (mode.useSharedSeed) {
                    FtLabeledField(
                        label = "Shared seed (blank = random)",
                        value = sharedSeed,
                        onValueChange = {
                            sharedSeed = it
                            onUpdateMode(mode.copy(sharedSeed = it.trim()))
                        },
                    )
                }

                if (dryRunEstimate != null) {
                    FtBanner(
                        message = "Dry-run estimate: ${formatDecimal(dryRunEstimate.kudos, 2)} kudos per tile" +
                            (dryRunEstimate.resolvedModel?.let { " · model $it" } ?: "") +
                            if (dryRunEstimate.resolvedWidth != null && dryRunEstimate.resolvedHeight != null) {
                                " · ${dryRunEstimate.resolvedWidth}×${dryRunEstimate.resolvedHeight} px"
                            } else "",
                    )
                }
            }
        }
    }
}

@Composable
private fun TilingConfigCard(
    job: JobRecord,
    onUpdateTileConfig: (TileConfig) -> Unit,
) {
    val cfg = job.plan.config
    val sampleTile = job.plan.tiles.firstOrNull()
    val actualTileLabel = if (sampleTile != null) {
        " · ${sampleTile.srcWidth}×${sampleTile.srcHeight} px"
    } else {
        ""
    }

    FtSurfaceCard {
        FtSectionHeader(
            title = "Tiling & Stitching",
            subtitle = "${job.plan.cols} × ${job.plan.rows} = ${job.plan.totalTiles} tile(s)$actualTileLabel · overlap ${cfg.overlap} px",
        )

        FtOptionRow(
            label = "Max Tile Size (px)",
            options = listOf(256, 512, 768, 1024),
            selected = cfg.tileSize,
            optionLabel = { "$it" },
            onSelect = { size ->
                val safeOverlap = min(cfg.overlap, (size / 2) - 1).coerceAtLeast(0)
                onUpdateTileConfig(cfg.copy(tileSize = size, overlap = safeOverlap, featherWidthPx = safeOverlap))
            },
        )

        val overlapOptions = listOf(0, 32, 64, 96, 128).filter { it < cfg.tileSize / 2 }
        FtOptionRow(
            label = "Overlap (px)",
            options = overlapOptions,
            selected = overlapOptions.firstOrNull { it == cfg.overlap } ?: overlapOptions.last(),
            optionLabel = { "$it" },
            onSelect = { overlap ->
                onUpdateTileConfig(cfg.copy(overlap = overlap, featherWidthPx = overlap))
            },
        )

        FtOptionRow(
            label = "Edge Padding",
            options = EdgePaddingMode.entries,
            selected = cfg.edgePaddingMode,
            optionLabel = { it.name.replace('_', ' ').lowercase() },
            onSelect = { onUpdateTileConfig(cfg.copy(edgePaddingMode = it)) },
        )

        FtOptionRow(
            label = "Feather Curve",
            options = FeatherCurve.entries,
            selected = cfg.featherCurve,
            optionLabel = { it.name.lowercase() },
            onSelect = { onUpdateTileConfig(cfg.copy(featherCurve = it)) },
        )

        FtOptionRow(
            label = "Color Matching (source-anchored)",
            options = ColorMatchMode.entries,
            selected = cfg.colorMatchMode,
            optionLabel = { it.name.replace('_', ' ').lowercase() },
            onSelect = { onUpdateTileConfig(cfg.copy(colorMatchMode = it)) },
        )

        FtOptionRow(
            label = "Upload Format",
            options = UploadFormat.entries,
            selected = cfg.uploadFormat,
            optionLabel = { it.name },
            onSelect = { onUpdateTileConfig(cfg.copy(uploadFormat = it)) },
        )

        FtSwitchRow(
            label = "Strip RGB where alpha == 0",
            description = "Prevents lossy WebP color bleed around transparent edges on upload.",
            checked = cfg.stripTransparentRgb,
            onCheckedChange = { onUpdateTileConfig(cfg.copy(stripTransparentRgb = it)) },
        )
    }
}

private fun downscalePlanForPreview(plan: TilePlan, maxSide: Int): TilePlan {
    val longest = max(plan.outputWidth, plan.outputHeight)
    if (longest <= maxSide) return plan
    val factor = maxSide.toDouble() / longest.toDouble()
    val outW = (plan.outputWidth * factor).roundToInt().coerceAtLeast(1)
    val outH = (plan.outputHeight * factor).roundToInt().coerceAtLeast(1)
    val sx = outW.toDouble() / plan.sourceWidth.coerceAtLeast(1).toDouble()
    val sy = outH.toDouble() / plan.sourceHeight.coerceAtLeast(1).toDouble()
    val scaledTiles = plan.tiles.map { rect ->
        val x0 = (rect.srcX * sx).toInt().coerceIn(0, outW - 1)
        val y0 = (rect.srcY * sy).toInt().coerceIn(0, outH - 1)
        val x1 = ((rect.srcX + rect.srcWidth) * sx).roundToInt().coerceIn(x0 + 1, outW)
        val y1 = ((rect.srcY + rect.srcHeight) * sy).roundToInt().coerceIn(y0 + 1, outH)
        rect.copy(
            targetX = x0,
            targetY = y0,
            targetWidth = x1 - x0,
            targetHeight = y1 - y0,
        )
    }
    return plan.copy(
        outputWidth = outW,
        outputHeight = outH,
        tiles = scaledTiles,
    )
}

private fun tileStatusColor(status: TileStatus): Color = when (status) {
    TileStatus.QUEUED -> FrankenTileColors.Queued
    TileStatus.SUBMITTING, TileStatus.PENDING, TileStatus.DOWNLOADING -> FrankenTileColors.InFlight
    TileStatus.COMPLETED, TileStatus.BLENDED -> FrankenTileColors.Ready
    TileStatus.FAILED -> FrankenTileColors.Failed
    TileStatus.CANCELLED -> FrankenTileColors.Warning
}
