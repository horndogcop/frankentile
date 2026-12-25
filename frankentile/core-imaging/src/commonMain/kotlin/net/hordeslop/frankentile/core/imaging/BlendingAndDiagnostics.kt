// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.imaging

import kotlinx.coroutines.yield
import net.hordeslop.frankentile.core.model.ColorMatchMode
import net.hordeslop.frankentile.core.model.FeatherCurve
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.platform.RawPixelImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class DefaultFeatherMask : FeatherMask {
    override fun weightAt(
        x: Int,
        y: Int,
        tileWidth: Int,
        tileHeight: Int,
        overlapPx: Int,
        curve: FeatherCurve,
        hasLeftNeighbor: Boolean,
        hasTopNeighbor: Boolean,
        hasRightNeighbor: Boolean,
        hasBottomNeighbor: Boolean,
    ): Float {
        if (overlapPx <= 0) return 1f

        var weight = 1f
        if (hasLeftNeighbor && x < overlapPx) {
            weight = min(weight, evaluateCurve(rampProgress(x, overlapPx), curve))
        }
        if (hasRightNeighbor && x >= tileWidth - overlapPx) {
            val distFromEdge = (tileWidth - 1) - x
            weight = min(weight, evaluateCurve(rampProgress(distFromEdge, overlapPx), curve))
        }
        if (hasTopNeighbor && y < overlapPx) {
            weight = min(weight, evaluateCurve(rampProgress(y, overlapPx), curve))
        }
        if (hasBottomNeighbor && y >= tileHeight - overlapPx) {
            val distFromEdge = (tileHeight - 1) - y
            weight = min(weight, evaluateCurve(rampProgress(distFromEdge, overlapPx), curve))
        }
        return weight.coerceIn(MIN_POSITIVE_WEIGHT, 1f)
    }

    private fun rampProgress(distanceFromEdge: Int, overlapPx: Int): Float =
        ((distanceFromEdge + 0.5f) / overlapPx.toFloat()).coerceIn(0f, 1f)

    private fun evaluateCurve(t: Float, curve: FeatherCurve): Float = when (curve) {
        FeatherCurve.LINEAR -> t
        FeatherCurve.COSINE -> cosineLut[(t * COSINE_LUT_SIZE).toInt().coerceIn(0, COSINE_LUT_SIZE)]
        FeatherCurve.SMOOTHSTEP -> t * t * (3f - 2f * t)
    }

    private companion object {
        const val MIN_POSITIVE_WEIGHT = 1e-4f
        const val COSINE_LUT_SIZE = 256
        val cosineLut: FloatArray = FloatArray(COSINE_LUT_SIZE + 1) { i ->
            (0.5 - 0.5 * cos(PI * (i.toDouble() / COSINE_LUT_SIZE.toDouble()))).toFloat()
        }
    }
}

/**
 * Matches each tile's linear-RGB channel statistics against the ORIGINAL source image
 * (never chained neighbor-to-neighbor) to eliminate brightness and saturation drift across
 * large grids.
 */
class DefaultColorMatcher(
    private val resizer: ImageResizer = DefaultImageResizer(),
) : ColorMatcher {
    override fun matchToSource(
        tile: RawPixelImage,
        sourceReference: RawPixelImage,
        mode: ColorMatchMode,
        clampStrength: Float,
    ): RawPixelImage {
        val clamp = clampStrength.coerceIn(0f, 1f)
        if (mode == ColorMatchMode.NONE || clamp == 0f) {
            return tile.copy(rgba = tile.rgba.copyOf())
        }

        val alignedRef = if (sourceReference.width == tile.width && sourceReference.height == tile.height) {
            sourceReference
        } else {
            resizer.resize(sourceReference, tile.width, tile.height)
        }

        val tileStats = computeLinearStats(tile)
        val refStats = computeLinearStats(alignedRef)
        if (tileStats.count == 0 || refStats.count == 0) {
            return tile.copy(rgba = tile.rgba.copyOf())
        }

        val gains = FloatArray(3) { c ->
            if (mode == ColorMatchMode.OVERLAP_MEAN_SHIFT || tileStats.std[c] < MIN_STD) {
                1f
            } else {
                (refStats.std[c] / tileStats.std[c]).coerceIn(1f - clamp, 1f + clamp)
            }
        }
        val shifts = FloatArray(3) { c ->
            (refStats.mean[c] - tileStats.mean[c]).coerceIn(-clamp, clamp)
        }

        val out = tile.rgba.copyOf()
        var i = 0
        while (i < out.size) {
            val alpha = PixelOps.byteToInt(out[i + 3])
            if (alpha > 0) {
                for (c in 0 until 3) {
                    val value = PixelOps.srgbToLinear(out[i + c])
                    val matched = when (mode) {
                        ColorMatchMode.NONE -> value
                        ColorMatchMode.OVERLAP_MEAN_SHIFT -> value + shifts[c]
                        ColorMatchMode.LINEAR_GAIN_OFFSET -> {
                            val centered = (value - tileStats.mean[c]) * gains[c] + tileStats.mean[c]
                            centered + shifts[c]
                        }
                    }
                    out[i + c] = PixelOps.linearToSrgb(matched)
                }
            }
            i += 4
        }
        return tile.copy(rgba = out)
    }

    private class ChannelStats(val count: Int, val mean: FloatArray, val std: FloatArray)

    private fun computeLinearStats(image: RawPixelImage): ChannelStats {
        val sum = DoubleArray(3)
        val sumSq = DoubleArray(3)
        var count = 0
        var i = 0
        while (i < image.rgba.size) {
            if (PixelOps.byteToInt(image.rgba[i + 3]) > 0) {
                for (c in 0 until 3) {
                    val v = PixelOps.srgbToLinear(image.rgba[i + c]).toDouble()
                    sum[c] += v
                    sumSq[c] += v * v
                }
                count++
            }
            i += 4
        }
        if (count == 0) return ChannelStats(0, FloatArray(3), FloatArray(3))
        val mean = FloatArray(3) { c -> (sum[c] / count).toFloat() }
        val std = FloatArray(3) { c ->
            val variance = (sumSq[c] / count) - (mean[c].toDouble() * mean[c].toDouble())
            sqrt(max(0.0, variance)).toFloat()
        }
        return ChannelStats(count, mean, std)
    }

    private companion object {
        const val MIN_STD = 1e-4f
    }
}

/**
 * Stitches upscaled tiles into the full output image in bounded horizontal row bands
 * using premultiplied linear-RGB weighted accumulation.
 */
class DefaultStreamingStitcher(
    private val featherMask: FeatherMask = DefaultFeatherMask(),
    private val colorMatcher: ColorMatcher = DefaultColorMatcher(),
    private val resizer: ImageResizer = DefaultImageResizer(),
    private val bandHeightPx: Int = DEFAULT_BAND_HEIGHT_PX,
) : StreamingStitcher {
    init {
        require(bandHeightPx > 0) { "bandHeightPx must be positive" }
    }

    override suspend fun stitch(
        plan: TilePlan,
        tileProvider: suspend (TileRect) -> RawPixelImage,
        sourceReference: RawPixelImage?,
    ): RawPixelImage {
        val outW = plan.outputWidth
        val outH = plan.outputHeight
        val totalPixels = outW.toLong() * outH.toLong()
        require(outW > 0 && outH > 0 && totalPixels <= Int.MAX_VALUE / 4L) {
            "Output canvas ${outW}x${outH} exceeds supported RGBA ByteArray buffer limit."
        }
        val outputBytes = ByteArray(outW * outH * 4)
        val scale = plan.config.scaleFactor
        val featherPx = (min(plan.config.featherWidthPx, plan.config.overlap) * scale).roundToInt()
        var hasAlpha = sourceReference?.hasAlpha == true

        // Keep only tiles intersecting the current row band so peak memory scales with one tile row.
        val activeTiles = LinkedHashMap<String, PreparedTile>()

        var bandTop = 0
        while (bandTop < outH) {
            val bandBottom = min(bandTop + bandHeightPx, outH)
            val currentBandHeight = bandBottom - bandTop
            val bandPixels = outW * currentBandHeight

            val accR = FloatArray(bandPixels)
            val accG = FloatArray(bandPixels)
            val accB = FloatArray(bandPixels)
            val accA = FloatArray(bandPixels)
            val accW = FloatArray(bandPixels)

            for (rect in plan.tiles) {
                val tileTop = rect.targetY
                val tileBottom = rect.targetY + rect.targetHeight
                if (tileBottom <= bandTop || tileTop >= bandBottom) continue

                val entry = activeTiles[rect.id.value] ?: run {
                    val raw = tileProvider(rect)
                    if (raw.hasAlpha) hasAlpha = true
                    val cropped = cropAndAlignTile(raw, rect, scale)
                    val matched = if (sourceReference != null && plan.config.colorMatchMode != ColorMatchMode.NONE) {
                        val croppedSrc = cropRegion(sourceReference, rect.srcX, rect.srcY, rect.srcWidth, rect.srcHeight)
                        colorMatcher.matchToSource(
                            tile = cropped,
                            sourceReference = croppedSrc,
                            mode = plan.config.colorMatchMode,
                            clampStrength = plan.config.colorMatchClamp,
                        )
                    } else {
                        cropped
                    }
                    PreparedTile(rect, matched).also { activeTiles[rect.id.value] = it }
                }
                val img = entry.image

                val yStart = max(tileTop, bandTop)
                val yEnd = min(tileBottom, bandBottom)
                val hasLeft = rect.col > 0
                val hasTop = rect.row > 0
                val hasRight = rect.col < plan.cols - 1
                val hasBottom = rect.row < plan.rows - 1

                for (outY in yStart until yEnd) {
                    val localY = outY - tileTop
                    val bandRowOffset = (outY - bandTop) * outW
                    for (localX in 0 until rect.targetWidth) {
                        val outX = rect.targetX + localX
                        if (outX !in 0 until outW) continue

                        val w = featherMask.weightAt(
                            x = localX,
                            y = localY,
                            tileWidth = rect.targetWidth,
                            tileHeight = rect.targetHeight,
                            overlapPx = featherPx,
                            curve = plan.config.featherCurve,
                            hasLeftNeighbor = hasLeft,
                            hasTopNeighbor = hasTop,
                            hasRightNeighbor = hasRight,
                            hasBottomNeighbor = hasBottom,
                        )

                        val srcIdx = PixelOps.offset(localX, localY, img.width)
                        val a = PixelOps.byteToInt(img.rgba[srcIdx + 3]) / 255f
                        val aw = a * w
                        val bIdx = bandRowOffset + outX

                        accR[bIdx] += PixelOps.srgbToLinear(img.rgba[srcIdx]) * aw
                        accG[bIdx] += PixelOps.srgbToLinear(img.rgba[srcIdx + 1]) * aw
                        accB[bIdx] += PixelOps.srgbToLinear(img.rgba[srcIdx + 2]) * aw
                        accA[bIdx] += aw
                        accW[bIdx] += w
                    }
                }
            }

            for (by in 0 until currentBandHeight) {
                val outY = bandTop + by
                val bandRowOffset = by * outW
                for (outX in 0 until outW) {
                    val bIdx = bandRowOffset + outX
                    val totalW = accW[bIdx]
                    if (totalW <= 1e-6f) continue
                    val outAlpha = (accA[bIdx] / totalW).coerceIn(0f, 1f)
                    val dstIdx = PixelOps.offset(outX, outY, outW)
                    if (outAlpha <= 1e-6f) {
                        outputBytes[dstIdx + 3] = 0
                        continue
                    }
                    val invA = 1f / accA[bIdx]
                    outputBytes[dstIdx] = PixelOps.linearToSrgb(accR[bIdx] * invA)
                    outputBytes[dstIdx + 1] = PixelOps.linearToSrgb(accG[bIdx] * invA)
                    outputBytes[dstIdx + 2] = PixelOps.linearToSrgb(accB[bIdx] * invA)
                    outputBytes[dstIdx + 3] = PixelOps.clampByte(outAlpha)
                }
            }

            activeTiles.entries.removeAll { it.value.rect.targetY + it.value.rect.targetHeight <= bandBottom }
            bandTop = bandBottom
            if (bandTop < outH) yield()
        }

        return RawPixelImage(width = outW, height = outH, rgba = outputBytes, hasAlpha = hasAlpha)
    }

    private fun cropAndAlignTile(raw: RawPixelImage, tile: TileRect, scale: Double): RawPixelImage {
        val expectedPaddedW = if (tile.requestWidth > 0) {
            tile.requestWidth
        } else {
            (tile.paddedWidth * scale).roundToInt().coerceAtLeast(1)
        }
        val expectedPaddedH = if (tile.requestHeight > 0) {
            tile.requestHeight
        } else {
            (tile.paddedHeight * scale).roundToInt().coerceAtLeast(1)
        }
        val hasPadding = tile.padLeft > 0 || tile.padTop > 0 || tile.padRight > 0 || tile.padBottom > 0

        val cropped = if (raw.width == expectedPaddedW && raw.height == expectedPaddedH && hasPadding) {
            val ratioX = raw.width.toDouble() / tile.paddedWidth.coerceAtLeast(1).toDouble()
            val ratioY = raw.height.toDouble() / tile.paddedHeight.coerceAtLeast(1).toDouble()
            val rawContentW = (tile.srcWidth * ratioX).roundToInt().coerceIn(1, raw.width)
            val rawContentH = (tile.srcHeight * ratioY).roundToInt().coerceIn(1, raw.height)
            // When AI Horde returns the requested output size directly (i2i), crop directly to target dimensions without resampling.
            val directCropMatch = abs(rawContentW - tile.targetWidth) <= 1 &&
                abs(rawContentH - tile.targetHeight) <= 1 &&
                tile.targetWidth <= raw.width &&
                tile.targetHeight <= raw.height
            val cropW = if (directCropMatch) tile.targetWidth else rawContentW
            val cropH = if (directCropMatch) tile.targetHeight else rawContentH
            val cropX = (tile.padLeft * ratioX).roundToInt().coerceIn(0, (raw.width - cropW).coerceAtLeast(0))
            val cropY = (tile.padTop * ratioY).roundToInt().coerceIn(0, (raw.height - cropH).coerceAtLeast(0))
            cropRegion(
                source = raw,
                x = cropX,
                y = cropY,
                width = cropW,
                height = cropH,
            )
        } else {
            raw
        }

        return if (cropped.width == tile.targetWidth && cropped.height == tile.targetHeight) {
            cropped
        } else {
            resizer.resize(cropped, tile.targetWidth, tile.targetHeight)
        }
    }

    private fun cropRegion(source: RawPixelImage, x: Int, y: Int, width: Int, height: Int): RawPixelImage {
        require(width > 0 && height > 0 && source.width > 0 && source.height > 0) {
            "Crop source (${source.width}x${source.height}) and region (${width}x${height}) must be positive."
        }
        val out = ByteArray(width * height * 4)
        for (row in 0 until height) {
            val srcY = (y + row).coerceIn(0, source.height - 1)
            val srcOffset = PixelOps.offset(x.coerceIn(0, source.width - 1), srcY, source.width)
            val dstOffset = row * width * 4
            val copyBytes = min(width, source.width - x.coerceIn(0, source.width - 1)) * 4
            if (copyBytes > 0) {
                source.rgba.copyInto(out, dstOffset, srcOffset, srcOffset + copyBytes)
            }
        }
        return RawPixelImage(width = width, height = height, rgba = out, hasAlpha = source.hasAlpha)
    }

    private class PreparedTile(val rect: TileRect, val image: RawPixelImage)

    companion object {
        const val DEFAULT_BAND_HEIGHT_PX = 256
    }
}

/**
 * Renders a diagnostic coverage map visualizing single-tile interiors (green), 2-tile
 * overlap seams (amber), and 3+/4-tile corner intersections (red).
 */
class DefaultSeamHeatmapRenderer : SeamHeatmapRenderer {
    override fun render(plan: TilePlan): RawPixelImage {
        val w = plan.outputWidth
        val h = plan.outputHeight
        val counts = IntArray(w * h)
        for (tile in plan.tiles) {
            val yEnd = min(tile.targetY + tile.targetHeight, h)
            val xEnd = min(tile.targetX + tile.targetWidth, w)
            for (y in max(0, tile.targetY) until yEnd) {
                val rowOff = y * w
                for (x in max(0, tile.targetX) until xEnd) {
                    counts[rowOff + x]++
                }
            }
        }

        val rgba = ByteArray(w * h * 4)
        for (i in counts.indices) {
            val o = i * 4
            when (counts[i]) {
                0 -> {
                    // Transparent unmapped pixel (should not occur for valid plans).
                }
                1 -> {
                    rgba[o] = 0x22.toByte()
                    rgba[o + 1] = 0xC5.toByte()
                    rgba[o + 2] = 0x5E.toByte()
                    rgba[o + 3] = 0x90.toByte()
                }
                2 -> {
                    rgba[o] = 0xF5.toByte()
                    rgba[o + 1] = 0x9E.toByte()
                    rgba[o + 2] = 0x0B.toByte()
                    rgba[o + 3] = 0xC0.toByte()
                }
                else -> {
                    rgba[o] = 0xEF.toByte()
                    rgba[o + 1] = 0x44.toByte()
                    rgba[o + 2] = 0x44.toByte()
                    rgba[o + 3] = 0xE0.toByte()
                }
            }
        }
        return RawPixelImage(width = w, height = h, rgba = rgba, hasAlpha = true)
    }
}

/**
 * Generates a deterministic procedural synthetic test pattern with smooth gradients,
 * sharp diagonal/grid hairlines, a corner checkerboard, and a transparent alpha badge.
 */
class DefaultSyntheticSampleGenerator : SyntheticSampleGenerator {
    override fun generate(width: Int, height: Int): RawPixelImage {
        require(width > 0 && height > 0) { "Sample dimensions must be positive" }
        val rgba = ByteArray(width * height * 4)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val outerR = min(width, height) * 0.24f
        val innerR = outerR * 0.58f

        for (y in 0 until height) {
            val ny = y.toFloat() / max(1, height - 1)
            for (x in 0 until width) {
                val nx = x.toFloat() / max(1, width - 1)
                val idx = PixelOps.offset(x, y, width)

                // Base darkroom teal/indigo gradient
                var r = (24 + nx * 190).toInt()
                var g = (38 + ny * 175).toInt()
                var b = (62 + (1f - nx) * 160).toInt()
                var a = 255

                // Corner checkerboard for resolution & edge-padding inspection
                if (x < width / 5 && y < height / 4) {
                    val checker = ((x / 16) + (y / 16)) % 2 == 0
                    val v = if (checker) 235 else 25
                    r = v
                    g = v
                    b = v
                }

                // Crisp grid & diagonal lines for seam visibility
                if (x % 64 == 0 || y % 64 == 0 || abs((x - y) % 128) <= 1) {
                    r = min(255, r + 45)
                    g = min(255, g + 55)
                    b = min(255, b + 55)
                }

                // Centered alpha cutout ring for premultiplied-alpha & RGB-strip tests
                val dx = x - cx
                val dy = y - cy
                val dist = sqrt(dx * dx + dy * dy)
                if (dist < innerR) {
                    // Hidden saturated RGB inside transparent center to exercise stripHiddenRgb().
                    r = 255
                    g = 0
                    b = 255
                    a = 0
                } else if (dist < outerR) {
                    val ringT = (dist - innerR) / (outerR - innerR)
                    r = (45 + ringT * 100).toInt()
                    g = (212 - ringT * 40).toInt()
                    b = (191 - ringT * 30).toInt()
                    a = (ringT * 255f).toInt().coerceIn(0, 255)
                }

                rgba[idx] = PixelOps.clampIntToByte(r)
                rgba[idx + 1] = PixelOps.clampIntToByte(g)
                rgba[idx + 2] = PixelOps.clampIntToByte(b)
                rgba[idx + 3] = PixelOps.clampIntToByte(a)
            }
        }
        return RawPixelImage(width = width, height = height, rgba = rgba, hasAlpha = true)
    }
}
