// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.hordeslop.frankentile.core.model.ActiveGenerations
import net.hordeslop.frankentile.core.model.AlchemistExtraForm
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.DryRunEstimate
import net.hordeslop.frankentile.core.model.FrankenTileError
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.HordeTaskId
import net.hordeslop.frankentile.core.model.InterrogationState
import net.hordeslop.frankentile.core.model.RateLimitState
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.UserQuota

/**
 * Ktor-based AI Horde v2 client supporting Android, iOS, Desktop (JVM), and Web (Wasm).
 *
 * Uses explicit kotlinx.serialization encoding/decoding via [json] so it works identically
 * regardless of whether ContentNegotiation is installed on the caller's [HttpClient].
 * Never logs API keys or raw base64 payloads, and never attaches API keys to CDN/R2 downloads.
 */
class KtorHordeClient(
    private val httpClient: HttpClient,
    private val baseUrlProvider: () -> String = { AppSettings.DEFAULT_HORDE_BASE_URL },
    private val modelReferenceBaseUrlProvider: () -> String = { AppSettings.DEFAULT_MODEL_REFERENCE_URL },
    private val clientAgent: String = DEFAULT_CLIENT_AGENT,
    private val pacer: RateLimitPacer,
    private val endpointValidator: HordeEndpointValidator = DefaultHordeEndpointValidator(),
    private val nowEpochMillis: () -> Long,
    private val minIntervalMsProvider: () -> Long = { 2_000L },
    private val maxIntervalMsProvider: () -> Long = { 15_000L },
    private val modelCacheTtlMs: Long = 60_000L,
    private val modelReferenceCacheTtlMs: Long = 300_000L,
    private val json: Json = DEFAULT_HORDE_JSON,
    private val log: (String) -> Unit = {},
) : HordeClient {

    private data class ModelReferenceSnapshot(
        val records: Map<String, ModelReferenceRecordDto> = emptyMap(),
        val baselineNativeResolutions: Map<String, Int> = emptyMap(),
    )

    override val rateLimitState: StateFlow<RateLimitState> = pacer.state

    private val modelCacheMutex = Mutex()
    private var cachedModels: List<HordeModelInfo>? = null
    private var cachedModelsAtMs: Long = Long.MIN_VALUE
    private var cachedReference: ModelReferenceSnapshot? = null
    private var cachedReferenceAtMs: Long = Long.MIN_VALUE

    override suspend fun findUser(
        apiKey: String,
        fieldsOnly: String?,
    ): Result<UserQuota> = runApiCall(pace = true) { baseUrl ->
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw HordeCallException(FrankenTileError.InvalidApiKey)
        }
        val response = httpClient.get("$baseUrl/find_user") {
            applyHordeHeaders(apiKey = cleanKey)
            if (!fieldsOnly.isNullOrBlank()) {
                header("X-Fields", fieldsOnly.trim())
            }
        }
        val dto: FindUserDto = decodeSuccessOrThrow(response, contextModel = null)
        UserQuota(
            username = dto.username,
            kudos = dto.kudos,
            evaluatingKudos = dto.evaluatingKudos,
            concurrency = dto.concurrency,
            sharedKeyIds = dto.sharedKeyIds,
            activeGenerations = ActiveGenerations(
                text = dto.activeGenerations.text,
                image = dto.activeGenerations.image,
                alchemy = dto.activeGenerations.alchemy,
            ),
        )
    }

    override suspend fun fetchImageModels(forceRefresh: Boolean): Result<List<HordeModelInfo>> =
        modelCacheMutex.withLock {
            val now = nowEpochMillis()
            val cached = cachedModels
            if (!forceRefresh && cached != null && (now - cachedModelsAtMs) < modelCacheTtlMs) {
                return@withLock Result.success(cached)
            }
            val referenceSnapshot = fetchModelReferenceSnapshot(forceRefresh = forceRefresh)
            runApiCall(pace = true) { baseUrl ->
                val response = httpClient.get("$baseUrl/status/models") {
                    applyHordeHeaders(apiKey = null)
                    parameter("type", "image")
                }
                val dtos: List<ModelStatusDto> = decodeSuccessOrThrow(response, contextModel = null)
                val sorted = dtos
                    .map { status ->
                        val ref = referenceSnapshot.records[status.name]
                        val baseline = ref?.baseline
                        val inpaintingOnly = HordeModelCompatibility.isInpaintingOnly(
                            modelName = status.name,
                            inpaintingFlag = ref?.inpainting,
                        )
                        val supportsImg2Img = HordeModelCompatibility.isImg2ImgSupported(
                            modelName = status.name,
                            baseline = baseline,
                            inpaintingFlag = ref?.inpainting,
                        )
                        val nativeRes = baseline?.let { referenceSnapshot.baselineNativeResolutions[it] }
                        HordeModelInfo(
                            name = status.name,
                            workerCount = status.count,
                            queued = status.queued,
                            etaSeconds = status.eta,
                            baseline = baseline,
                            style = ref?.style,
                            nsfw = ref?.nsfw == true,
                            inpaintingOnly = inpaintingOnly,
                            supportsImg2Img = supportsImg2Img,
                            nativeResolution = nativeRes,
                            requirements = HordeModelCompatibility.parseRequirements(ref?.requirements),
                        )
                    }
                    .sortedWith(compareByDescending<HordeModelInfo> { it.workerCount }.thenBy { it.name })
                cachedModels = sorted
                cachedModelsAtMs = nowEpochMillis()
                sorted
            }
        }

    private suspend fun fetchModelReferenceSnapshot(forceRefresh: Boolean): ModelReferenceSnapshot {
        val now = nowEpochMillis()
        val cached = cachedReference
        if (!forceRefresh && cached != null && (now - cachedReferenceAtMs) < modelReferenceCacheTtlMs) {
            return cached
        }
        val validatedRefBase = endpointValidator.validate(modelReferenceBaseUrlProvider()).getOrNull()
            ?: return cached ?: ModelReferenceSnapshot()

        val fetched = coroutineScope {
            val canonicalDeferred = async {
                fetchOptionalJson<Map<String, ModelReferenceRecordDto>>(
                    url = "$validatedRefBase/model_references/v2/image_generation",
                    apiKeyHeader = null,
                )
            }
            val pendingDeferred = async {
                fetchOptionalJson<Map<String, ModelReferenceRecordDto>>(
                    url = "$validatedRefBase/model_references/v2/image_generation/pending",
                    apiKeyHeader = AppSettings.ANONYMOUS_API_KEY,
                )
            }
            val baselinesDeferred = async {
                fetchOptionalJson<ImageBaselinesResponseDto>(
                    url = "$validatedRefBase/model_references/v2/image_generation/baselines/",
                    apiKeyHeader = null,
                )
            }

            val canonical = canonicalDeferred.await().orEmpty()
            val pending = pendingDeferred.await().orEmpty()
            val baselines = baselinesDeferred.await()?.items.orEmpty()

            if (canonical.isEmpty() && pending.isEmpty() && baselines.isEmpty()) {
                return@coroutineScope null
            }
            val mergedRecords = LinkedHashMap<String, ModelReferenceRecordDto>(canonical.size + pending.size).apply {
                putAll(canonical)
                // Pending (beta) models override/supplement canonical records cleanly, matching AI Horde server semantics.
                putAll(pending)
            }
            val nativeResMap = baselines.mapNotNull { rec ->
                rec.nativeResolution?.let { rec.name to it }
            }.toMap()
            ModelReferenceSnapshot(
                records = mergedRecords,
                baselineNativeResolutions = nativeResMap,
            )
        }

        return if (fetched != null) {
            cachedReference = fetched
            cachedReferenceAtMs = nowEpochMillis()
            fetched
        } else {
            cached ?: ModelReferenceSnapshot()
        }
    }

    private suspend inline fun <reified T> fetchOptionalJson(
        url: String,
        apiKeyHeader: String?,
    ): T? = try {
        val response = httpClient.get(url) {
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            if (!apiKeyHeader.isNullOrBlank()) {
                header("apikey", apiKeyHeader)
            }
        }
        if (!response.status.isSuccess()) {
            null
        } else {
            json.decodeFromString<T>(response.bodyAsText())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    override suspend fun estimateI2iCost(
        apiKey: String,
        width: Int,
        height: Int,
        mode: UpscaleModeConfig.Img2Img,
    ): Result<DryRunEstimate> = runApiCall(pace = true) { baseUrl ->
        validateI2iDimensions(width, height, mode.inlineUpscaleFactor)
        val payload = buildI2iRequest(
            width = width,
            height = height,
            mode = mode,
            seed = mode.sharedSeed.takeIf { mode.useSharedSeed && it.isNotBlank() },
            trustedWorkers = false,
            slowWorkers = true,
            dryRun = true,
            normalizedSourceImage = null,
        )
        val response = httpClient.post("$baseUrl/generate/async") {
            applyHordeHeaders(apiKey = apiKey.trim())
            setJsonBody(payload)
        }
        val dto: DryRunResponseDto = decodeSuccessOrThrow(response, contextModel = mode.model)
        DryRunEstimate(
            kudos = dto.kudos,
            resolvedModel = dto.resolved?.models?.firstOrNull(),
            resolvedWidth = dto.resolved?.params?.width,
            resolvedHeight = dto.resolved?.params?.height,
        )
    }

    override suspend fun submitAlchemist(
        apiKey: String,
        rawBase64Image: String,
        upscaler: AlchemistUpscaler,
        extraForms: List<AlchemistExtraForm>,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId> {
        // Per verified Haidra-Org/ai-horde contract, Alchemist operation names go directly in forms[i].name.
        val formNames = buildList {
            add(upscaler.apiName)
            extraForms.distinct().forEach { add(it.apiName) }
        }
        return submitInterrogation(
            apiKey = apiKey,
            rawBase64Image = rawBase64Image,
            formNames = formNames,
            contextModel = upscaler.apiName,
            trustedWorkers = trustedWorkers,
            slowWorkers = slowWorkers,
        )
    }

    override suspend fun submitAutoCaption(
        apiKey: String,
        rawBase64Image: String,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId> = submitInterrogation(
        apiKey = apiKey,
        rawBase64Image = rawBase64Image,
        formNames = listOf("caption"),
        contextModel = "caption",
        trustedWorkers = trustedWorkers,
        slowWorkers = slowWorkers,
    )

    override suspend fun getInterrogationStatus(id: HordeTaskId): Result<InterrogationResult> =
        runApiCall(pace = true) { baseUrl ->
            val response = httpClient.get("$baseUrl/interrogate/status/${id.value}") {
                applyHordeHeaders(apiKey = null)
            }
            val dto: InterrogationStatusDto = decodeSuccessOrThrow(response, contextModel = null)
            dto.toDomain(id)
        }

    override suspend fun cancelInterrogation(id: HordeTaskId): Result<InterrogationResult> =
        runApiCall(pace = false) { baseUrl ->
            val response = httpClient.delete("$baseUrl/interrogate/status/${id.value}") {
                applyHordeHeaders(apiKey = null)
            }
            recordRateLimitHeaders(response)
            if (response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.MethodNotAllowed) {
                return@runApiCall InterrogationResult(id = id, state = InterrogationState.CANCELLED)
            }
            val dto: InterrogationStatusDto = decodeSuccessOrThrow(
                response = response,
                contextModel = null,
                headersAlreadyRecorded = true,
            )
            dto.toDomain(id)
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
    ): Result<HordeTaskId> = runApiCall(pace = true) { baseUrl ->
        validateI2iDimensions(width, height, mode.inlineUpscaleFactor)
        val normalized = normalizeRawBase64(rawBase64Image)
        if (normalized.isEmpty()) {
            throw HordeCallException(FrankenTileError.InvalidDimensions("Source image payload is empty."))
        }
        val payload = buildI2iRequest(
            width = width,
            height = height,
            mode = mode,
            seed = seed.takeIf { it.isNotBlank() },
            trustedWorkers = trustedWorkers,
            slowWorkers = slowWorkers,
            dryRun = false,
            normalizedSourceImage = normalized,
        )
        val response = httpClient.post("$baseUrl/generate/async") {
            applyHordeHeaders(apiKey = apiKey.trim())
            setJsonBody(payload)
        }
        val accepted: AsyncAcceptedDto = decodeSuccessOrThrow(response, contextModel = mode.model)
        HordeTaskId(accepted.id)
    }

    override suspend fun checkGeneration(id: HordeTaskId): Result<GenerationCheckResult> =
        runApiCall(pace = true) { baseUrl ->
            val response = httpClient.get("$baseUrl/generate/check/${id.value}") {
                applyHordeHeaders(apiKey = null)
            }
            val dto: GenerationCheckDto = decodeSuccessOrThrow(response, contextModel = null)
            GenerationCheckResult(
                done = dto.done,
                faulted = dto.faulted,
                waitTimeSeconds = dto.waitTime,
                queuePosition = dto.queuePosition,
                finished = dto.finished,
                processing = dto.processing,
            )
        }

    override suspend fun getGenerationStatus(id: HordeTaskId): Result<List<GenerationImageResult>> =
        runApiCall(pace = true) { baseUrl ->
            val response = httpClient.get("$baseUrl/generate/status/${id.value}") {
                applyHordeHeaders(apiKey = null)
            }
            val dto: GenerationStatusDto = decodeSuccessOrThrow(response, contextModel = null)
            dto.generations.map {
                GenerationImageResult(
                    imageUrlOrBase64 = it.img,
                    workerName = it.worker,
                    seed = it.seed,
                    censored = it.censored,
                )
            }
        }

    override suspend fun cancelGeneration(id: HordeTaskId): Result<List<GenerationImageResult>> =
        runApiCall(pace = false) { baseUrl ->
            val response = httpClient.delete("$baseUrl/generate/status/${id.value}") {
                applyHordeHeaders(apiKey = null)
            }
            recordRateLimitHeaders(response)
            if (response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.MethodNotAllowed) {
                return@runApiCall emptyList()
            }
            val dto: GenerationStatusDto = decodeSuccessOrThrow(
                response = response,
                contextModel = null,
                headersAlreadyRecorded = true,
            )
            dto.generations.map {
                GenerationImageResult(
                    imageUrlOrBase64 = it.img,
                    workerName = it.worker,
                    seed = it.seed,
                    censored = it.censored,
                )
            }
        }

    override suspend fun downloadBytes(url: String): Result<ByteArray> = try {
        val trimmed = url.trim()
        // Validate download scheme/host without rejecting signed R2 query strings, and never send apikey.
        if (!isAllowedSchemeAndHost(trimmed)) {
            Result.failure(
                HordeCallException(
                    FrankenTileError.InvalidEndpointUrl("Download URL must use https:// (or loopback http://)."),
                ),
            )
        } else {
            // Deliberately omit apikey and custom headers to avoid leaking credentials or triggering R2 CORS issues.
            val response = httpClient.get(trimmed)
            if (!response.status.isSuccess()) {
                Result.failure(
                    HordeCallException(
                        FrankenTileError.Network("Asset download failed with HTTP ${response.status.value}."),
                    ),
                )
            } else {
                Result.success(response.readRawBytes())
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HordeCallException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(HordeCallException(FrankenTileError.Network(e.message ?: "Download failed."), e))
    }

    private suspend fun submitInterrogation(
        apiKey: String,
        rawBase64Image: String,
        formNames: List<String>,
        contextModel: String,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId> = runApiCall(pace = true) { baseUrl ->
        val normalized = normalizeRawBase64(rawBase64Image)
        if (normalized.isEmpty()) {
            throw HordeCallException(FrankenTileError.InvalidDimensions("Source image payload is empty."))
        }
        val payload = InterrogationSubmitRequestDto(
            forms = formNames.map { InterrogationFormDto(name = it) },
            sourceImage = normalized,
            trustedWorkers = trustedWorkers,
            slowWorkers = slowWorkers,
        )
        val response = httpClient.post("$baseUrl/interrogate/async") {
            applyHordeHeaders(apiKey = apiKey.trim())
            setJsonBody(payload)
        }
        val accepted: AsyncAcceptedDto = decodeSuccessOrThrow(response, contextModel = contextModel)
        HordeTaskId(accepted.id)
    }

    private fun buildI2iRequest(
        width: Int,
        height: Int,
        mode: UpscaleModeConfig.Img2Img,
        seed: String?,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
        dryRun: Boolean,
        normalizedSourceImage: String?,
    ): GenerationSubmitRequestDto = GenerationSubmitRequestDto(
        prompt = composePrompt(mode.prompt, mode.negativePrompt),
        params = GenerationParamsDto(
            width = width,
            height = height,
            steps = mode.steps,
            cfgScale = mode.cfgScale,
            denoisingStrength = mode.denoisingStrength,
            seed = seed,
            n = 1,
            postProcessing = mode.inlinePostProcessing,
        ),
        models = listOf(mode.model),
        nsfw = mode.nsfw,
        censorNsfw = mode.censorNsfw,
        trustedWorkers = trustedWorkers,
        slowWorkers = slowWorkers,
        r2 = true,
        dryRun = dryRun,
        sourceImage = normalizedSourceImage,
        sourceProcessing = "img2img",
    )

    private suspend fun <T> runApiCall(
        pace: Boolean,
        block: suspend (validatedBaseUrl: String) -> T,
    ): Result<T> = try {
        val validatedBase = endpointValidator.validate(baseUrlProvider()).getOrThrow()
        if (pace) {
            pacer.awaitPermit(
                minIntervalMs = minIntervalMsProvider(),
                maxIntervalMs = maxIntervalMsProvider(),
            )
        }
        Result.success(block(validatedBase))
    } catch (e: CancellationException) {
        throw e
    } catch (e: HordeCallException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(HordeCallException(FrankenTileError.Network(e.message ?: "Network request failed."), e))
    }

    private fun HttpRequestBuilder.applyHordeHeaders(apiKey: String?) {
        header("Client-Agent", clientAgent)
        header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        if (!apiKey.isNullOrBlank()) {
            header("apikey", apiKey)
        }
    }

    private inline fun <reified T> HttpRequestBuilder.setJsonBody(payload: T) {
        contentType(ContentType.Application.Json)
        setBody(json.encodeToString(payload))
    }

    private suspend inline fun <reified T> decodeSuccessOrThrow(
        response: HttpResponse,
        contextModel: String?,
        headersAlreadyRecorded: Boolean = false,
    ): T {
        if (!headersAlreadyRecorded) {
            recordRateLimitHeaders(response)
        }
        val bodyText = response.bodyAsText()
        log("HTTP ${response.status.value} ${response.call.request.method.value} ${response.call.request.url.encodedPath}")
        if (!response.status.isSuccess()) {
            throw HordeCallException(mapHttpError(response, bodyText, contextModel))
        }
        return try {
            json.decodeFromString<T>(bodyText)
        } catch (e: Throwable) {
            throw HordeCallException(
                FrankenTileError.Network("Failed to parse server response: ${e.message ?: "invalid JSON"}"),
                e,
            )
        }
    }

    private fun recordRateLimitHeaders(response: HttpResponse) {
        val limit = response.headers["X-RateLimit-Limit"]?.toIntOrNull()
        val headerRemaining = response.headers["X-RateLimit-Remaining"]?.toIntOrNull()
        val remaining = if (response.status == HttpStatusCode.TooManyRequests) 0 else headerRemaining
        val resetEpochSeconds = response.headers["X-RateLimit-Reset"]?.toLongOrNull()
        val retryAfterSeconds = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
        if (limit != null || remaining != null || resetEpochSeconds != null || retryAfterSeconds != null) {
            pacer.recordHeaders(
                limit = limit,
                remaining = remaining,
                resetEpochSeconds = resetEpochSeconds,
                retryAfterSeconds = retryAfterSeconds,
            )
        }
    }

    private fun mapHttpError(
        response: HttpResponse,
        bodyText: String,
        contextModel: String?,
    ): FrankenTileError {
        val errorBody = try {
            if (bodyText.isNotBlank()) json.decodeFromString<HordeErrorBodyDto>(bodyText) else null
        } catch (_: Throwable) {
            null
        }
        val rc = errorBody?.rc
        val fallbackBody = bodyText.trim().take(240).takeIf { it.isNotEmpty() }
        val message = errorBody?.message?.takeIf { it.isNotBlank() }
            ?: fallbackBody
            ?: "HTTP ${response.status.value}"
        val fieldErrors = extractFieldErrors(errorBody?.errors)

        if (rc.equals("InvalidAPIKey", ignoreCase = true) || rc.equals("UserNotFound", ignoreCase = true)) {
            return FrankenTileError.InvalidApiKey
        }
        if (rc.equals("KudosUpfront", ignoreCase = true) || rc.equals("InsufficientKudos", ignoreCase = true)) {
            return FrankenTileError.InsufficientKudos
        }
        if (rc.equals("NoActiveWorkers", ignoreCase = true)) {
            return FrankenTileError.NoActiveWorkers(contextModel ?: "unknown")
        }
        if (rc.equals("TooManyPrompts", ignoreCase = true)) {
            return FrankenTileError.RateLimited(computeRetryAfterMs(response))
        }

        return when (response.status.value) {
            400, 422 -> FrankenTileError.BadRequest(message = message, fieldErrors = fieldErrors)
            401, 403 -> FrankenTileError.InvalidApiKey
            402 -> FrankenTileError.InsufficientKudos
            404 -> FrankenTileError.TaskExpired
            429 -> FrankenTileError.RateLimited(computeRetryAfterMs(response))
            else -> FrankenTileError.Network("HTTP ${response.status.value}: $message")
        }
    }

    private fun extractFieldErrors(errors: JsonObject?): Map<String, String> {
        if (errors == null || errors.isEmpty()) return emptyMap()
        val parsed = linkedMapOf<String, String>()
        for ((field, element) in errors) {
            val detail = formatErrorElement(element)
            if (detail.isNotBlank()) {
                parsed[field] = detail
            }
        }
        return parsed
    }

    private fun formatErrorElement(element: JsonElement): String = when (element) {
        is JsonPrimitive -> element.contentOrNull?.trim().orEmpty()
        is JsonArray -> element.joinToString("; ") { formatErrorElement(it) }.trim()
        is JsonObject -> element.entries.joinToString(", ") { (k, v) -> "$k: ${formatErrorElement(v)}" }.trim()
    }

    private fun computeRetryAfterMs(response: HttpResponse): Long {
        val retryAfterSec = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
        if (retryAfterSec != null && retryAfterSec > 0L) {
            return retryAfterSec * 1_000L
        }
        val resetEpochSec = response.headers["X-RateLimit-Reset"]?.toLongOrNull()
        if (resetEpochSec != null) {
            val deltaMs = resetEpochSec * 1_000L - nowEpochMillis()
            if (deltaMs > 0L) return deltaMs
        }
        return DEFAULT_RATE_LIMIT_RETRY_MS
    }

    private fun validateI2iDimensions(width: Int, height: Int, inlineUpscaleFactor: Int) {
        if (width <= 0 || height <= 0) {
            throw HordeCallException(FrankenTileError.InvalidDimensions("Tile dimensions must be positive."))
        }
        if (width > AppSettings.MAX_I2I_INPUT_DIMENSION || height > AppSettings.MAX_I2I_INPUT_DIMENSION) {
            throw HordeCallException(
                FrankenTileError.InvalidDimensions(
                    "i2i tile input ${width}x${height} exceeds ${AppSettings.MAX_I2I_INPUT_DIMENSION}x${AppSettings.MAX_I2I_INPUT_DIMENSION}.",
                ),
            )
        }
        val outW = width * inlineUpscaleFactor
        val outH = height * inlineUpscaleFactor
        if (outW > AppSettings.MAX_I2I_OUTPUT_DIMENSION || outH > AppSettings.MAX_I2I_OUTPUT_DIMENSION) {
            throw HordeCallException(
                FrankenTileError.InvalidDimensions(
                    "i2i output ${outW}x${outH} exceeds ${AppSettings.MAX_I2I_OUTPUT_DIMENSION}x${AppSettings.MAX_I2I_OUTPUT_DIMENSION}.",
                ),
            )
        }
    }

    private fun composePrompt(positive: String, negative: String): String {
        val pos = positive.trim()
        val neg = negative.trim()
        return if (neg.isEmpty()) pos else "$pos ### $neg"
    }

    private fun InterrogationStatusDto.toDomain(id: HordeTaskId): InterrogationResult {
        val results = linkedMapOf<String, String>()
        var caption: String? = null
        for (formResult in forms) {
            val element = formResult.result ?: continue
            val isCaptionForm = formResult.form.equals("caption", ignoreCase = true)
            when (element) {
                is JsonPrimitive -> {
                    val value = element.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                    if (isCaptionForm) {
                        caption = value
                    } else {
                        results[formResult.form] = value
                    }
                }
                is JsonObject -> {
                    if (isCaptionForm) {
                        val cap = (element["caption"] as? JsonPrimitive)?.contentOrNull
                            ?: (element[formResult.form] as? JsonPrimitive)?.contentOrNull
                        if (!cap.isNullOrBlank()) caption = cap
                    } else {
                        for ((key, value) in element) {
                            val str = (value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                            if (key.equals("caption", ignoreCase = true)) {
                                caption = str
                            } else {
                                val mappedKey = if (key == "url" || key == "img" || key == "image") {
                                    formResult.form
                                } else {
                                    key
                                }
                                results[mappedKey] = str
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        return InterrogationResult(
            id = id,
            state = parseInterrogationState(state),
            resultImageUrlsOrBase64 = results,
            caption = caption,
        )
    }

    private fun parseInterrogationState(raw: String): InterrogationState =
        when (raw.trim().lowercase()) {
            "waiting" -> InterrogationState.WAITING
            "processing" -> InterrogationState.PROCESSING
            "done" -> InterrogationState.DONE
            "cancelled", "canceled" -> InterrogationState.CANCELLED
            "faulted" -> InterrogationState.FAULTED
            "partial" -> InterrogationState.PARTIAL
            else -> InterrogationState.PROCESSING
        }

    companion object {
        const val DEFAULT_CLIENT_AGENT = "FrankenTile:0.1.0:https://github.com/horndogcop/frankentile"
        private const val DEFAULT_RATE_LIMIT_RETRY_MS = 5_000L

        val DEFAULT_HORDE_JSON: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    }
}
