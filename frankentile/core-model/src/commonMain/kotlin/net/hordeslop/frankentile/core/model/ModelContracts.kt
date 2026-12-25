// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.model

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

@Serializable
@JvmInline
value class JobId(val value: String)

@Serializable
@JvmInline
value class TileId(val value: String)

@Serializable
@JvmInline
value class HordeTaskId(val value: String)

@Serializable
data class ImageMetadata(
    val width: Int,
    val height: Int,
    val hasAlpha: Boolean,
    val sourceFormat: UploadFormat = UploadFormat.PNG,
    val fileName: String? = null,
)

@Serializable
enum class UploadFormat {
    WEBP,
    PNG,
    JPEG,
}

@Serializable
enum class ExportFormat {
    MATCH_SOURCE,
    WEBP,
    PNG,
    JPEG,
}

@Serializable
enum class EdgePaddingMode {
    MIRROR_REFLECT,
    CLAMP_EDGE,
    ZERO_TRANSPARENT,
}

@Serializable
enum class FeatherCurve {
    COSINE,
    SMOOTHSTEP,
    LINEAR,
}

@Serializable
enum class ColorMatchMode {
    NONE,
    LINEAR_GAIN_OFFSET,
    OVERLAP_MEAN_SHIFT,
}

@Serializable
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

@Serializable
enum class NavigationLayoutMode {
    ADAPTIVE,
    TOP_TABS,
    BOTTOM_BAR,
    MENU_DRIVEN,
}

@Serializable
enum class DiagnosticOverlayMode {
    FEATHERED,
    HARD_CUT,
    WEIGHT_HEATMAP,
}

@Serializable
enum class AlchemistUpscaler(
    val apiName: String,
    val scaleFactor: Int,
) {
    REAL_ESRGAN_X4_PLUS("RealESRGAN_x4plus", 4),
    REAL_ESRGAN_X2_PLUS("RealESRGAN_x2plus", 2),
    REAL_ESRGAN_X4_ANIME_6B("RealESRGAN_x4plus_anime_6B", 4),
    NMKD_SIAX("NMKD_Siax", 4),
    ANIME_SHARP_4X("4x_AnimeSharp", 4),
    NOMOS_8K_SC_4X("4xNomos8kSC", 4),
    LSDIR_PLUS_4X("4xLSDIRplus", 4),
    NOMOS_WEB_PHOTO_REAL_PLKSR_4X("4xNomosWebPhoto_RealPLKSR", 4),
    NOMOS2_REAL_PLKSR_DYSAMPLE_4X("4xNomos2_realplksr_dysample", 4),
    NOMOS2_HQ_DAT2_4X("4xNomos2_hq_dat2", 4),
    MODERN_SPANIMATION_V1_2X("2xModernSpanimationV1", 2),
}

@Serializable
enum class AlchemistExtraForm(val apiName: String) {
    GFPGAN("GFPGAN"),
    GFPGAN_V1_3("GFPGANv1.3"),
    CODE_FORMERS("CodeFormers"),
    RESTORE_FORMER("RestoreFormer"),
    STRIP_BACKGROUND("strip_background"),
}

@Serializable
enum class InterrogationState {
    WAITING,
    PROCESSING,
    DONE,
    CANCELLED,
    FAULTED,
    PARTIAL,
}

@Serializable
sealed interface UpscaleModeConfig {
    val scaleFactor: Double

    @Serializable
    data class Alchemist(
        val upscaler: AlchemistUpscaler = AlchemistUpscaler.REAL_ESRGAN_X4_PLUS,
        val extraForms: List<AlchemistExtraForm> = emptyList(),
        val finalResizeWidth: Int? = null,
        val finalResizeHeight: Int? = null,
        val targetScaleFactor: Double? = null,
    ) : UpscaleModeConfig {
        init {
            require(finalResizeWidth == null || finalResizeWidth > 0) { "finalResizeWidth must be positive" }
            require(finalResizeHeight == null || finalResizeHeight > 0) { "finalResizeHeight must be positive" }
            require(
                targetScaleFactor == null ||
                    (targetScaleFactor.isFinite() && targetScaleFactor in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR),
            ) {
                "targetScaleFactor must be between ${AppSettings.MIN_SCALE_FACTOR} and ${AppSettings.MAX_SCALE_FACTOR}"
            }
        }

        override val scaleFactor: Double get() = targetScaleFactor ?: upscaler.scaleFactor.toDouble()
    }

    @Serializable
    data class Img2Img(
        val model: String = "stable_diffusion",
        val prompt: String = "",
        val negativePrompt: String = "",
        val denoisingStrength: Float = 0.35f,
        val steps: Int = 20,
        val cfgScale: Float = 7.0f,
        val sharedSeed: String = "",
        val useSharedSeed: Boolean = true,
        val inlinePostProcessing: List<String> = emptyList(),
        val inlineUpscaleFactor: Double = 1.0,
        val nsfw: Boolean = false,
        val censorNsfw: Boolean = true,
    ) : UpscaleModeConfig {
        init {
            require(denoisingStrength in 0f..1f) { "denoisingStrength must be in 0..1" }
            require(steps > 0) { "steps must be positive" }
            require(cfgScale > 0f) { "cfgScale must be positive" }
            require(
                inlineUpscaleFactor.isFinite() &&
                    inlineUpscaleFactor in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR,
            ) {
                "inlineUpscaleFactor must be between ${AppSettings.MIN_SCALE_FACTOR} and ${AppSettings.MAX_SCALE_FACTOR}"
            }
        }

        override val scaleFactor: Double get() = inlineUpscaleFactor
    }
}

@Serializable
data class TileConfig(
    val tileSize: Int = 512,
    val overlap: Int = 64,
    val scaleFactor: Double = 4.0,
    val edgePaddingMode: EdgePaddingMode = EdgePaddingMode.MIRROR_REFLECT,
    val featherCurve: FeatherCurve = FeatherCurve.COSINE,
    val featherWidthPx: Int = 64,
    val colorMatchMode: ColorMatchMode = ColorMatchMode.LINEAR_GAIN_OFFSET,
    val colorMatchClamp: Float = 0.15f,
    val uploadFormat: UploadFormat = UploadFormat.WEBP,
    val uploadQuality: Int = 92,
    val stripTransparentRgb: Boolean = true,
) {
    init {
        require(tileSize >= 64 && tileSize % 64 == 0) { "tileSize must be a positive multiple of 64" }
        require(overlap >= 0 && overlap < tileSize / 2) { "overlap must be in [0, tileSize / 2)" }
        require(scaleFactor.isFinite() && scaleFactor in AppSettings.MIN_SCALE_FACTOR..AppSettings.MAX_SCALE_FACTOR) {
            "scaleFactor must be between ${AppSettings.MIN_SCALE_FACTOR} and ${AppSettings.MAX_SCALE_FACTOR}"
        }
        require(featherWidthPx >= 0) { "featherWidthPx must be non-negative" }
        require(colorMatchClamp in 0f..1f) { "colorMatchClamp must be in 0..1" }
        require(uploadQuality in 1..100) { "uploadQuality must be in 1..100" }
    }

    val stride: Int get() = tileSize - overlap
}

@Serializable
data class TileRect(
    val id: TileId,
    val col: Int,
    val row: Int,
    val srcX: Int,
    val srcY: Int,
    val srcWidth: Int,
    val srcHeight: Int,
    val padLeft: Int,
    val padTop: Int,
    val padRight: Int,
    val padBottom: Int,
    val targetX: Int,
    val targetY: Int,
    val targetWidth: Int,
    val targetHeight: Int,
    val requestWidth: Int = 0,
    val requestHeight: Int = 0,
) {
    val paddedWidth: Int get() = srcWidth + padLeft + padRight
    val paddedHeight: Int get() = srcHeight + padTop + padBottom
    val effectiveRequestWidth: Int get() = if (requestWidth > 0) requestWidth else targetWidth
    val effectiveRequestHeight: Int get() = if (requestHeight > 0) requestHeight else targetHeight
}

@Serializable
data class TilePlan(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val cols: Int,
    val rows: Int,
    val config: TileConfig,
    val tiles: List<TileRect>,
) {
    val totalTiles: Int get() = tiles.size
}

@Serializable
data class TileOverride(
    val seed: String? = null,
    val denoisingStrength: Float? = null,
    val upscaler: AlchemistUpscaler? = null,
)

@Serializable
enum class JobStatus {
    IDLE,
    PLANNING,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
enum class TileStatus {
    QUEUED,
    SUBMITTING,
    PENDING,
    DOWNLOADING,
    COMPLETED,
    BLENDED,
    FAILED,
    CANCELLED,
}

@Serializable
data class ExportConfig(
    val format: ExportFormat = ExportFormat.MATCH_SOURCE,
    val quality: Int = 92,
    val stripMetadata: Boolean = true,
) {
    init {
        require(quality in 1..100) { "quality must be in 1..100" }
    }
}

@Serializable
data class RateLimitState(
    val limit: Int? = null,
    val remaining: Int? = null,
    val resetEpochSeconds: Long? = null,
    val retryAfterSeconds: Long? = null,
)

@Serializable
data class HordeModelRequirements(
    val minSteps: Int? = null,
    val maxSteps: Int? = null,
    val cfgScale: Float? = null,
    val minCfgScale: Float? = null,
    val maxCfgScale: Float? = null,
    val clipSkip: Int? = null,
    val samplers: List<String> = emptyList(),
    val schedulers: List<String> = emptyList(),
)

@Serializable
data class HordeModelInfo(
    val name: String,
    val workerCount: Int,
    val queued: Float = 0f,
    val etaSeconds: Int = 0,
    val baseline: String? = null,
    val style: String? = null,
    val nsfw: Boolean = false,
    val inpaintingOnly: Boolean = false,
    val supportsImg2Img: Boolean = true,
    val nativeResolution: Int? = null,
    val requirements: HordeModelRequirements? = null,
)

@Serializable
data class ActiveGenerations(
    val text: List<String> = emptyList(),
    val image: List<String> = emptyList(),
    val alchemy: List<String> = emptyList(),
)

@Serializable
data class UserQuota(
    val username: String? = null,
    val kudos: Double = 0.0,
    val evaluatingKudos: Double = 0.0,
    val concurrency: Int = 1,
    val sharedKeyIds: List<String> = emptyList(),
    val activeGenerations: ActiveGenerations = ActiveGenerations(),
)

@Serializable
data class DryRunEstimate(
    val kudos: Double,
    val resolvedModel: String?,
    val resolvedWidth: Int?,
    val resolvedHeight: Int?,
)

@Serializable
data class AppSettings(
    val hordeBaseUrl: String = DEFAULT_HORDE_BASE_URL,
    val trustedWorkers: Boolean = false,
    val slowWorkers: Boolean = true,
    val maxConcurrentTiles: Int = 2,
    val minPollIntervalMs: Long = 2_000L,
    val maxPollIntervalMs: Long = 15_000L,
    val autoRetryCount: Int = 2,
    val keepScreenAwake: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val navigationLayoutMode: NavigationLayoutMode = NavigationLayoutMode.ADAPTIVE,
    val defaultTileConfig: TileConfig = TileConfig(),
    val defaultExportConfig: ExportConfig = ExportConfig(),
) {
    init {
        require(maxConcurrentTiles >= 1) { "maxConcurrentTiles must be at least 1" }
        require(minPollIntervalMs >= 100L) { "minPollIntervalMs must be at least 100ms" }
        require(maxPollIntervalMs >= minPollIntervalMs) { "maxPollIntervalMs must be >= minPollIntervalMs" }
        require(autoRetryCount in 0..5) { "autoRetryCount must be in 0..5" }
    }

    companion object {
        const val DEFAULT_HORDE_BASE_URL = "https://aihorde.net/api/v2"
        const val DEFAULT_MODEL_REFERENCE_URL = "https://models.aihorde.net"
        const val ANONYMOUS_API_KEY = "0000000000"
        const val MAX_I2I_INPUT_DIMENSION = 2048
        const val MAX_I2I_OUTPUT_DIMENSION = 4096
        const val MIN_SCALE_FACTOR = 0.25
        const val MAX_SCALE_FACTOR = 4.0
        const val MAX_ALCHEMIST_PIXELS = 3072 * 3072
        const val MAX_ALCHEMIST_SERVER_TILES = 255
    }
}

sealed interface FrankenTileError {
    data class Network(val message: String) : FrankenTileError
    data class BadRequest(
        val message: String,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : FrankenTileError
    data class RateLimited(val retryAfterMs: Long) : FrankenTileError
    data object InvalidApiKey : FrankenTileError
    data object InsufficientKudos : FrankenTileError
    data class NoActiveWorkers(val model: String) : FrankenTileError
    data class InvalidDimensions(val reason: String) : FrankenTileError
    data class InvalidEndpointUrl(val reason: String) : FrankenTileError
    data class WorkerFaulted(val message: String) : FrankenTileError
    data object TaskExpired : FrankenTileError
    data object DecodeFailed : FrankenTileError
    data object StorageFull : FrankenTileError
    data object CorsOrBlockedHint : FrankenTileError
    data object Cancelled : FrankenTileError
}

fun FrankenTileError.toReadableMessage(): String = when (this) {
    is FrankenTileError.Network -> "Network error: $message"
    is FrankenTileError.BadRequest -> {
        val details = fieldErrors.entries.joinToString("; ") { (field, reason) -> "$field: $reason" }
        if (details.isNotEmpty()) {
            "Bad request: $message ($details)"
        } else {
            "Bad request: $message"
        }
    }
    is FrankenTileError.RateLimited -> "Rate limited. Waiting ${(retryAfterMs + 999L) / 1_000L}s before retrying."
    FrankenTileError.InvalidApiKey -> "Invalid API key. Check Settings or clear the key to use anonymous access."
    FrankenTileError.InsufficientKudos -> "Insufficient kudos for this request."
    is FrankenTileError.NoActiveWorkers -> "No active workers available for model '$model'."
    is FrankenTileError.InvalidDimensions -> "Invalid tile dimensions: $reason"
    is FrankenTileError.InvalidEndpointUrl -> "Invalid endpoint URL: $reason"
    is FrankenTileError.WorkerFaulted -> "Worker faulted: $message"
    FrankenTileError.TaskExpired -> "The AI Horde task expired (20-minute TTL). Retry the tile."
    FrankenTileError.DecodeFailed -> "Could not decode image bytes."
    FrankenTileError.StorageFull -> "Local storage is full. Purge unused cache in Settings."
    FrankenTileError.CorsOrBlockedHint -> "Request blocked or CORS error. Check browser extensions or custom endpoint URL."
    FrankenTileError.Cancelled -> "Job cancelled. Any returned partial results were saved locally."
}
