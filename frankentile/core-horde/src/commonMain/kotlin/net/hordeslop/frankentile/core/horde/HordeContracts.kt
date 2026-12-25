// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import kotlinx.coroutines.flow.StateFlow
import net.hordeslop.frankentile.core.model.AlchemistExtraForm
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.DryRunEstimate
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.HordeTaskId
import net.hordeslop.frankentile.core.model.InterrogationState
import net.hordeslop.frankentile.core.model.RateLimitState
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.UserQuota

/**
 * Validated AI Horde endpoint policy: requires https://, allowing http://localhost and
 * http://127.0.0.1 only for local development/testing.
 */
interface HordeEndpointValidator {
    fun validate(rawUrl: String): Result<String>
}

/**
 * Shared pacer tracking live CORS-exposed headers:
 * - X-RateLimit-Reset: Unix epoch seconds
 * - Retry-After: delta seconds (may appear on HTTP 200 OK)
 * - X-RateLimit-Limit / X-RateLimit-Remaining
 */
interface RateLimitPacer {
    val state: StateFlow<RateLimitState>
    suspend fun awaitPermit(minIntervalMs: Long, maxIntervalMs: Long)
    fun recordHeaders(
        limit: Int?,
        remaining: Int?,
        resetEpochSeconds: Long?,
        retryAfterSeconds: Long?,
    )
}

data class InterrogationResult(
    val id: HordeTaskId,
    val state: InterrogationState,
    val resultImageUrlsOrBase64: Map<String, String> = emptyMap(),
    val caption: String? = null,
)

data class GenerationCheckResult(
    val done: Boolean,
    val faulted: Boolean,
    val waitTimeSeconds: Int,
    val queuePosition: Int,
    val finished: Int,
    val processing: Int,
)

data class GenerationImageResult(
    val imageUrlOrBase64: String,
    val workerName: String?,
    val seed: String?,
    val censored: Boolean = false,
)

/**
 * AI Horde v2 client contract. Full Ktor implementation lands in Stage 3.
 *
 * Verified server constraints (Haidra-Org/ai-horde):
 * - Alchemist & i2i source_image accept raw base64 ONLY (no data:image/...;base64, prefix).
 * - Alchemist caps: 3072x3072 px, 255 512x512 tiles, waiting queue cap concurrency * 10.
 * - Server re-encodes uploaded source images to R2 WebP q=50.
 * - i2i caps: max 2048x2048 input per tile, max 4096x4096 output.
 * - estimateI2iCost / submitImg2Img width & height specify the desired output size (multiples of 64).
 */
interface HordeClient {
    val rateLimitState: StateFlow<RateLimitState>

    suspend fun findUser(
        apiKey: String,
        fieldsOnly: String? = null,
    ): Result<UserQuota>

    suspend fun fetchImageModels(forceRefresh: Boolean = false): Result<List<HordeModelInfo>>

    suspend fun estimateI2iCost(
        apiKey: String,
        width: Int,
        height: Int,
        mode: UpscaleModeConfig.Img2Img,
    ): Result<DryRunEstimate>

    suspend fun submitAlchemist(
        apiKey: String,
        rawBase64Image: String,
        upscaler: AlchemistUpscaler,
        extraForms: List<AlchemistExtraForm>,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId>

    suspend fun submitAutoCaption(
        apiKey: String,
        rawBase64Image: String,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId>

    suspend fun getInterrogationStatus(id: HordeTaskId): Result<InterrogationResult>

    suspend fun cancelInterrogation(id: HordeTaskId): Result<InterrogationResult>

    suspend fun submitImg2Img(
        apiKey: String,
        rawBase64Image: String,
        width: Int,
        height: Int,
        mode: UpscaleModeConfig.Img2Img,
        seed: String,
        trustedWorkers: Boolean,
        slowWorkers: Boolean,
    ): Result<HordeTaskId>

    suspend fun checkGeneration(id: HordeTaskId): Result<GenerationCheckResult>

    suspend fun getGenerationStatus(id: HordeTaskId): Result<List<GenerationImageResult>>

    suspend fun cancelGeneration(id: HordeTaskId): Result<List<GenerationImageResult>>

    suspend fun downloadBytes(url: String): Result<ByteArray>
}
