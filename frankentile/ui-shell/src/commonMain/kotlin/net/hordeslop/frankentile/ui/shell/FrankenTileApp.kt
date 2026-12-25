// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.mohamedrejeb.calf.core.LocalPlatformContext
import com.mohamedrejeb.calf.io.getName
import com.mohamedrejeb.calf.io.readByteArray
import com.mohamedrejeb.calf.picker.FilePickerFileType
import com.mohamedrejeb.calf.picker.FilePickerSelectionMode
import com.mohamedrejeb.calf.picker.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import net.hordeslop.frankentile.core.horde.HordeCallException
import net.hordeslop.frankentile.core.horde.HordeModelCompatibility
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.DryRunEstimate
import net.hordeslop.frankentile.core.model.ExportFormat
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.ThemeMode
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TileOverride
import net.hordeslop.frankentile.core.model.UploadFormat
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.core.orchestrator.DefaultJobOrchestrator
import net.hordeslop.frankentile.core.persistence.JobRecord
import net.hordeslop.frankentile.core.persistence.TileCheckpoint
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.feature.editor.EditorScreen
import net.hordeslop.frankentile.feature.editor.EditorUiState
import net.hordeslop.frankentile.feature.history.HistoryScreen
import net.hordeslop.frankentile.feature.history.HistoryUiState
import net.hordeslop.frankentile.feature.settings.SettingsScreen
import net.hordeslop.frankentile.feature.settings.SettingsUiState
import net.hordeslop.frankentile.ui.design.FrankenTileTheme
import net.hordeslop.frankentile.ui.design.formatBytes
import net.hordeslop.frankentile.ui.design.formatDecimal
import net.hordeslop.frankentile.ui.design.formatFrankenTileError

enum class FrankenTileDestination(val label: String) {
    EDITOR("Editor"),
    HISTORY("History"),
    SETTINGS("Settings"),
}

/**
 * Root Compose Multiplatform shell using commonMain navigation across all targets
 * (calf-navigation is intentionally excluded for best-effort iOS reliability).
 */
@Composable
fun FrankenTileApp(
    container: AppContainer = remember { AppContainer() },
    themeMode: ThemeMode? = null,
    systemDark: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val platformContext = LocalPlatformContext.current

    val settings by container.settingsStore.settings.collectAsState(initial = AppSettings())
    val jobs by container.jobRepository.jobs.collectAsState(initial = emptyList())
    val activeJobState by container.jobOrchestrator.activeJobState.collectAsState()

    var destination by remember { mutableStateOf(FrankenTileDestination.EDITOR) }
    var activeJobId by remember { mutableStateOf<JobId?>(null) }
    var nextSeq by remember { mutableLongStateOf(1L) }
    var outputReloadTick by remember { mutableIntStateOf(0) }

    var sourcePreview by remember { mutableStateOf<RawPixelImage?>(null) }
    var outputPreview by remember { mutableStateOf<RawPixelImage?>(null) }
    var availableModels by remember { mutableStateOf<List<HordeModelInfo>>(emptyList()) }
    var isLoadingModels by remember { mutableStateOf(false) }
    var dryRunEstimate by remember { mutableStateOf<DryRunEstimate?>(null) }

    var editorBusy by remember { mutableStateOf(false) }
    var editorStatus by remember { mutableStateOf<String?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }

    var historyQuota by remember { mutableStateOf<UserQuota?>(null) }
    var historyRefreshing by remember { mutableStateOf(false) }
    var historyStatus by remember { mutableStateOf<String?>(null) }
    var historyError by remember { mutableStateOf<String?>(null) }

    var storedApiKey by remember { mutableStateOf("") }
    var hasStoredApiKey by remember { mutableStateOf(false) }
    var settingsQuota by remember { mutableStateOf<UserQuota?>(null) }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var settingsVerifying by remember { mutableStateOf(false) }
    var apiKeyStatus by remember { mutableStateOf<String?>(null) }
    var apiKeyError by remember { mutableStateOf<String?>(null) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var settingsStatus by remember { mutableStateOf<String?>(null) }
    var settingsError by remember { mutableStateOf<String?>(null) }

    fun readableError(t: Throwable): String {
        val hordeErr = (t as? HordeCallException)?.error
        return if (hordeErr != null) formatFrankenTileError(hordeErr) else (t.message ?: "Unexpected error.")
    }

    suspend fun validateAndSaveApiKey(rawKey: String, saveIfValid: Boolean = true) {
        if (settingsVerifying) return
        settingsVerifying = true
        settingsError = null
        settingsStatus = null
        apiKeyError = null
        apiKeyStatus = null
        val trimmed = rawKey.trim()
        val lookupKey = trimmed.ifEmpty { AppSettings.ANONYMOUS_API_KEY }
        container.hordeClient.findUser(apiKey = lookupKey)
            .onSuccess { quota ->
                settingsQuota = quota
                historyQuota = quota
                if (saveIfValid) {
                    if (trimmed.isEmpty()) {
                        container.secureKeyStore.clearApiKey()
                        storedApiKey = ""
                        hasStoredApiKey = false
                    } else {
                        container.secureKeyStore.writeApiKey(trimmed)
                        storedApiKey = trimmed
                        hasStoredApiKey = true
                    }
                }
                val name = quota.username?.takeIf { it.isNotBlank() } ?: "Anonymous#0"
                val summary = "Validated $name (${formatDecimal(quota.kudos, 1)} kudos)."
                apiKeyStatus = summary
                settingsStatus = summary
            }
            .onFailure { err ->
                settingsQuota = null
                val msg = readableError(err)
                apiKeyError = msg
                settingsError = msg
            }
        settingsVerifying = false
    }

    // Keep synchronous settings cache in sync for KtorHordeClient providers.
    LaunchedEffect(settings) {
        container.cacheSettingsSnapshot(settings)
    }

    // Load initial key presence, validate stored key if present, and measure cache size.
    LaunchedEffect(container) {
        val loadedKey = container.secureKeyStore.readApiKey().orEmpty()
        storedApiKey = loadedKey
        hasStoredApiKey = loadedKey.isNotBlank()
        cacheBytes = container.artifactCache.totalBytes()
        if (loadedKey.isNotBlank()) {
            validateAndSaveApiKey(loadedKey, saveIfValid = false)
        }
    }

    LaunchedEffect(jobs, activeJobId) {
        if (activeJobId == null && jobs.isNotEmpty()) {
            activeJobId = jobs.first().id
        } else if (activeJobId != null && jobs.none { it.id == activeJobId }) {
            activeJobId = jobs.firstOrNull()?.id
        }
    }

    val activeJob: JobRecord? = remember(jobs, activeJobId) {
        activeJobId?.let { id -> jobs.firstOrNull { it.id == id } }
    }

    // Decode source preview only when switching jobs and we haven't already decoded it.
    var loadedSourceJobId by remember { mutableStateOf<JobId?>(null) }
    LaunchedEffect(activeJob?.id, activeJob?.sourceBlobKey) {
        val job = activeJob
        if (job == null) {
            loadedSourceJobId = null
            sourcePreview = null
            outputPreview = null
            return@LaunchedEffect
        }
        if (loadedSourceJobId == job.id && sourcePreview != null) return@LaunchedEffect
        sourcePreview = try {
            container.artifactCache.getBlob(job.sourceBlobKey)?.let { container.imageCodec.decodeRgba(it) }
                .also { loadedSourceJobId = job.id }
        } catch (t: Throwable) {
            editorError = "Could not decode source preview: ${t.message}"
            null
        }
    }

    // Reload output preview only when switching jobs or explicitly after stitch/completion.
    LaunchedEffect(activeJob?.id, outputReloadTick) {
        val job = activeJob ?: return@LaunchedEffect
        outputPreview = try {
            val outKey = DefaultJobOrchestrator.jobOutputBlobKey(job.id)
            container.artifactCache.getBlob(outKey)?.let { container.imageCodec.decodeRgba(it) }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun effectiveApiKey(overrideDraft: String? = null): String {
        val candidate = overrideDraft?.trim()?.takeIf { it.isNotEmpty() }
            ?: container.secureKeyStore.readApiKey()?.trim()?.takeIf { it.isNotEmpty() }
        return candidate ?: AppSettings.ANONYMOUS_API_KEY
    }

    suspend fun loadImageModels(forceRefresh: Boolean) {
        if (isLoadingModels) return
        isLoadingModels = true
        editorError = null
        editorStatus = "Fetching i2i models from AI Horde & models.aihorde.net…"
        try {
            container.hordeClient.fetchImageModels(forceRefresh = forceRefresh)
                .onSuccess { models ->
                    availableModels = models
                    val i2iCount = HordeModelCompatibility.filterImg2ImgSupported(models).size
                    val hiddenCount = models.size - i2iCount
                    editorStatus = if (hiddenCount > 0) {
                        "Loaded $i2iCount i2i-compatible model(s) ($hiddenCount non-i2i hidden)."
                    } else {
                        "Loaded $i2iCount i2i-compatible model(s)."
                    }
                }
                .onFailure { err ->
                    editorError = readableError(err)
                    editorStatus = null
                }
        } finally {
            isLoadingModels = false
        }
    }

    val isImg2ImgMode = activeJob?.mode is UpscaleModeConfig.Img2Img
    LaunchedEffect(isImg2ImgMode) {
        if (isImg2ImgMode && availableModels.isEmpty() && !isLoadingModels) {
            loadImageModels(forceRefresh = false)
        }
    }

    suspend fun refreshCacheBytes() {
        cacheBytes = try {
            container.artifactCache.totalBytes()
        } catch (_: Throwable) {
            0L
        }
    }

    suspend fun createJobFromImageBytes(
        bytes: ByteArray,
        title: String,
        predecoded: RawPixelImage? = null,
    ) {
        editorBusy = true
        editorError = null
        editorStatus = "Decoding image…"
        dryRunEstimate = null
        try {
            val decoded = predecoded ?: container.imageCodec.decodeRgba(bytes)
            val now = container.clock.nowEpochMillis()
            val id = JobId("job-$now-${nextSeq++}")
            val sourceKey = "job/${id.value}/source.bin"
            container.artifactCache.putBlob(sourceKey, bytes)

            val mode = UpscaleModeConfig.Alchemist()
            val tileConfig = settings.defaultTileConfig.copy(scaleFactor = mode.scaleFactor)
            val plan = container.tilePlanner.plan(
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
                config = tileConfig,
                mode = mode,
            )
            val checkpoints = plan.tiles.associate { rect ->
                rect.id.value to TileCheckpoint(tileId = rect.id)
            }
            val record = JobRecord(
                id = id,
                title = title,
                status = JobStatus.IDLE,
                mode = mode,
                plan = plan,
                sourceBlobKey = sourceKey,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
                tiles = checkpoints,
            )
            container.jobRepository.upsert(record)
            sourcePreview = decoded
            outputPreview = null
            loadedSourceJobId = id
            activeJobId = id
            destination = FrankenTileDestination.EDITOR
            editorStatus = "Loaded $title (${decoded.width}×${decoded.height}, ${plan.totalTiles} tile(s))."
            refreshCacheBytes()
        } catch (t: Throwable) {
            editorError = "Failed to open image: ${t.message ?: "Unknown error"}"
            editorStatus = null
        } finally {
            editorBusy = false
        }
    }

    val imagePicker = rememberFilePickerLauncher(
        type = FilePickerFileType.Image,
        selectionMode = FilePickerSelectionMode.Single,
        onResult = { files ->
            val file = files.firstOrNull() ?: return@rememberFilePickerLauncher
            scope.launch {
                try {
                    val bytes = file.readByteArray(platformContext)
                    val name = file.getName(platformContext)?.takeIf { it.isNotBlank() } ?: "image.png"
                    createJobFromImageBytes(bytes = bytes, title = name)
                } catch (t: Throwable) {
                    editorError = "Could not read selected file: ${t.message ?: "Unknown error"}"
                }
            }
        },
    )

    val loadSyntheticSample: () -> Unit = {
        scope.launch {
            editorBusy = true
            editorError = null
            editorStatus = "Generating 640×480 synthetic test sample…"
            try {
                val sample = container.syntheticSampleGenerator.generate(width = 640, height = 480)
                val pngBytes = container.imageCodec.encode(sample, UploadFormat.PNG, 100)
                createJobFromImageBytes(
                    bytes = pngBytes,
                    title = "synthetic-sample-640x480.png",
                    predecoded = sample,
                )
            } catch (t: Throwable) {
                editorError = "Failed to generate synthetic sample: ${t.message}"
                editorStatus = null
                editorBusy = false
            }
        }
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val effectiveTheme = themeMode ?: settings.themeMode
    FrankenTileTheme(themeMode = effectiveTheme, systemDark = systemDark) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    })
                },
            color = MaterialTheme.colorScheme.background,
        ) {
            FrankenTileNavigationShell(
                destination = destination,
                layoutMode = settings.navigationLayoutMode,
                hasStoredApiKey = hasStoredApiKey,
                verifiedQuota = settingsQuota,
                isVerifyingApiKey = settingsVerifying,
                onSelectDestination = { destination = it },
                onSelectLayoutMode = { mode ->
                    scope.launch {
                        container.settingsStore.update { it.copy(navigationLayoutMode = mode) }
                    }
                },
                onOpenApiKeyDialog = { showApiKeyDialog = true },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            })
                        },
                ) {
                when (destination) {
                    FrankenTileDestination.EDITOR -> EditorScreen(
                        state = EditorUiState(
                            activeJob = activeJob,
                            sourcePreview = sourcePreview,
                            outputPreview = outputPreview,
                            activeJobState = activeJobState,
                            availableModels = availableModels,
                            isLoadingModels = isLoadingModels,
                            dryRunEstimate = dryRunEstimate,
                            isBusy = editorBusy,
                            statusMessage = editorStatus,
                            errorMessage = editorError,
                        ),
                        onPickImage = { imagePicker.launch() },
                        onLoadSyntheticSample = loadSyntheticSample,
                        onUpdateJobConfig = { mode, tileConfig ->
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorError = null
                                try {
                                    val safeConfig = tileConfig.copy(scaleFactor = mode.scaleFactor)
                                    val plan = container.tilePlanner.plan(
                                        sourceWidth = current.plan.sourceWidth,
                                        sourceHeight = current.plan.sourceHeight,
                                        config = safeConfig,
                                        mode = mode,
                                    )
                                    val nextTiles = plan.tiles.associate { rect ->
                                        rect.id.value to (current.tiles[rect.id.value] ?: TileCheckpoint(tileId = rect.id))
                                    }
                                    val updated = current.copy(
                                        mode = mode,
                                        plan = plan,
                                        tiles = nextTiles,
                                        updatedAtEpochMs = container.clock.nowEpochMillis(),
                                    )
                                    container.jobRepository.upsert(updated)
                                    dryRunEstimate = null
                                } catch (t: Throwable) {
                                    editorError = "Invalid tile configuration: ${t.message}"
                                }
                            }
                        },
                        onStartUpscale = {
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorError = null
                                editorStatus = "Starting upscale…"
                                try {
                                    container.jobOrchestrator.startJob(current.id)
                                    outputReloadTick++
                                } catch (t: Throwable) {
                                    editorError = readableError(t)
                                } finally {
                                    editorStatus = null
                                    refreshCacheBytes()
                                }
                            }
                        },
                        onPause = {
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                container.jobOrchestrator.pauseJob(current.id)
                                editorStatus = "Job paused. In-flight AI Horde tasks were kept alive."
                            }
                        },
                        onResume = {
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorError = null
                                editorStatus = "Resuming job…"
                                try {
                                    container.jobOrchestrator.resumeJob(current.id)
                                    outputReloadTick++
                                } catch (t: Throwable) {
                                    editorError = readableError(t)
                                } finally {
                                    editorStatus = null
                                    refreshCacheBytes()
                                }
                            }
                        },
                        onCancel = {
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                container.jobOrchestrator.cancelJob(current.id)
                                editorStatus = "Job cancelled. Any partial results returned by AI Horde were saved."
                                refreshCacheBytes()
                            }
                        },
                        onReStitchOffline = {
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorBusy = true
                                editorError = null
                                editorStatus = "Re-stitching cached tiles offline…"
                                try {
                                    container.jobOrchestrator.reStitchOffline(current.id, current.plan.config)
                                    outputReloadTick++
                                    editorStatus = "Offline re-stitch complete."
                                    refreshCacheBytes()
                                } catch (t: Throwable) {
                                    editorError = "Re-stitch failed: ${t.message}"
                                    editorStatus = null
                                } finally {
                                    editorBusy = false
                                }
                            }
                        },
                        onTestTile = { tileId: TileId, override: TileOverride? ->
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorError = null
                                editorStatus = "Testing tile ${tileId.value}…"
                                try {
                                    container.jobOrchestrator.testSingleTile(current.id, tileId, override)
                                    outputReloadTick++
                                } catch (t: Throwable) {
                                    editorError = readableError(t)
                                } finally {
                                    editorStatus = null
                                    refreshCacheBytes()
                                }
                            }
                        },
                        onRetryTile = { tileId: TileId, override: TileOverride? ->
                            val current = activeJob ?: return@EditorScreen
                            scope.launch {
                                editorError = null
                                editorStatus = "Retrying tile ${tileId.value}…"
                                try {
                                    container.jobOrchestrator.retryTile(current.id, tileId, override)
                                    outputReloadTick++
                                } catch (t: Throwable) {
                                    editorError = readableError(t)
                                } finally {
                                    editorStatus = null
                                    refreshCacheBytes()
                                }
                            }
                        },
                        onEstimateCost = { i2iMode, tileConfig ->
                            scope.launch {
                                editorError = null
                                editorStatus = "Estimating kudos via dry_run…"
                                val sampleTile = activeJob?.plan?.tiles?.firstOrNull()
                                val result = container.hordeClient.estimateI2iCost(
                                    apiKey = effectiveApiKey(),
                                    width = sampleTile?.effectiveRequestWidth ?: tileConfig.tileSize,
                                    height = sampleTile?.effectiveRequestHeight ?: tileConfig.tileSize,
                                    mode = i2iMode,
                                )
                                result.onSuccess {
                                    dryRunEstimate = it
                                    editorStatus = null
                                }.onFailure { err ->
                                    editorError = readableError(err)
                                    editorStatus = null
                                }
                            }
                        },
                        onFetchModels = {
                            scope.launch {
                                loadImageModels(forceRefresh = true)
                            }
                        },
                        onExportOutput = {
                            val current = activeJob ?: return@EditorScreen
                            val preview = outputPreview ?: return@EditorScreen
                            scope.launch {
                                editorBusy = true
                                editorError = null
                                try {
                                    val exportCfg = settings.defaultExportConfig
                                    val sourceFmt = current.plan.config.uploadFormat
                                    val encoded = container.imageCodec.encodeExport(preview, exportCfg, sourceFmt)
                                    val resolvedFmt = when (exportCfg.format) {
                                        ExportFormat.MATCH_SOURCE -> sourceFmt
                                        ExportFormat.WEBP -> UploadFormat.WEBP
                                        ExportFormat.PNG -> UploadFormat.PNG
                                        ExportFormat.JPEG -> UploadFormat.JPEG
                                    }
                                    val ext = when (resolvedFmt) {
                                        UploadFormat.PNG -> "png"
                                        UploadFormat.JPEG -> "jpg"
                                        UploadFormat.WEBP -> "webp"
                                    }
                                    val mime = when (resolvedFmt) {
                                        UploadFormat.PNG -> "image/png"
                                        UploadFormat.JPEG -> "image/jpeg"
                                        UploadFormat.WEBP -> "image/webp"
                                    }
                                    val base = current.title.substringBeforeLast('.').ifBlank { "frankentile" }
                                    container.fileBridge.saveImage(encoded, "$base-upscaled.$ext", mime)
                                        .onSuccess { savedAt ->
                                            editorStatus = "Exported to $savedAt"
                                        }
                                        .onFailure { err ->
                                            editorError = "Export failed: ${err.message}"
                                        }
                                } catch (t: Throwable) {
                                    editorError = "Export failed: ${t.message}"
                                } finally {
                                    editorBusy = false
                                }
                            }
                        },
                    )

                    FrankenTileDestination.HISTORY -> HistoryScreen(
                        state = HistoryUiState(
                            jobs = jobs,
                            activeQuota = historyQuota,
                            isRefreshingAccount = historyRefreshing,
                            statusMessage = historyStatus,
                            errorMessage = historyError,
                        ),
                        onRefreshAccount = {
                            scope.launch {
                                historyRefreshing = true
                                historyError = null
                                historyStatus = null
                                container.hordeClient.findUser(
                                    apiKey = effectiveApiKey(),
                                    fieldsOnly = "username,kudos,concurrency,active_generations",
                                ).onSuccess { quota ->
                                    historyQuota = quota
                                    settingsQuota = quota
                                    historyStatus = "Account status refreshed."
                                }.onFailure { err ->
                                    historyError = readableError(err)
                                }
                                historyRefreshing = false
                            }
                        },
                        onOpenJob = { jobId ->
                            activeJobId = jobId
                            destination = FrankenTileDestination.EDITOR
                        },
                        onResumeJob = { jobId ->
                            activeJobId = jobId
                            destination = FrankenTileDestination.EDITOR
                            scope.launch {
                                container.jobOrchestrator.resumeJob(jobId)
                                refreshCacheBytes()
                            }
                        },
                        onReconcileJob = { jobId ->
                            scope.launch {
                                historyError = null
                                container.jobOrchestrator.reconcileActiveGenerations(jobId)
                                historyStatus = "Reconciled job $jobId against account active_generations."
                            }
                        },
                        onDeleteJob = { jobId ->
                            scope.launch {
                                val job = jobs.firstOrNull { it.id == jobId }
                                container.jobRepository.delete(jobId)
                                if (job != null) {
                                    container.artifactCache.deleteBlob(job.sourceBlobKey)
                                    container.artifactCache.deleteBlob(DefaultJobOrchestrator.jobOutputBlobKey(jobId))
                                    job.tiles.values.forEach { cp ->
                                        cp.resultBlobKey?.let { key -> container.artifactCache.deleteBlob(key) }
                                    }
                                }
                                refreshCacheBytes()
                                historyStatus = "Deleted job ${jobId.value}."
                            }
                        },
                    )

                    FrankenTileDestination.SETTINGS -> SettingsScreen(
                        state = SettingsUiState(
                            settings = settings,
                            apiKeyInput = storedApiKey,
                            hasStoredApiKey = hasStoredApiKey,
                            verifiedQuota = settingsQuota,
                            cacheBytes = cacheBytes,
                            isVerifying = settingsVerifying,
                            apiKeyStatusMessage = apiKeyStatus,
                            apiKeyErrorMessage = apiKeyError,
                            statusMessage = settingsStatus,
                            errorMessage = settingsError,
                        ),
                        onValidateAndSaveApiKey = { rawKey ->
                            scope.launch {
                                validateAndSaveApiKey(rawKey, saveIfValid = true)
                            }
                        },
                        onSaveApiKey = { rawKey ->
                            scope.launch {
                                settingsError = null
                                apiKeyError = null
                                val trimmed = rawKey.trim()
                                if (trimmed.isEmpty()) {
                                    container.secureKeyStore.clearApiKey()
                                    storedApiKey = ""
                                    hasStoredApiKey = false
                                    settingsQuota = null
                                    val msg = "Cleared API key. Using anonymous access (0000000000)."
                                    apiKeyStatus = msg
                                    settingsStatus = msg
                                } else {
                                    container.secureKeyStore.writeApiKey(trimmed)
                                    storedApiKey = trimmed
                                    hasStoredApiKey = true
                                    settingsQuota = null
                                    val msg = "Saved API key locally (not yet validated)."
                                    apiKeyStatus = msg
                                    settingsStatus = msg
                                }
                            }
                        },
                        onClearApiKey = {
                            scope.launch {
                                container.secureKeyStore.clearApiKey()
                                storedApiKey = ""
                                hasStoredApiKey = false
                                validateAndSaveApiKey("", saveIfValid = false)
                            }
                        },
                        onSaveBaseUrl = { rawUrl ->
                            scope.launch {
                                settingsError = null
                                container.endpointValidator.validate(rawUrl)
                                    .onSuccess { validated ->
                                        container.settingsStore.update { it.copy(hordeBaseUrl = validated) }
                                        settingsStatus = "Endpoint saved: $validated"
                                    }
                                    .onFailure { err ->
                                        settingsError = readableError(err)
                                    }
                            }
                        },
                        onUpdateSettings = { transform ->
                            scope.launch {
                                settingsError = null
                                container.settingsStore.update(transform)
                            }
                        },
                        onRefreshCacheSize = {
                            scope.launch {
                                refreshCacheBytes()
                                settingsStatus = "Cache size: ${formatBytes(cacheBytes)}"
                            }
                        },
                        onPurgeUnusedCache = {
                            scope.launch {
                                val referenced = buildSet {
                                    jobs.forEach { job ->
                                        add(job.sourceBlobKey)
                                        add(DefaultJobOrchestrator.jobOutputBlobKey(job.id))
                                        job.thumbnailBlobKey?.let(::add)
                                        job.tiles.values.forEach { cp -> cp.resultBlobKey?.let(::add) }
                                    }
                                }
                                val freed = container.artifactCache.purgeUnused(referenced)
                                refreshCacheBytes()
                                settingsStatus = "Purged ${formatBytes(freed)} of unused cached blobs."
                            }
                        },
                        onClearAllCache = {
                            scope.launch {
                                container.artifactCache.clearAll()
                                refreshCacheBytes()
                                settingsStatus = "Cleared all cached blobs."
                            }
                        },
                    )
                }
            }
        }
    }

        if (showApiKeyDialog) {
            ApiKeyDialog(
                initialKey = storedApiKey,
                hasStoredApiKey = hasStoredApiKey,
                verifiedQuota = settingsQuota,
                isVerifying = settingsVerifying,
                statusMessage = apiKeyStatus,
                errorMessage = apiKeyError,
                onValidateAndSave = { rawKey ->
                    scope.launch {
                        validateAndSaveApiKey(rawKey, saveIfValid = true)
                    }
                },
                onUseAnonymous = {
                    scope.launch {
                        container.secureKeyStore.clearApiKey()
                        storedApiKey = ""
                        hasStoredApiKey = false
                        validateAndSaveApiKey("", saveIfValid = false)
                    }
                },
                onDismiss = { showApiKeyDialog = false },
            )
        }
    }
}
