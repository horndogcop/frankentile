// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.imaging

import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.EdgePaddingMode
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.platform.RawPixelImage
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computes non-empty overlapping tiles covering the full source image while enforcing
 * mode-specific AI Horde v2 input/output ceilings (verified against Haidra-Org/ai-horde).
 */
class DefaultTilePlanner : TilePlanner {
    override fun plan(
        sourceWidth: Int,
        sourceHeight: Int,
        config: TileConfig,
        mode: UpscaleModeConfig,
    ): TilePlan {
        require(sourceWidth > 0 && sourceHeight > 0) {
            "Source dimensions must be positive, got ${sourceWidth}x$sourceHeight"
        }

        val scale = mode.scaleFactor
        validateModeLimits(config.tileSize, scale, mode)

        val xSpans = partitionAxis(sourceWidth, config.tileSize, config.overlap)
        val ySpans = partitionAxis(sourceHeight, config.tileSize, config.overlap)
        val cols = xSpans.size
        val rows = ySpans.size

        val outputWidth = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
        val outputHeight = (sourceHeight * scale).roundToInt().coerceAtLeast(1)

        val tiles = ArrayList<TileRect>(cols * rows)
        for (row in 0 until rows) {
            val ySpan = ySpans[row]
            val targetY = (ySpan.start * scale).roundToInt().coerceIn(0, (outputHeight - 1).coerceAtLeast(0))
            val targetBottom = if (row == rows - 1) {
                outputHeight
            } else {
                ((ySpan.start + ySpan.size) * scale).roundToInt().coerceIn(targetY + 1, outputHeight)
            }
            val targetHeight = (targetBottom - targetY).coerceAtLeast(1)

            val reqOutH: Int
            val paddedH: Int
            when (mode) {
                is UpscaleModeConfig.Img2Img -> {
                    reqOutH = PixelOps.ceilToMultiple(targetHeight, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
                    paddedH = max(ySpan.size, (reqOutH / scale).roundToInt())
                    require(paddedH <= AppSettings.MAX_I2I_INPUT_DIMENSION) {
                        "Padded i2i tile input height ($paddedH) exceeds AI Horde limit (${AppSettings.MAX_I2I_INPUT_DIMENSION}). Reduce tile size slightly."
                    }
                    require(reqOutH <= AppSettings.MAX_I2I_OUTPUT_DIMENSION) {
                        "Requested i2i output height ($reqOutH) exceeds AI Horde limit (${AppSettings.MAX_I2I_OUTPUT_DIMENSION})."
                    }
                }

                is UpscaleModeConfig.Alchemist -> {
                    paddedH = PixelOps.ceilToMultiple(ySpan.size, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
                    reqOutH = paddedH * mode.upscaler.scaleFactor
                }
            }
            val padBottom = (paddedH - ySpan.size).coerceAtLeast(0)

            for (col in 0 until cols) {
                val xSpan = xSpans[col]
                val targetX = (xSpan.start * scale).roundToInt().coerceIn(0, (outputWidth - 1).coerceAtLeast(0))
                val targetRight = if (col == cols - 1) {
                    outputWidth
                } else {
                    ((xSpan.start + xSpan.size) * scale).roundToInt().coerceIn(targetX + 1, outputWidth)
                }
                val targetWidth = (targetRight - targetX).coerceAtLeast(1)

                val reqOutW: Int
                val paddedW: Int
                when (mode) {
                    is UpscaleModeConfig.Img2Img -> {
                        reqOutW = PixelOps.ceilToMultiple(targetWidth, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
                        paddedW = max(xSpan.size, (reqOutW / scale).roundToInt())
                        require(paddedW <= AppSettings.MAX_I2I_INPUT_DIMENSION) {
                            "Padded i2i tile input width ($paddedW) exceeds AI Horde limit (${AppSettings.MAX_I2I_INPUT_DIMENSION}). Reduce tile size slightly."
                        }
                        require(reqOutW <= AppSettings.MAX_I2I_OUTPUT_DIMENSION) {
                            "Requested i2i output width ($reqOutW) exceeds AI Horde limit (${AppSettings.MAX_I2I_OUTPUT_DIMENSION})."
                        }
                    }

                    is UpscaleModeConfig.Alchemist -> {
                        paddedW = PixelOps.ceilToMultiple(xSpan.size, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
                        reqOutW = paddedW * mode.upscaler.scaleFactor
                    }
                }
                val padRight = (paddedW - xSpan.size).coerceAtLeast(0)

                tiles.add(
                    TileRect(
                        id = TileId("r${row}_c$col"),
                        col = col,
                        row = row,
                        srcX = xSpan.start,
                        srcY = ySpan.start,
                        srcWidth = xSpan.size,
                        srcHeight = ySpan.size,
                        padLeft = 0,
                        padTop = 0,
                        padRight = padRight,
                        padBottom = padBottom,
                        targetX = targetX,
                        targetY = targetY,
                        targetWidth = targetWidth,
                        targetHeight = targetHeight,
                        requestWidth = reqOutW,
                        requestHeight = reqOutH,
                    ),
                )
            }
        }

        return TilePlan(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            outputWidth = outputWidth,
            outputHeight = outputHeight,
            cols = cols,
            rows = rows,
            config = config.copy(scaleFactor = scale),
            tiles = tiles,
        )
    }

    private fun validateModeLimits(tileSize: Int, scale: Double, mode: UpscaleModeConfig) {
        when (mode) {
            is UpscaleModeConfig.Img2Img -> {
                require(tileSize <= AppSettings.MAX_I2I_INPUT_DIMENSION) {
                    "i2i tile input size ($tileSize) exceeds AI Horde limit (${AppSettings.MAX_I2I_INPUT_DIMENSION})."
                }
                val outDim = PixelOps.ceilToMultiple((tileSize * scale).roundToInt().coerceAtLeast(1), MULTIPLE_OF_64)
                require(outDim <= AppSettings.MAX_I2I_OUTPUT_DIMENSION) {
                    "i2i output tile size ($outDim) exceeds AI Horde limit (${AppSettings.MAX_I2I_OUTPUT_DIMENSION})."
                }
            }

            is UpscaleModeConfig.Alchemist -> {
                val tilePixels = tileSize.toLong() * tileSize.toLong()
                require(tilePixels <= AppSettings.MAX_ALCHEMIST_PIXELS) {
                    "Alchemist tile pixel count ($tilePixels) exceeds limit (${AppSettings.MAX_ALCHEMIST_PIXELS})."
                }
                val serverTilesPerSide = PixelOps.ceilDiv(tileSize, ALCHEMIST_SERVER_TILE_SIZE)
                val serverTiles = serverTilesPerSide * serverTilesPerSide
                require(serverTiles <= AppSettings.MAX_ALCHEMIST_SERVER_TILES) {
                    "Alchemist tile requires $serverTiles server tiles (max ${AppSettings.MAX_ALCHEMIST_SERVER_TILES})."
                }
            }
        }
    }

    private data class AxisSpan(val start: Int, val size: Int)

    /**
     * Distributes [dimension] across the minimum number of tiles (<= [maxTileSize]) so all
     * tiles are evenly sized (max 1 px difference) and every adjacent pair shares the exact
     * configured [overlap].
     */
    private fun partitionAxis(dimension: Int, maxTileSize: Int, overlap: Int): List<AxisSpan> {
        if (dimension <= maxTileSize) return listOf(AxisSpan(start = 0, size = dimension))
        val stride = maxTileSize - overlap
        val count = PixelOps.ceilDiv(dimension - maxTileSize, stride) + 1
        val totalSpan = dimension + (count - 1) * overlap
        val baseSize = totalSpan / count
        val remainder = totalSpan % count

        val spans = ArrayList<AxisSpan>(count)
        var start = 0
        for (i in 0 until count) {
            val size = baseSize + if (i < remainder) 1 else 0
            spans.add(AxisSpan(start = start, size = size))
            start += size - overlap
        }
        return spans
    }

    private companion object {
        const val MULTIPLE_OF_64 = 64
        const val ALCHEMIST_SERVER_TILE_SIZE = 512
    }
}

/**
 * Zeroes RGB channels wherever alpha == 0 to avoid hidden color bleed when AI Horde
 * re-encodes uploaded source images to lossy WebP (quality=50) in R2.
 */
class DefaultTransparentPixelStripper : TransparentPixelStripper {
    override fun stripHiddenRgb(image: RawPixelImage): RawPixelImage {
        if (!image.hasAlpha) return image
        val out = image.rgba.copyOf()
        var i = 0
        while (i < out.size) {
            if (PixelOps.byteToInt(out[i + 3]) == 0) {
                out[i] = 0
                out[i + 1] = 0
                out[i + 2] = 0
            }
            i += 4
        }
        return image.copy(rgba = out)
    }
}

/**
 * Extracts a tile rectangle from the source image and fills padding margins according
 * to the selected [EdgePaddingMode].
 */
class DefaultEdgePadder : EdgePadder {
    override fun extractAndPad(
        source: RawPixelImage,
        tile: TileRect,
        mode: EdgePaddingMode,
    ): RawPixelImage {
        val outW = tile.paddedWidth
        val outH = tile.paddedHeight
        val out = ByteArray(outW * outH * 4)

        for (y in 0 until outH) {
            val rawSrcY = tile.srcY + y - tile.padTop
            for (x in 0 until outW) {
                val rawSrcX = tile.srcX + x - tile.padLeft
                val dstIdx = PixelOps.offset(x, y, outW)

                val inBounds = rawSrcX in 0 until source.width && rawSrcY in 0 until source.height
                if (!inBounds && mode == EdgePaddingMode.ZERO_TRANSPARENT) {
                    // ByteArray is zero-initialized (transparent black).
                    continue
                }

                val sx = when (mode) {
                    EdgePaddingMode.MIRROR_REFLECT -> PixelOps.mirrorIndex(rawSrcX, source.width)
                    EdgePaddingMode.CLAMP_EDGE,
                    EdgePaddingMode.ZERO_TRANSPARENT,
                    -> rawSrcX.coerceIn(0, source.width - 1)
                }
                val sy = when (mode) {
                    EdgePaddingMode.MIRROR_REFLECT -> PixelOps.mirrorIndex(rawSrcY, source.height)
                    EdgePaddingMode.CLAMP_EDGE,
                    EdgePaddingMode.ZERO_TRANSPARENT,
                    -> rawSrcY.coerceIn(0, source.height - 1)
                }

                val srcIdx = PixelOps.offset(sx, sy, source.width)
                out[dstIdx] = source.rgba[srcIdx]
                out[dstIdx + 1] = source.rgba[srcIdx + 1]
                out[dstIdx + 2] = source.rgba[srcIdx + 2]
                out[dstIdx + 3] = source.rgba[srcIdx + 3]
            }
        }

        val hasAlpha = source.hasAlpha || (
            mode == EdgePaddingMode.ZERO_TRANSPARENT &&
                (tile.padLeft > 0 || tile.padTop > 0 || tile.padRight > 0 || tile.padBottom > 0)
            )
        return RawPixelImage(width = outW, height = outH, rgba = out, hasAlpha = hasAlpha)
    }
}

/**
 * Bilinear resizer operating in premultiplied linear RGB to avoid dark edge halos
 * around semi-transparent pixels and preserve tonal accuracy across scales.
 */
class DefaultImageResizer : ImageResizer {
    override fun resize(source: RawPixelImage, targetWidth: Int, targetHeight: Int): RawPixelImage {
        require(targetWidth > 0 && targetHeight > 0) {
            "Target dimensions must be positive, got ${targetWidth}x$targetHeight"
        }
        if (source.width == targetWidth && source.height == targetHeight) {
            return source.copy(rgba = source.rgba.copyOf())
        }

        val out = ByteArray(targetWidth * targetHeight * 4)
        val scaleX = source.width.toDouble() / targetWidth.toDouble()
        val scaleY = source.height.toDouble() / targetHeight.toDouble()

        for (y in 0 until targetHeight) {
            val srcY = ((y + 0.5) * scaleY - 0.5).coerceIn(0.0, (source.height - 1).toDouble())
            val y0 = floor(srcY).toInt()
            val y1 = min(y0 + 1, source.height - 1)
            val fy = (srcY - y0).toFloat()

            for (x in 0 until targetWidth) {
                val srcX = ((x + 0.5) * scaleX - 0.5).coerceIn(0.0, (source.width - 1).toDouble())
                val x0 = floor(srcX).toInt()
                val x1 = min(x0 + 1, source.width - 1)
                val fx = (srcX - x0).toFloat()

                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val i00 = PixelOps.offset(x0, y0, source.width)
                val i10 = PixelOps.offset(x1, y0, source.width)
                val i01 = PixelOps.offset(x0, y1, source.width)
                val i11 = PixelOps.offset(x1, y1, source.width)

                val a00 = PixelOps.byteToInt(source.rgba[i00 + 3]) / 255f
                val a10 = PixelOps.byteToInt(source.rgba[i10 + 3]) / 255f
                val a01 = PixelOps.byteToInt(source.rgba[i01 + 3]) / 255f
                val a11 = PixelOps.byteToInt(source.rgba[i11 + 3]) / 255f

                val a = a00 * w00 + a10 * w10 + a01 * w01 + a11 * w11
                val dstIdx = PixelOps.offset(x, y, targetWidth)
                if (a <= 1e-6f) {
                    continue
                }

                val rPremul = PixelOps.srgbToLinear(source.rgba[i00]) * a00 * w00 +
                    PixelOps.srgbToLinear(source.rgba[i10]) * a10 * w10 +
                    PixelOps.srgbToLinear(source.rgba[i01]) * a01 * w01 +
                    PixelOps.srgbToLinear(source.rgba[i11]) * a11 * w11
                val gPremul = PixelOps.srgbToLinear(source.rgba[i00 + 1]) * a00 * w00 +
                    PixelOps.srgbToLinear(source.rgba[i10 + 1]) * a10 * w10 +
                    PixelOps.srgbToLinear(source.rgba[i01 + 1]) * a01 * w01 +
                    PixelOps.srgbToLinear(source.rgba[i11 + 1]) * a11 * w11
                val bPremul = PixelOps.srgbToLinear(source.rgba[i00 + 2]) * a00 * w00 +
                    PixelOps.srgbToLinear(source.rgba[i10 + 2]) * a10 * w10 +
                    PixelOps.srgbToLinear(source.rgba[i01 + 2]) * a01 * w01 +
                    PixelOps.srgbToLinear(source.rgba[i11 + 2]) * a11 * w11

                out[dstIdx] = PixelOps.linearToSrgb(rPremul / a)
                out[dstIdx + 1] = PixelOps.linearToSrgb(gPremul / a)
                out[dstIdx + 2] = PixelOps.linearToSrgb(bPremul / a)
                out[dstIdx + 3] = PixelOps.clampByte(a)
            }
        }

        return RawPixelImage(
            width = targetWidth,
            height = targetHeight,
            rgba = out,
            hasAlpha = source.hasAlpha,
        )
    }
}
