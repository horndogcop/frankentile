// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.orchestrator

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.yield
import net.hordeslop.frankentile.core.horde.HordeCallException
import net.hordeslop.frankentile.core.horde.HordeClient
import net.hordeslop.frankentile.core.horde.InterrogationResult
import net.hordeslop.frankentile.core.imaging.DefaultEdgePadder
import net.hordeslop.frankentile.core.imaging.DefaultStreamingStitcher
import net.hordeslop.frankentile.core.imaging.DefaultTilePlanner
import net.hordeslop.frankentile.core.imaging.DefaultTransparentPixelStripper
import net.hordeslop.frankentile.core.imaging.EdgePadder
import net.hordeslop.frankentile.core.imaging.StreamingStitcher
import net.hordeslop.frankentile.core.imaging.TilePlanner
import net.hordeslop.frankentile.core.imaging.TransparentPixelStripper
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.FrankenTileError
import net.hordeslop.frankentile.core.model.HordeTaskId
import net.hordeslop.frankentile.core.model.InterrogationState
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TileOverride
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UploadFormat
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.toReadableMessage
import net.hordeslop.frankentile.core.persistence.ArtifactCache
import net.hordeslop.frankentile.core.persistence.JobRecord
import net.hordeslop.frankentile.core.persistence.JobRepository
import net.hordeslop.frankentile.core.persistence.SettingsStore
import net.hordeslop.frankentile.core.persistence.TileCheckpoint
import net.hordeslop.frankentile.core.platform.BackgroundGuard
import net.hordeslop.frankentile.core.platform.FrankenTileBase64
import net.hordeslop.frankentile.core.platform.ImageCodec
import net.hordeslop.frankentile.core.platform.KeepAwake
import net.hordeslop.frankentile.core.platform.PlatformClock
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.core.platform.SecureKeyStore
import kotlin.math.min

/**
 * Bounded, checkpoint-persisting [JobOrchestrator] driving AI Horde v2 Alchemist and img2img
 * tile workflows with distinct Pause (keeps Horde tasks alive) and Cancel (sends DELETE and
 * preserves partial results) controls.
 */
class DefaultJobOrchestrator(
    private val hordeClient: HordeClient,
    private val jobRepository: JobRepository,
    private val settingsStore: SettingsStore,
    private val artifactCache: ArtifactCache,
    private val secureKeyStore: SecureKeyStore,
    private val imageCodec: ImageCodec,
    private val backgroundGuard: BackgroundGuard,
    private val keepAwake: KeepAwake,
    private val clock: PlatformClock,
    private val edgePadder: EdgePadder = DefaultEdgePadder(),
    private val transparentStripper: TransparentPixelStripper = DefaultTransparentPixelStripper(),
    private val stitcher: StreamingStitcher = DefaultStreamingStitcher(),
    private val tilePlanner: TilePlanner = DefaultTilePlanner(),
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val parentScope: CoroutineScope? = null,
) : JobOrchestrator {

    private val _activeJobState = MutableStateFlow(ActiveJobState())
    override val activeJobState: StateFlow<ActiveJobState> = _activeJobState.asStateFlow()

    private val stateMutex = Mutex()
    private val pausedJobIds = mutableSetOf<JobId>()
    private val cancelledJobIds = mutableSetOf<JobId>()
    private var activeRunJob: Job? = null

    override suspend fun startJob(jobId: JobId) {
        runTiles(jobId = jobId, targetTileIds = null)
    }

    override suspend fun resumeJob(jobId: JobId) {
        stateMutex.withLock {
            pausedJobIds.remove(jobId)
            cancelledJobIds.remove(jobId)
        }
        runTiles(jobId = jobId, targetTileIds = null)
    }

    override suspend fun pauseJob(jobId: JobId) {
        stateMutex.withLock {
            pausedJobIds.add(jobId)
            activeRunJob?.cancel()
        }
        val record = jobRepository.getById(jobId) ?: return
        val updated = record.copy(status = JobStatus.PAUSED, updatedAtEpochMs = clock.nowEpochMillis())
        jobRepository.upsert(updated)
        publishState(updated, lastError = null)
        backgroundGuard.endActiveJob()
        keepAwake.setEnabled(false)
    }

    override suspend fun cancelJob(jobId: JobId) {
        stateMutex.withLock {
            cancelledJobIds.add(jobId)
            pausedJobIds.remove(jobId)
            activeRunJob?.cancel()
        }
        val record = jobRepository.getById(jobId) ?: return
        val updatedTiles = LinkedHashMap(record.tiles)

        for (tile in record.plan.tiles) {
            val cp = updatedTiles[tile.id.value] ?: continue
            val taskId = cp.hordeTaskId
            if (taskId != null && cp.status in ACTIVE_REMOTE_STATUSES) {
                when (val mode = record.mode) {
                    is UpscaleModeConfig.Alchemist -> {
                        val partial = hordeClient.cancelInterrogation(taskId).getOrNull()
                        val partialRef = partial?.let { extractAlchemistImage(it, mode, cp.override) }
                        if (partialRef != null) {
                            val bytes = fetchResultBytes(partialRef).getOrNull()
                            if (bytes != null) {
                                val blobKey = tileResultBlobKey(jobId, tile.id)
                                artifactCache.putBlob(blobKey, bytes)
                                updatedTiles[tile.id.value] = cp.copy(
                                    status = TileStatus.COMPLETED,
                                    resultBlobKey = blobKey,
                                    lastError = null,
                                )
                                continue
                            }
                        }
                    }
                    is UpscaleModeConfig.Img2Img -> {
                        val partials = hordeClient.cancelGeneration(taskId).getOrNull().orEmpty()
                        val first = partials.firstOrNull()
                        if (first != null) {
                            val bytes = fetchResultBytes(first.imageUrlOrBase64).getOrNull()
                            if (bytes != null) {
                                val blobKey = tileResultBlobKey(jobId, tile.id)
                                artifactCache.putBlob(blobKey, bytes)
                                updatedTiles[tile.id.value] = cp.copy(
                                    status = TileStatus.COMPLETED,
                                    resultBlobKey = blobKey,
                                    workerName = first.workerName,
                                    lastError = null,
                                )
                                continue
                            }
                        }
                    }
                }
                updatedTiles[tile.id.value] = cp.copy(status = TileStatus.CANCELLED)
            } else if (cp.status == TileStatus.QUEUED || cp.status == TileStatus.SUBMITTING) {
                updatedTiles[tile.id.value] = cp.copy(status = TileStatus.CANCELLED)
            }
        }

        val updated = record.copy(
            status = JobStatus.CANCELLED,
            updatedAtEpochMs = clock.nowEpochMillis(),
            tiles = updatedTiles,
        )
        jobRepository.upsert(updated)
        publishState(updated, lastError = FrankenTileError.Cancelled)
        backgroundGuard.endActiveJob()
        keepAwake.setEnabled(false)
    }

    override suspend fun testSingleTile(jobId: JobId, tileId: TileId, override: TileOverride?) {
        applyTileReset(jobId, tileId, override)
        runTiles(jobId = jobId, targetTileIds = setOf(tileId))
    }

    override suspend fun retryTile(jobId: JobId, tileId: TileId, override: TileOverride?) {
        applyTileReset(jobId, tileId, override)
        runTiles(jobId = jobId, targetTileIds = setOf(tileId))
    }

    override suspend fun reStitchOffline(jobId: JobId, updatedConfig: TileConfig) {
        val record = jobRepository.getById(jobId) ?: return
        val newPlan = tilePlanner.plan(
            sourceWidth = record.plan.sourceWidth,
            sourceHeight = record.plan.sourceHeight,
            config = updatedConfig,
            mode = record.mode,
        )
        val updated = record.copy(plan = newPlan, updatedAtEpochMs = clock.nowEpochMillis())
        jobRepository.upsert(updated)

        val sourceBytes = artifactCache.getBlob(record.sourceBlobKey)
        val sourceImage = sourceBytes?.let { imageCodec.decodeRgba(it) }
        val completedMap = updated.tiles.filterValues { it.resultBlobKey != null }
        if (completedMap.isEmpty()) {
            publishState(updated, lastError = null)
            return
        }

        val stitched = stitcher.stitch(
            plan = newPlan,
            tileProvider = { tile ->
                val blobKey = updated.tiles[tile.id.value]?.resultBlobKey
                    ?: error("Missing cached tile blob for ${tile.id.value}")
                val bytes = artifactCache.getBlob(blobKey)
                    ?: error("Blob not found for ${tile.id.value}")
                imageCodec.decodeRgba(bytes)
            },
            sourceReference = sourceImage,
        )
        val outputBytes = imageCodec.encode(stitched, updatedConfig.uploadFormat, updatedConfig.uploadQuality)
        artifactCache.putBlob(jobOutputBlobKey(jobId), outputBytes)

        val newTiles = LinkedHashMap(updated.tiles)
        for ((k, cp) in newTiles) {
            if (cp.resultBlobKey != null && (cp.status == TileStatus.COMPLETED || cp.status == TileStatus.BLENDED)) {
                newTiles[k] = cp.copy(status = TileStatus.BLENDED)
            }
        }
        val finalRecord = updated.copy(tiles = newTiles, updatedAtEpochMs = clock.nowEpochMillis())
        jobRepository.upsert(finalRecord)
        publishState(finalRecord, lastError = null)
    }

    override suspend fun reconcileActiveGenerations(jobId: JobId) {
        val record = jobRepository.getById(jobId) ?: return
        val apiKey = effectiveApiKey()
        val quota = hordeClient.findUser(apiKey, fieldsOnly = "kudos,concurrency,active_generations")
            .getOrElse { err ->
                publishState(record, lastError = unwrapError(err))
                return
            }

        val liveIds = (quota.activeGenerations.image + quota.activeGenerations.alchemy).toSet()
        val updatedTiles = LinkedHashMap(record.tiles)
        var changed = false
        for ((key, cp) in updatedTiles) {
            val taskId = cp.hordeTaskId
            if (taskId != null && cp.status == TileStatus.PENDING && taskId.value !in liveIds) {
                updatedTiles[key] = cp.copy(
                    status = TileStatus.FAILED,
                    lastError = "Task no longer reported in account active_generations (may have expired or finished).",
                )
                changed = true
            }
        }
        val updated = if (changed) {
            record.copy(tiles = updatedTiles, updatedAtEpochMs = clock.nowEpochMillis()).also {
                jobRepository.upsert(it)
            }
        } else {
            record
        }
        publishState(updated, lastError = null)
    }

    private suspend fun applyTileReset(jobId: JobId, tileId: TileId, override: TileOverride?) {
        val record = jobRepository.getById(jobId) ?: return
        val updatedTiles = LinkedHashMap(record.tiles)
        val existing = updatedTiles[tileId.value] ?: TileCheckpoint(tileId = tileId)
        updatedTiles[tileId.value] = existing.copy(
            status = TileStatus.QUEUED,
            attempts = 0,
            hordeTaskId = null,
            lastError = null,
            override = override ?: existing.override,
        )
        jobRepository.upsert(
            record.copy(
                tiles = updatedTiles,
                updatedAtEpochMs = clock.nowEpochMillis(),
            ),
        )
    }

    private suspend fun runTiles(jobId: JobId, targetTileIds: Set<TileId>?) {
        val initial = jobRepository.getById(jobId) ?: return
        val settings = settingsStore.get()
        val apiKey = effectiveApiKey()

        stateMutex.withLock {
            pausedJobIds.remove(jobId)
            cancelledJobIds.remove(jobId)
        }

        val sourceBytes = artifactCache.getBlob(initial.sourceBlobKey)
        if (sourceBytes == null) {
            val failed = initial.copy(status = JobStatus.FAILED, updatedAtEpochMs = clock.nowEpochMillis())
            jobRepository.upsert(failed)
            publishState(failed, lastError = FrankenTileError.DecodeFailed)
            return
        }
        val decodedSource = try {
            imageCodec.decodeRgba(sourceBytes)
        } catch (_: Throwable) {
            val failed = initial.copy(status = JobStatus.FAILED, updatedAtEpochMs = clock.nowEpochMillis())
            jobRepository.upsert(failed)
            publishState(failed, lastError = FrankenTileError.DecodeFailed)
            return
        }

        val preparedSource = if (initial.plan.config.stripTransparentRgb) {
            yield()
            transparentStripper.stripHiddenRgb(decodedSource)
        } else {
            decodedSource
        }

        val tileMap = LinkedHashMap(initial.tiles)
        for (rect in initial.plan.tiles) {
            val existing = tileMap[rect.id.value]
            if (existing == null) {
                tileMap[rect.id.value] = TileCheckpoint(tileId = rect.id)
            } else if ((targetTileIds == null || rect.id in targetTileIds) &&
                (existing.status == TileStatus.FAILED || existing.status == TileStatus.CANCELLED)
            ) {
                tileMap[rect.id.value] = existing.copy(
                    status = TileStatus.QUEUED,
                    attempts = 0,
                    hordeTaskId = null,
                    lastError = null,
                )
            }
        }
        var currentRecord = initial.copy(
            status = JobStatus.RUNNING,
            updatedAtEpochMs = clock.nowEpochMillis(),
            tiles = tileMap,
        )
        jobRepository.upsert(currentRecord)
        publishState(currentRecord, lastError = null)

        backgroundGuard.beginActiveJob(currentRecord.title, 0f)
        if (settings.keepScreenAwake) keepAwake.setEnabled(true)

        val recordMutex = Mutex()
        val semaphore = Semaphore(settings.maxConcurrentTiles.coerceAtLeast(1))
        var lastError: FrankenTileError? = null

        val tilesToRun = currentRecord.plan.tiles.filter { rect ->
            val cp = currentRecord.tiles[rect.id.value]
            val matchesTarget = targetTileIds == null || rect.id in targetTileIds
            matchesTarget && cp != null && cp.status !in DONE_STATUSES
        }

        try {
            coroutineScope {
                stateMutex.withLock {
                    activeRunJob = coroutineContext[Job]
                }
                tilesToRun.map { rect ->
                    async {
                        semaphore.withPermit {
                            if (isInterrupted(jobId)) return@withPermit
                            val outcome = executeTileWithRetry(
                                jobId = jobId,
                                recordSnapshot = { recordMutex.withLock { currentRecord } },
                                rect = rect,
                                preparedSource = preparedSource,
                                apiKey = apiKey,
                                settings = settings,
                                onCheckpoint = { updatedCp, error ->
                                    recordMutex.withLock {
                                        val nextTiles = LinkedHashMap(currentRecord.tiles)
                                        nextTiles[rect.id.value] = updatedCp
                                        currentRecord = currentRecord.copy(
                                            tiles = nextTiles,
                                            updatedAtEpochMs = clock.nowEpochMillis(),
                                        )
                                        if (error != null) lastError = error
                                        jobRepository.upsert(currentRecord)
                                        publishState(currentRecord, lastError = lastError)
                                        val done = currentRecord.tiles.values.count { it.status in DONE_STATUSES }
                                        val total = currentRecord.plan.totalTiles.coerceAtLeast(1)
                                        backgroundGuard.updateProgress(
                                            done.toFloat() / total.toFloat(),
                                            "$done / $total tiles",
                                        )
                                    }
                                },
                            )
                            if (outcome != null) {
                                recordMutex.withLock { lastError = outcome }
                            }
                        }
                    }
                }.awaitAll()
            }

            if (isInterrupted(jobId)) return

            val allDone = currentRecord.plan.tiles.all { rect ->
                currentRecord.tiles[rect.id.value]?.status in DONE_STATUSES
            }
            if (allDone && targetTileIds == null) {
                val stitched = stitcher.stitch(
                    plan = currentRecord.plan,
                    tileProvider = { tile ->
                        val blobKey = currentRecord.tiles[tile.id.value]?.resultBlobKey
                            ?: error("Missing tile blob for ${tile.id.value}")
                        val bytes = artifactCache.getBlob(blobKey)
                            ?: error("Blob missing for ${tile.id.value}")
                        imageCodec.decodeRgba(bytes)
                    },
                    sourceReference = decodedSource,
                )
                val outBytes = imageCodec.encode(
                    stitched,
                    currentRecord.plan.config.uploadFormat,
                    currentRecord.plan.config.uploadQuality,
                )
                artifactCache.putBlob(jobOutputBlobKey(jobId), outBytes)

                val blendedTiles = LinkedHashMap(currentRecord.tiles)
                for ((k, cp) in blendedTiles) {
                    if (cp.status == TileStatus.COMPLETED) {
                        blendedTiles[k] = cp.copy(status = TileStatus.BLENDED)
                    }
                }
                currentRecord = currentRecord.copy(
                    status = JobStatus.COMPLETED,
                    tiles = blendedTiles,
                    updatedAtEpochMs = clock.nowEpochMillis(),
                )
            } else {
                val anyFailed = currentRecord.tiles.values.any { it.status == TileStatus.FAILED }
                currentRecord = currentRecord.copy(
                    status = when {
                        anyFailed -> JobStatus.FAILED
                        targetTileIds != null -> JobStatus.IDLE
                        else -> JobStatus.PAUSED
                    },
                    updatedAtEpochMs = clock.nowEpochMillis(),
                )
            }
            jobRepository.upsert(currentRecord)
            publishState(currentRecord, lastError = lastError)
        } catch (e: CancellationException) {
            if (!isInterrupted(jobId)) throw e
        } finally {
            stateMutex.withLock {
                activeRunJob = null
            }
            backgroundGuard.endActiveJob()
            keepAwake.setEnabled(false)
        }
    }

    private suspend fun executeTileWithRetry(
        jobId: JobId,
        recordSnapshot: suspend () -> JobRecord,
        rect: TileRect,
        preparedSource: RawPixelImage,
        apiKey: String,
        settings: AppSettings,
        onCheckpoint: suspend (TileCheckpoint, FrankenTileError?) -> Unit,
    ): FrankenTileError? {
        val record = recordSnapshot()
        var cp = record.tiles[rect.id.value] ?: TileCheckpoint(tileId = rect.id)
        val maxAttempts = settings.autoRetryCount + 1

        while (true) {
            if (isInterrupted(jobId)) return null

            // Reuse existing Horde task ID on resume without resubmitting.
            var taskId = cp.hordeTaskId
            val startedAtMs = clock.nowEpochMillis()
            if (taskId == null) {
                if (cp.attempts >= maxAttempts) {
                    val failed = cp.copy(status = TileStatus.FAILED)
                    onCheckpoint(failed, FrankenTileError.WorkerFaulted(cp.lastError ?: "Max retries reached."))
                    return FrankenTileError.WorkerFaulted(cp.lastError ?: "Max retries reached.")
                }

                cp = cp.copy(status = TileStatus.SUBMITTING, attempts = cp.attempts + 1, lastError = null)
                onCheckpoint(cp, null)

                yield()
                val tileImage = edgePadder.extractAndPad(preparedSource, rect, record.plan.config.edgePaddingMode)
                yield()
                val encodedTile = imageCodec.encode(
                    tileImage,
                    record.plan.config.uploadFormat,
                    record.plan.config.uploadQuality,
                )
                yield()
                val rawBase64 = FrankenTileBase64.encode(encodedTile)

                val submitResult = when (val mode = record.mode) {
                    is UpscaleModeConfig.Alchemist -> hordeClient.submitAlchemist(
                        apiKey = apiKey,
                        rawBase64Image = rawBase64,
                        upscaler = cp.override?.upscaler ?: mode.upscaler,
                        extraForms = mode.extraForms,
                        trustedWorkers = settings.trustedWorkers,
                        slowWorkers = settings.slowWorkers,
                    )
                    is UpscaleModeConfig.Img2Img -> {
                        val effectiveMode = cp.override?.denoisingStrength?.let {
                            mode.copy(denoisingStrength = it)
                        } ?: mode
                        val seed = cp.override?.seed ?: if (mode.useSharedSeed) mode.sharedSeed else ""
                        hordeClient.submitImg2Img(
                            apiKey = apiKey,
                            rawBase64Image = rawBase64,
                            width = rect.effectiveRequestWidth,
                            height = rect.effectiveRequestHeight,
                            mode = effectiveMode,
                            seed = seed,
                            trustedWorkers = settings.trustedWorkers,
                            slowWorkers = settings.slowWorkers,
                        )
                    }
                }

                val submitted = submitResult.getOrElse { throwable ->
                    val err = unwrapError(throwable)
                    if (isRetryable(err) && cp.attempts < maxAttempts) {
                        cp = cp.copy(status = TileStatus.QUEUED, hordeTaskId = null, lastError = err.toReadableMessage())
                        onCheckpoint(cp, err)
                        delayFn(settings.minPollIntervalMs)
                        continue
                    } else {
                        cp = cp.copy(status = TileStatus.FAILED, hordeTaskId = null, lastError = err.toReadableMessage())
                        onCheckpoint(cp, err)
                        return err
                    }
                }
                taskId = submitted
                cp = cp.copy(status = TileStatus.PENDING, hordeTaskId = taskId, lastError = null)
                onCheckpoint(cp, null)
            }

            // Poll existing task ID until done/faulted/cancelled or interrupted.
            val pollResult = pollUntilComplete(
                jobId = jobId,
                taskId = taskId,
                record = record,
                override = cp.override,
                settings = settings,
            )

            when (pollResult) {
                is PollOutcome.Interrupted -> return null
                is PollOutcome.Success -> {
                    cp = cp.copy(status = TileStatus.DOWNLOADING)
                    onCheckpoint(cp, null)
                    val bytes = fetchResultBytes(pollResult.imageUrlOrBase64).getOrElse { throwable ->
                        val err = unwrapError(throwable)
                        if (isRetryable(err) && cp.attempts < maxAttempts) {
                            cp = cp.copy(status = TileStatus.QUEUED, hordeTaskId = null, lastError = err.toReadableMessage())
                            onCheckpoint(cp, err)
                            continue
                        }
                        cp = cp.copy(status = TileStatus.FAILED, hordeTaskId = null, lastError = err.toReadableMessage())
                        onCheckpoint(cp, err)
                        return err
                    }
                    val blobKey = tileResultBlobKey(jobId, rect.id)
                    artifactCache.putBlob(blobKey, bytes)
                    cp = cp.copy(
                        status = TileStatus.COMPLETED,
                        resultBlobKey = blobKey,
                        workerName = pollResult.workerName,
                        latencyMs = (clock.nowEpochMillis() - startedAtMs).coerceAtLeast(0L),
                        lastError = null,
                    )
                    onCheckpoint(cp, null)
                    return null
                }
                is PollOutcome.Failure -> {
                    if (isRetryable(pollResult.error) && cp.attempts < maxAttempts) {
                        cp = cp.copy(status = TileStatus.QUEUED, hordeTaskId = null, lastError = pollResult.error.toReadableMessage())
                        onCheckpoint(cp, pollResult.error)
                        delayFn(settings.minPollIntervalMs)
                        continue
                    }
                    cp = cp.copy(status = TileStatus.FAILED, hordeTaskId = null, lastError = pollResult.error.toReadableMessage())
                    onCheckpoint(cp, pollResult.error)
                    return pollResult.error
                }
            }
        }
    }

    private suspend fun pollUntilComplete(
        jobId: JobId,
        taskId: HordeTaskId,
        record: JobRecord,
        override: TileOverride?,
        settings: AppSettings,
    ): PollOutcome {
        var waitMs = settings.minPollIntervalMs.coerceAtLeast(100L)
        val maxWaitMs = settings.maxPollIntervalMs.coerceAtLeast(waitMs)

        while (true) {
            if (isInterrupted(jobId)) return PollOutcome.Interrupted

            when (val mode = record.mode) {
                is UpscaleModeConfig.Alchemist -> {
                    val result = hordeClient.getInterrogationStatus(taskId).getOrElse { throwable ->
                        return PollOutcome.Failure(unwrapError(throwable))
                    }
                    when (result.state) {
                        InterrogationState.DONE, InterrogationState.PARTIAL -> {
                            val ref = extractAlchemistImage(result, mode, override)
                                ?: return PollOutcome.Failure(FrankenTileError.WorkerFaulted("Alchemist returned no image."))
                            return PollOutcome.Success(imageUrlOrBase64 = ref, workerName = null)
                        }
                        InterrogationState.FAULTED ->
                            return PollOutcome.Failure(FrankenTileError.WorkerFaulted("Alchemist task faulted."))
                        InterrogationState.CANCELLED ->
                            return PollOutcome.Failure(FrankenTileError.Cancelled)
                        InterrogationState.WAITING, InterrogationState.PROCESSING -> {
                            delayFn(waitMs)
                            waitMs = min(maxWaitMs, (waitMs * 3L) / 2L)
                        }
                    }
                }
                is UpscaleModeConfig.Img2Img -> {
                    val check = hordeClient.checkGeneration(taskId).getOrElse { throwable ->
                        return PollOutcome.Failure(unwrapError(throwable))
                    }
                    if (check.faulted) {
                        return PollOutcome.Failure(FrankenTileError.WorkerFaulted("img2img task faulted."))
                    }
                    if (check.done) {
                        val images = hordeClient.getGenerationStatus(taskId).getOrElse { throwable ->
                            return PollOutcome.Failure(unwrapError(throwable))
                        }
                        val first = images.firstOrNull()
                            ?: return PollOutcome.Failure(FrankenTileError.WorkerFaulted("img2img returned no image."))
                        return PollOutcome.Success(
                            imageUrlOrBase64 = first.imageUrlOrBase64,
                            workerName = first.workerName,
                        )
                    }
                    delayFn(waitMs)
                    waitMs = min(maxWaitMs, (waitMs * 3L) / 2L)
                }
            }
        }
    }

    private fun extractAlchemistImage(
        result: InterrogationResult,
        mode: UpscaleModeConfig.Alchemist,
        override: TileOverride?,
    ): String? {
        val preferredKey = (override?.upscaler ?: mode.upscaler).apiName
        return result.resultImageUrlsOrBase64[preferredKey]
            ?: result.resultImageUrlsOrBase64.values.firstOrNull()
    }

    private suspend fun fetchResultBytes(urlOrBase64: String): Result<ByteArray> {
        val trimmed = urlOrBase64.trim()
        return if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            hordeClient.downloadBytes(trimmed)
        } else {
            val cleaned = if (trimmed.startsWith("data:", ignoreCase = true) && trimmed.contains(";base64,", ignoreCase = true)) {
                trimmed.substringAfter(";base64,")
            } else {
                trimmed
            }
            runCatching { FrankenTileBase64.decode(cleaned) }
        }
    }

    private suspend fun effectiveApiKey(): String =
        secureKeyStore.readApiKey()?.trim()?.takeIf { it.isNotEmpty() } ?: AppSettings.ANONYMOUS_API_KEY

    private suspend fun isInterrupted(jobId: JobId): Boolean =
        stateMutex.withLock { jobId in pausedJobIds || jobId in cancelledJobIds }

    private fun isRetryable(error: FrankenTileError): Boolean = when (error) {
        is FrankenTileError.Network,
        is FrankenTileError.RateLimited,
        is FrankenTileError.WorkerFaulted,
        -> true
        is FrankenTileError.BadRequest,
        FrankenTileError.InvalidApiKey,
        FrankenTileError.InsufficientKudos,
        is FrankenTileError.NoActiveWorkers,
        is FrankenTileError.InvalidDimensions,
        is FrankenTileError.InvalidEndpointUrl,
        FrankenTileError.TaskExpired,
        FrankenTileError.DecodeFailed,
        FrankenTileError.StorageFull,
        FrankenTileError.CorsOrBlockedHint,
        FrankenTileError.Cancelled,
        -> false
    }

    private fun unwrapError(throwable: Throwable): FrankenTileError =
        (throwable as? HordeCallException)?.error
            ?: FrankenTileError.Network(throwable.message ?: "Unexpected error")

    private fun publishState(record: JobRecord, lastError: FrankenTileError?) {
        val statuses = record.tiles.values.associate { it.tileId to it.status }
        val completed = statuses.values.count { it in DONE_STATUSES }
        val failed = statuses.values.count { it == TileStatus.FAILED }
        _activeJobState.value = ActiveJobState(
            jobId = record.id,
            status = record.status,
            totalTiles = record.plan.totalTiles,
            completedTiles = completed,
            failedTiles = failed,
            tileStatuses = statuses,
            rateLimitState = hordeClient.rateLimitState.value,
            lastError = lastError,
        )
    }

    private sealed interface PollOutcome {
        data class Success(val imageUrlOrBase64: String, val workerName: String?) : PollOutcome
        data class Failure(val error: FrankenTileError) : PollOutcome
        data object Interrupted : PollOutcome
    }

    companion object {
        private val DONE_STATUSES = setOf(TileStatus.COMPLETED, TileStatus.BLENDED)
        private val ACTIVE_REMOTE_STATUSES = setOf(TileStatus.PENDING, TileStatus.DOWNLOADING)

        fun tileResultBlobKey(jobId: JobId, tileId: TileId): String =
            "job/${jobId.value}/tile/${tileId.value}.bin"

        fun jobOutputBlobKey(jobId: JobId): String =
            "job/${jobId.value}/output.bin"
    }
}
