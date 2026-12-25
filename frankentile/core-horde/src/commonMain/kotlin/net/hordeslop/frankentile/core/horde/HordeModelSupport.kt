// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.core.model.HordeModelRequirements
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import kotlin.math.roundToInt

/**
 * Pure compatibility and restriction rules derived from `models.aihorde.net` and
 * Haidra-Org's AI-Horde / hordelib contracts for `source_processing = "img2img"`.
 */
object HordeModelCompatibility {

    /**
     * Baselines whose hordelib inference pipelines have no source-image img2img wiring
     * (only `EMPTY_LATENT`), or are incompatible with maskless img2img upscaling.
     */
    val NON_IMG2IMG_BASELINES: Set<String> = setOf(
        "qwen_image",
        "z_image_turbo",
        "anima",
        "krea2_turbo",
        "moss_image",
    )

    fun isInpaintingOnly(
        modelName: String,
        inpaintingFlag: Boolean?,
    ): Boolean {
        if (inpaintingFlag == true) return true
        // Fallback heuristic only when the model reference has no record for this model.
        return inpaintingFlag == null && modelName.contains("inpainting", ignoreCase = true)
    }

    fun isImg2ImgSupported(
        modelName: String,
        baseline: String?,
        inpaintingFlag: Boolean?,
    ): Boolean {
        if (isInpaintingOnly(modelName, inpaintingFlag)) return false
        val normalizedBaseline = baseline?.trim()?.lowercase()
        if (normalizedBaseline != null && normalizedBaseline in NON_IMG2IMG_BASELINES) return false
        return true
    }

    fun filterImg2ImgSupported(models: List<HordeModelInfo>): List<HordeModelInfo> =
        models.filter { it.supportsImg2Img && !it.inpaintingOnly }

    fun parseRequirements(raw: JsonObject?): HordeModelRequirements? {
        if (raw == null || raw.isEmpty()) return null
        val minSteps = raw.intField("min_steps")
        val maxSteps = raw.intField("max_steps")
        val cfgScale = raw.floatField("cfg_scale")
        val minCfgScale = raw.floatField("min_cfg_scale")
        val maxCfgScale = raw.floatField("max_cfg_scale")
        val clipSkip = raw.intField("clip_skip")
        val samplers = raw.stringListField("samplers")
        val schedulers = raw.stringListField("schedulers")
        val req = HordeModelRequirements(
            minSteps = minSteps,
            maxSteps = maxSteps,
            cfgScale = cfgScale,
            minCfgScale = minCfgScale,
            maxCfgScale = maxCfgScale,
            clipSkip = clipSkip,
            samplers = samplers,
            schedulers = schedulers,
        )
        return req.takeIf {
            it.minSteps != null ||
                it.maxSteps != null ||
                it.cfgScale != null ||
                it.minCfgScale != null ||
                it.maxCfgScale != null ||
                it.clipSkip != null ||
                it.samplers.isNotEmpty() ||
                it.schedulers.isNotEmpty()
        }
    }

    fun formatBaselineLabel(baseline: String?): String = when (baseline?.trim()?.lowercase()) {
        null, "" -> "Unknown"
        "stable_diffusion_1" -> "SD 1.5"
        "stable_diffusion_2_512" -> "SD 2 (512)"
        "stable_diffusion_2_768" -> "SD 2.1 (768)"
        "stable_diffusion_xl" -> "SDXL"
        "stable_cascade" -> "Stable Cascade"
        "flux_1", "flux_schnell", "flux_dev" -> "Flux"
        "qwen_image" -> "Qwen-Image"
        "z_image_turbo" -> "Z-Image"
        "krea2_turbo" -> "Krea 2"
        "moss_image" -> "MOSS"
        "anima" -> "Anima"
        "infer" -> "Inferred"
        else -> baseline
    }

    fun formatRequirementsSummary(req: HordeModelRequirements?): String? {
        if (req == null) return null
        val minSteps = req.minSteps
        val maxSteps = req.maxSteps
        val cfgScale = req.cfgScale
        val minCfgScale = req.minCfgScale
        val maxCfgScale = req.maxCfgScale
        val clipSkip = req.clipSkip
        val parts = buildList {
            when {
                minSteps != null && maxSteps != null -> {
                    if (minSteps == maxSteps) add("steps $minSteps") else add("steps $minSteps–$maxSteps")
                }
                minSteps != null -> add("steps ≥ $minSteps")
                maxSteps != null -> add("steps ≤ $maxSteps")
            }
            when {
                cfgScale != null -> add("CFG ${formatCleanFloat(cfgScale)}")
                minCfgScale != null && maxCfgScale != null -> {
                    if (minCfgScale == maxCfgScale) {
                        add("CFG ${formatCleanFloat(minCfgScale)}")
                    } else {
                        add("CFG ${formatCleanFloat(minCfgScale)}–${formatCleanFloat(maxCfgScale)}")
                    }
                }
                minCfgScale != null -> add("CFG ≥ ${formatCleanFloat(minCfgScale)}")
                maxCfgScale != null -> add("CFG ≤ ${formatCleanFloat(maxCfgScale)}")
            }
            if (clipSkip != null) {
                add("clip skip $clipSkip")
            }
            if (req.samplers.isNotEmpty()) {
                val preview = req.samplers.take(2).joinToString(", ")
                val suffix = if (req.samplers.size > 2) " +${req.samplers.size - 2}" else ""
                add("samplers: $preview$suffix")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun checkCompatibilityIssues(
        mode: UpscaleModeConfig.Img2Img,
        model: HordeModelInfo?,
    ): List<String> {
        val req = model?.requirements ?: return emptyList()
        val minSteps = req.minSteps
        val maxSteps = req.maxSteps
        val cfgScale = req.cfgScale
        val minCfgScale = req.minCfgScale
        val maxCfgScale = req.maxCfgScale
        return buildList {
            if (minSteps != null && mode.steps < minSteps) {
                add("Steps (${mode.steps}) below model minimum ($minSteps).")
            }
            if (maxSteps != null && mode.steps > maxSteps) {
                add("Steps (${mode.steps}) above model maximum ($maxSteps).")
            }
            if (cfgScale != null && kotlin.math.abs(mode.cfgScale - cfgScale) > 0.05f) {
                add("Model recommends CFG ${formatCleanFloat(cfgScale)} (currently ${formatCleanFloat(mode.cfgScale)}).")
            } else {
                if (minCfgScale != null && mode.cfgScale < minCfgScale) {
                    add("CFG (${formatCleanFloat(mode.cfgScale)}) below model minimum (${formatCleanFloat(minCfgScale)}).")
                }
                if (maxCfgScale != null && mode.cfgScale > maxCfgScale) {
                    add("CFG (${formatCleanFloat(mode.cfgScale)}) above model maximum (${formatCleanFloat(maxCfgScale)}).")
                }
            }
        }
    }

    fun clampToModelRequirements(
        mode: UpscaleModeConfig.Img2Img,
        model: HordeModelInfo?,
    ): UpscaleModeConfig.Img2Img {
        val req = model?.requirements ?: return mode
        val minSteps = req.minSteps
        val maxSteps = req.maxSteps
        val cfgScale = req.cfgScale
        val minCfgScale = req.minCfgScale
        val maxCfgScale = req.maxCfgScale

        var nextSteps = mode.steps
        if (minSteps != null && nextSteps < minSteps) nextSteps = minSteps
        if (maxSteps != null && nextSteps > maxSteps) nextSteps = maxSteps
        nextSteps = nextSteps.coerceIn(1, 150)

        var nextCfg = cfgScale ?: mode.cfgScale
        if (cfgScale == null) {
            if (minCfgScale != null && nextCfg < minCfgScale) nextCfg = minCfgScale
            if (maxCfgScale != null && nextCfg > maxCfgScale) nextCfg = maxCfgScale
        }
        nextCfg = nextCfg.coerceIn(1f, 30f)

        return mode.copy(steps = nextSteps, cfgScale = nextCfg)
    }

    private fun JsonObject.intField(key: String): Int? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.intOrNull ?: prim.doubleOrNull?.roundToInt()
    }

    private fun JsonObject.floatField(key: String): Float? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.floatOrNull
    }

    private fun JsonObject.stringListField(key: String): List<String> {
        val arr = this[key] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    }

    private fun formatCleanFloat(value: Float): String {
        val rounded = (value * 10f).roundToInt() / 10f
        return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
    }
}
