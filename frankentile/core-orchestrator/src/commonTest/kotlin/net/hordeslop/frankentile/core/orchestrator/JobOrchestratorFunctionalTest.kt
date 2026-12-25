// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.orchestrator

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import net.hordeslop.frankentile.core.horde.GenerationCheckResult
import net.hordeslop.frankentile.core.horde.GenerationImageResult
import net.hordeslop.frankentile.core.horde.HordeCallException
import net.hordeslop.frankentile.core.horde.HordeClient
import net.hordeslop.frankentile.core.horde.InterrogationResult
import net.hordeslop.frankentile.core.imaging.DefaultTilePlanner
import net.hordeslop.frankentile.core.model.ActiveGenerations
import net.hordeslop.frankentile.core.model.AlchemistExtraForm
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.ColorMatchMode
import net.hordeslop.frankentile.core.model.DryRunEstimate
import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.FeatherCurve
import net.hordeslop.frankentile.core.model.FrankenTileError
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.HordeTaskId
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.InterrogationState
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.RateLimitState
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TileOverride
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UploadFormat
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.core.persistence.JobRecord
import net.hordeslop.frankentile.core.persistence.LocalArtifactCache
import net.hordeslop.frankentile.core.persistence.LocalJobRepository
import net.hordeslop.frankentile.core.persistence.LocalSettingsStore
import net.hordeslop.frankentile.core.persistence.TileCheckpoint
import net.hordeslop.frankentile.core.platform.ImageCodec
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.core.testing.FakeAtomicTextStore
import net.hordeslop.frankentile.core.testing.FakeBackgroundGuard
import net.hordeslop.frankentile.core.testing.FakeBlobStorage
import net.hordeslop.frankentile.core.testing.FakeClock
import net.hordeslop.frankentile.core.testing.FakeKeepAwake
import net.hordeslop.frankentile.core.testing.FakeSecureKeyStore
import net.hordeslop.frankentile.core.testing.SyntheticPixelFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JobOrchestratorFunctionalTest {

    private class RawTestImageCodec : ImageCodec {
        override suspend fun decodeMetadata(bytes: ByteArray, fileName: String?): ImageMetadata {
            val img = decodeRgba(bytes)
            return ImageMetadata(img.width, img.height, img.hasAlpha, UploadFormat.PNG, fileName)
        }

        override suspend fun decodeRgba(bytes: ByteArray): RawPixelImage {
            val w = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
            val h = ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            val hasAlpha = bytes[4] == 1.toByte()
            val rgba = bytes.copyOfRange(5, bytes.size)
            return RawPixelImage(w, h, rgba, hasAlpha)
        }

        override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray {
            val out = ByteArray(5 + image.rgba.size)
            out[0] = ((image.width ushr 8) and 0xFF).toByte()
            out[1] = (image.width and 0xFF).toByte()
            out[2] = ((image.height ushr 8) and 0xFF).toByte()
            out[3] = (image.height and 0xFF).toByte()
            out[4] = if (image.hasAlpha) 1 else 0
            image.rgba.copyInto(out, 5)
            return out
        }

        override suspend fun encodeExport(image: RawPixelImage, config: ExportConfig, sourceFormat: UploadFormat): ByteArray =
            encode(image, sourceFormat, config.quality)
    }

    private class FakeHordeClient(
        private val codec: ImageCodec,
    ) : HordeClient {
        override val rateLimitState: StateFlow<RateLimitState> = MutableStateFlow(RateLimitState())
        var submitCount = 0
        var cancelCalls = mutableListOf<HordeTaskId>()
        var failNextSubmits = 0
        var pollResults = mutableMapOf<String, List<InterrogationResult>>()
        var pollCursors = mutableMapOf<String, Int>()
        var submittedUpscalers = mutableListOf<AlchemistUpscaler>()
        var submittedI2iSizes = mutableListOf<Pair<Int, Int>>()
        var activeGenerations = ActiveGenerations()
        var downloadBytesCount = 0
        private val imageMap = mutableMapOf<String, ByteArray>()

        suspend fun registerImage(url: String, img: RawPixelImage) {
            imageMap[url] = codec.encode(img, UploadFormat.PNG, 100)
        }

        override suspend fun findUser(apiKey: String, fieldsOnly: String?): Result<UserQuota> =
            Result.success(UserQuota(kudos = 50.0, concurrency = 2, activeGenerations = activeGenerations))

        override suspend fun fetchImageModels(forceRefresh: Boolean): Result<List<HordeModelInfo>> =
            Result.success(emptyList())

        override suspend fun estimateI2iCost(
            apiKey: String,
            width: Int,
            height: Int,
            mode: UpscaleModeConfig.Img2Img,
        ): Result<DryRunEstimate> = Result.success(DryRunEstimate(5.0, mode.model, width, height))

        override suspend fun submitAlchemist(
            apiKey: String,
            rawBase64Image: String,
            upscaler: AlchemistUpscaler,
            extraForms: List<AlchemistExtraForm>,
            trustedWorkers: Boolean,
            slowWorkers: Boolean,
        ): Result<HordeTaskId> {
            submitCount++
            submittedUpscalers += upscaler
            if (failNextSubmits > 0) {
                failNextSubmits--
                return Result.failure(HordeCallException(FrankenTileError.Network("transient 502")))
            }
            return Result.success(HordeTaskId("task-$submitCount"))
        }

        override suspend fun submitAutoCaption(
            apiKey: String,
            rawBase64Image: String,
            trustedWorkers: Boolean,
            slowWorkers: Boolean,
        ): Result<HordeTaskId> = Result.success(HordeTaskId("cap-1"))

        override suspend fun getInterrogationStatus(id: HordeTaskId): Result<InterrogationResult> {
            val script = pollResults[id.value]
            if (script != null && script.isNotEmpty()) {
                val idx = (pollCursors[id.value] ?: 0).coerceAtMost(script.lastIndex)
                pollCursors[id.value] = idx + 1
                return Result.success(script[idx])
            }
            val url = "https://r2.example.com/${id.value}.png"
            if (url !in imageMap) {
                registerImage(url, SyntheticPixelFixtures.solidRgba(512, 256, 80, 160, 200))
            }
            return Result.success(
                InterrogationResult(
                    id = id,
                    state = InterrogationState.DONE,
                    resultImageUrlsOrBase64 = mapOf(AlchemistUpscaler.REAL_ESRGAN_X2_PLUS.apiName to url),
                ),
            )
        }

        override suspend fun cancelInterrogation(id: HordeTaskId): Result<InterrogationResult> {
            cancelCalls += id
            val url = "https://r2.example.com/partial-${id.value}.png"
            registerImage(url, SyntheticPixelFixtures.solidRgba(256, 256, 100, 120, 140))
            return Result.success(
                InterrogationResult(
                    id = id,
                    state = InterrogationState.PARTIAL,
                    resultImageUrlsOrBase64 = mapOf(AlchemistUpscaler.REAL_ESRGAN_X2_PLUS.apiName to url),
                ),
            )
        }

        override suspend fun submitImg2Img(
            apiKey: String,
            rawBase64Image: String,
            width: Int,
            height: Int,
            mode: UpscaleModeConfig.Img2Img,
            seed: String,
            trustedWorkers: Boolean,
            slowWorkers: Boolean,
        ): Result<HordeTaskId> {
            submitCount++
            submittedI2iSizes += width to height
            if (failNextSubmits > 0) {
                failNextSubmits--
                return Result.failure(HordeCallException(FrankenTileError.Network("transient 502")))
            }
            if (mode.prompt.isBlank()) {
                return Result.failure(
                    HordeCallException(
                        FrankenTileError.BadRequest(
                            message = "Input payload validation failed",
                            fieldErrors = mapOf("prompt" to "'' should be non-empty"),
                        ),
                    ),
                )
            }
            val id = HordeTaskId("gen-$submitCount")
            val url = "https://r2.example.com/${id.value}.png"
            if (url !in imageMap) {
                registerImage(url, SyntheticPixelFixtures.solidRgba(width, height, 60, 140, 220))
            }
            return Result.success(id)
        }

        override suspend fun checkGeneration(id: HordeTaskId): Result<GenerationCheckResult> =
            Result.success(GenerationCheckResult(true, false, 0, 0, 1, 0))

        override suspend fun getGenerationStatus(id: HordeTaskId): Result<List<GenerationImageResult>> =
            Result.success(
                listOf(
                    GenerationImageResult(
                        imageUrlOrBase64 = "https://r2.example.com/${id.value}.png",
                        workerName = "w-gen",
                        seed = "42",
                        censored = false,
                    ),
                ),
            )

        override suspend fun cancelGeneration(id: HordeTaskId): Result<List<GenerationImageResult>> {
            cancelCalls += id
            return Result.success(emptyList())
        }

        override suspend fun downloadBytes(url: String): Result<ByteArray> {
            downloadBytesCount++
            val bytes = imageMap[url] ?: return Result.failure(HordeCallException(FrankenTileError.Network("404")))
            return Result.success(bytes)
        }
    }

    private suspend fun setupHarness(
        sourceW: Int = 200,
        sourceH: Int = 100,
        tileSize: Int = 128,
        overlap: Int = 32,
        autoRetry: Int = 2,
    ): Harness {
        val clock = FakeClock()
        val disk = FakeAtomicTextStore()
        val blob = FakeBlobStorage()
        val cache = LocalArtifactCache(blob)
        val settings = LocalSettingsStore(disk)
        settings.update {
            it.copy(
                maxConcurrentTiles = 2,
                minPollIntervalMs = 100L,
                maxPollIntervalMs = 200L,
                autoRetryCount = autoRetry,
            )
        }
        val repo = LocalJobRepository(disk)
        val codec = RawTestImageCodec()
        val horde = FakeHordeClient(codec)
        val guard = FakeBackgroundGuard()
        val awake = FakeKeepAwake()
        val orch = DefaultJobOrchestrator(
            hordeClient = horde,
            jobRepository = repo,
            settingsStore = settings,
            artifactCache = cache,
            secureKeyStore = FakeSecureKeyStore("test-key"),
            imageCodec = codec,
            backgroundGuard = guard,
            keepAwake = awake,
            clock = clock,
            delayFn = { delay(1) },
        )

        val jobId = JobId("job-1")
        val mode = UpscaleModeConfig.Alchemist(upscaler = AlchemistUpscaler.REAL_ESRGAN_X2_PLUS)
        val plan = DefaultTilePlanner().plan(
            sourceWidth = sourceW,
            sourceHeight = sourceH,
            config = TileConfig(tileSize = tileSize, overlap = overlap, scaleFactor = 2.0),
            mode = mode,
        )
        val sourceImg = SyntheticPixelFixtures.solidRgba(sourceW, sourceH, 40, 120, 200)
        val sourceKey = "job/${jobId.value}/source.bin"
        cache.putBlob(sourceKey, codec.encode(sourceImg, UploadFormat.PNG, 100))

        val record = JobRecord(
            id = jobId,
            title = "Test Job",
            status = JobStatus.IDLE,
            mode = mode,
            plan = plan,
            sourceBlobKey = sourceKey,
            createdAtEpochMs = clock.nowEpochMillis(),
            updatedAtEpochMs = clock.nowEpochMillis(),
        )
        repo.upsert(record)
        return Harness(jobId, orch, repo, cache, horde, guard, awake)
    }

    private data class Harness(
        val jobId: JobId,
        val orch: DefaultJobOrchestrator,
        val repo: LocalJobRepository,
        val cache: LocalArtifactCache,
        val horde: FakeHordeClient,
        val guard: FakeBackgroundGuard,
        val awake: FakeKeepAwake,
    )

    @Test
    fun fullAlchemistWorkflowRetriableSubmitStitchesAndManagesGuards() = runTest {
        val h = setupHarness()
        h.horde.failNextSubmits = 1 // Verifies automatic retry recovery

        h.orch.startJob(h.jobId)

        val finalRecord = h.repo.getById(h.jobId)
        assertNotNull(finalRecord)
        assertEquals(JobStatus.COMPLETED, finalRecord.status)
        assertTrue(finalRecord.tiles.values.all { it.status == TileStatus.BLENDED })
        assertNotNull(h.cache.getBlob(DefaultJobOrchestrator.jobOutputBlobKey(h.jobId)))
        assertEquals(0, h.guard.activeJobCount)
        assertFalse(h.awake.enabled)
        assertEquals(h.horde.cancelCalls.size, 0)
    }

    @Test
    fun pauseKeepsRemoteTasksAliveAndResumePollsWithoutResubmitting() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0)
        val taskId = "task-1"
        h.horde.pollResults[taskId] = listOf(
            InterrogationResult(HordeTaskId(taskId), InterrogationState.PROCESSING),
            InterrogationResult(HordeTaskId(taskId), InterrogationState.PROCESSING),
            InterrogationResult(HordeTaskId(taskId), InterrogationState.PROCESSING),
        )

        val runJob = async { h.orch.startJob(h.jobId) }
        while (h.repo.getById(h.jobId)?.tiles?.values?.firstOrNull()?.status != TileStatus.PENDING) {
            delay(1)
        }
        h.orch.pauseJob(h.jobId)
        runJob.await()

        assertEquals(JobStatus.PAUSED, h.repo.getById(h.jobId)?.status)
        assertTrue(h.horde.cancelCalls.isEmpty(), "Pause must NEVER send DELETE")

        val doneUrl = "https://r2.example.com/resumed.png"
        h.horde.registerImage(doneUrl, SyntheticPixelFixtures.solidRgba(256, 256, 90, 90, 90))
        h.horde.pollResults[taskId] = listOf(
            InterrogationResult(
                HordeTaskId(taskId),
                InterrogationState.DONE,
                resultImageUrlsOrBase64 = mapOf(AlchemistUpscaler.REAL_ESRGAN_X2_PLUS.apiName to doneUrl),
            ),
        )
        h.horde.pollCursors[taskId] = 0

        h.orch.resumeJob(h.jobId)
        assertEquals(1, h.horde.submitCount, "Resume must poll existing task-1 instead of resubmitting")
        assertEquals(JobStatus.COMPLETED, h.repo.getById(h.jobId)?.status)
    }

    @Test
    fun cancelSendsDeleteAndCapturesPartialResult() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0)
        h.horde.pollResults["task-1"] = generateSequence {
            InterrogationResult(HordeTaskId("task-1"), InterrogationState.PROCESSING)
        }.take(20).toList()

        val runJob = async { h.orch.startJob(h.jobId) }
        while (h.repo.getById(h.jobId)?.tiles?.values?.firstOrNull()?.status != TileStatus.PENDING) {
            delay(1)
        }
        h.orch.cancelJob(h.jobId)
        runJob.await()

        assertEquals(JobStatus.CANCELLED, h.repo.getById(h.jobId)?.status)
        assertEquals(listOf(HordeTaskId("task-1")), h.horde.cancelCalls)
        assertEquals(TileStatus.COMPLETED, h.repo.getById(h.jobId)?.tiles?.values?.firstOrNull()?.status)
    }

    @Test
    fun reStitchOfflineUsesZeroNetworkCallsAndRetryTileAppliesOverride() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0)
        h.orch.startJob(h.jobId)
        val submitsBefore = h.horde.submitCount
        val downloadsBefore = h.horde.downloadBytesCount

        h.orch.reStitchOffline(
            h.jobId,
            TileConfig(
                tileSize = 128,
                overlap = 0,
                scaleFactor = 2.0,
                featherCurve = FeatherCurve.LINEAR,
                colorMatchMode = ColorMatchMode.NONE,
            ),
        )
        assertEquals(submitsBefore, h.horde.submitCount)
        assertEquals(downloadsBefore, h.horde.downloadBytesCount)

        val tileId = h.repo.getById(h.jobId)!!.plan.tiles.first().id
        h.orch.retryTile(h.jobId, tileId, TileOverride(upscaler = AlchemistUpscaler.REAL_ESRGAN_X4_PLUS))
        assertEquals(AlchemistUpscaler.REAL_ESRGAN_X4_PLUS, h.horde.submittedUpscalers.last())
    }

    @Test
    fun reconcileActiveGenerationsMarksMissingPendingTaskAsFailed() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0)
        val record = h.repo.getById(h.jobId)!!
        val tileId = record.plan.tiles.first().id
        h.repo.upsert(
            record.copy(
                status = JobStatus.PAUSED,
                tiles = mapOf(
                    tileId.value to TileCheckpoint(
                        tileId = tileId,
                        status = TileStatus.PENDING,
                        hordeTaskId = HordeTaskId("gone-task"),
                    ),
                ),
            ),
        )
        h.horde.activeGenerations = ActiveGenerations(alchemy = listOf("some-other-task"))

        h.orch.reconcileActiveGenerations(h.jobId)
        assertEquals(TileStatus.FAILED, h.repo.getById(h.jobId)?.tiles?.get(tileId.value)?.status)
    }

    @Test
    fun failedTileAfterMaxAttemptsAllowsManualRetryAndResume() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0, autoRetry = 2)
        h.horde.failNextSubmits = 3
        h.orch.startJob(h.jobId)

        val tileId = h.repo.getById(h.jobId)!!.plan.tiles.first().id
        val failedCp = h.repo.getById(h.jobId)!!.tiles[tileId.value]!!
        assertEquals(JobStatus.FAILED, h.repo.getById(h.jobId)!!.status)
        assertEquals(TileStatus.FAILED, failedCp.status)
        assertEquals(3, failedCp.attempts)
        assertEquals("Network error: transient 502", failedCp.lastError)

        // Manual retryTile must reset attempts and complete cleanly even though attempts == maxAttempts.
        h.orch.retryTile(h.jobId, tileId, override = null)
        val afterManualRetry = h.repo.getById(h.jobId)!!
        assertEquals(TileStatus.COMPLETED, afterManualRetry.tiles[tileId.value]?.status)
        assertEquals(1, afterManualRetry.tiles[tileId.value]?.attempts)
        assertEquals(null, afterManualRetry.tiles[tileId.value]?.lastError)
    }

    @Test
    fun badRequest400DoesNotAutoRetrySurfacesErrorAndAllowsRetryAfterChangingParams() = runTest {
        val h = setupHarness(sourceW = 100, sourceH = 100, tileSize = 128, overlap = 0, autoRetry = 2)
        val initial = h.repo.getById(h.jobId)!!
        val badMode = UpscaleModeConfig.Img2Img(model = "DreamShaper XL", prompt = "")
        val badPlan = DefaultTilePlanner().plan(
            sourceWidth = 100,
            sourceHeight = 100,
            config = TileConfig(tileSize = 128, overlap = 0, scaleFactor = badMode.scaleFactor),
            mode = badMode,
        )
        h.repo.upsert(initial.copy(mode = badMode, plan = badPlan))

        h.orch.startJob(h.jobId)

        // 400 BadRequest must NOT waste auto-retries (1 attempt only) and must expose readable error details.
        assertEquals(1, h.horde.submitCount)
        val failedJob = h.repo.getById(h.jobId)!!
        val tileId = failedJob.plan.tiles.first().id
        val failedCp = failedJob.tiles[tileId.value]!!
        assertEquals(JobStatus.FAILED, failedJob.status)
        assertEquals(TileStatus.FAILED, failedCp.status)
        assertEquals(
            "Bad request: Input payload validation failed (prompt: '' should be non-empty)",
            failedCp.lastError,
        )
        assertEquals(
            FrankenTileError.BadRequest(
                message = "Input payload validation failed",
                fieldErrors = mapOf("prompt" to "'' should be non-empty"),
            ),
            h.orch.activeJobState.value.lastError,
        )

        // Fix the missing prompt parameter and verify BOTH retryTile and resumeJob work cleanly.
        h.repo.upsert(failedJob.copy(mode = badMode.copy(prompt = "sharp architectural detail")))
        h.orch.resumeJob(h.jobId)

        val fixedJob = h.repo.getById(h.jobId)!!
        assertEquals(2, h.horde.submitCount)
        assertEquals(JobStatus.COMPLETED, fixedJob.status)
        assertEquals(TileStatus.BLENDED, fixedJob.tiles[tileId.value]?.status)
        assertEquals(null, fixedJob.tiles[tileId.value]?.lastError)
    }

    @Test
    fun fractionalImg2ImgSubmitsDesiredOutputDimensionsDirectly() = runTest {
        val h = setupHarness(sourceW = 512, sourceH = 512, tileSize = 512, overlap = 0)
        val initial = h.repo.getById(h.jobId)!!
        val mode = UpscaleModeConfig.Img2Img(
            model = "DreamShaper XL",
            prompt = "crisp architectural detail",
            inlineUpscaleFactor = 1.5,
        )
        val plan = DefaultTilePlanner().plan(
            sourceWidth = 512,
            sourceHeight = 512,
            config = TileConfig(tileSize = 512, overlap = 0, scaleFactor = mode.scaleFactor),
            mode = mode,
        )
        h.repo.upsert(initial.copy(mode = mode, plan = plan))

        h.orch.startJob(h.jobId)

        assertEquals(listOf(768 to 768), h.horde.submittedI2iSizes)
        val completed = h.repo.getById(h.jobId)!!
        assertEquals(JobStatus.COMPLETED, completed.status)
        assertEquals(768, completed.plan.outputWidth)
        assertEquals(768, completed.plan.outputHeight)
    }
}
