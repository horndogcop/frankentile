// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Internal wire DTOs matching AI Horde v2 swagger.json & models.aihorde.net v2 schemas. */

@Serializable
internal data class ActiveGenerationsDto(
    val text: List<String> = emptyList(),
    val image: List<String> = emptyList(),
    val alchemy: List<String> = emptyList(),
)

@Serializable
internal data class FindUserDto(
    val username: String? = null,
    val kudos: Double = 0.0,
    @SerialName("evaluating_kudos") val evaluatingKudos: Double = 0.0,
    val concurrency: Int = 1,
    @SerialName("sharedkey_ids") val sharedKeyIds: List<String> = emptyList(),
    @SerialName("active_generations") val activeGenerations: ActiveGenerationsDto = ActiveGenerationsDto(),
)

@Serializable
internal data class ModelStatusDto(
    val name: String,
    val count: Int = 0,
    val queued: Float = 0f,
    val eta: Int = 0,
)

@Serializable
internal data class ModelReferenceRecordDto(
    val name: String = "",
    val baseline: String? = null,
    val inpainting: Boolean? = null,
    val style: String? = null,
    val nsfw: Boolean = false,
    val requirements: JsonObject? = null,
)

@Serializable
internal data class ImageBaselineRecordDto(
    val name: String,
    @SerialName("native_resolution") val nativeResolution: Int? = null,
)

@Serializable
internal data class ImageBaselinesResponseDto(
    val items: List<ImageBaselineRecordDto> = emptyList(),
)

@Serializable
internal data class InterrogationFormDto(
    val name: String,
)

@Serializable
internal data class InterrogationSubmitRequestDto(
    val forms: List<InterrogationFormDto>,
    @SerialName("source_image") val sourceImage: String,
    @SerialName("trusted_workers") val trustedWorkers: Boolean = false,
    @SerialName("slow_workers") val slowWorkers: Boolean = true,
)

@Serializable
internal data class AsyncAcceptedDto(
    val id: String,
)

@Serializable
internal data class InterrogationFormResultDto(
    val form: String,
    val state: String,
    val result: kotlinx.serialization.json.JsonElement? = null,
)

@Serializable
internal data class InterrogationStatusDto(
    val state: String,
    val forms: List<InterrogationFormResultDto> = emptyList(),
)

@Serializable
internal data class GenerationParamsDto(
    val width: Int,
    val height: Int,
    val steps: Int,
    @SerialName("cfg_scale") val cfgScale: Float,
    @SerialName("denoising_strength") val denoisingStrength: Float,
    val seed: String? = null,
    val n: Int = 1,
    @SerialName("post_processing") val postProcessing: List<String> = emptyList(),
)

@Serializable
internal data class GenerationSubmitRequestDto(
    val prompt: String,
    val params: GenerationParamsDto,
    val models: List<String>,
    val nsfw: Boolean = false,
    @SerialName("censor_nsfw") val censorNsfw: Boolean = true,
    @SerialName("trusted_workers") val trustedWorkers: Boolean = false,
    @SerialName("slow_workers") val slowWorkers: Boolean = true,
    val r2: Boolean = true,
    @SerialName("dry_run") val dryRun: Boolean = false,
    @SerialName("source_image") val sourceImage: String? = null,
    @SerialName("source_processing") val sourceProcessing: String? = null,
)

@Serializable
internal data class DryRunResolvedParamsDto(
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
internal data class DryRunResolvedDto(
    val models: List<String> = emptyList(),
    val params: DryRunResolvedParamsDto? = null,
)

@Serializable
internal data class DryRunResponseDto(
    val kudos: Double = 0.0,
    val resolved: DryRunResolvedDto? = null,
)

@Serializable
internal data class GenerationCheckDto(
    val done: Boolean = false,
    val faulted: Boolean = false,
    @SerialName("wait_time") val waitTime: Int = 0,
    @SerialName("queue_position") val queuePosition: Int = 0,
    val finished: Int = 0,
    val processing: Int = 0,
)

@Serializable
internal data class GenerationImageDto(
    val img: String,
    val worker: String? = null,
    val seed: String? = null,
    val censored: Boolean = false,
)

@Serializable
internal data class GenerationStatusDto(
    val generations: List<GenerationImageDto> = emptyList(),
    val faulted: Boolean = false,
    val done: Boolean = false,
)

@Serializable
internal data class HordeErrorBodyDto(
    val message: String? = null,
    val rc: String? = null,
    val errors: JsonObject? = null,
)
