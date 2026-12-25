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
import kotlin.math.min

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

        val stride = config.stride
        val cols = axisTileCount(sourceWidth, config.tileSize, stride)
        val rows = axisTileCount(sourceHeight, config.tileSize, stride)

        val outputWidth = sourceWidth * scale
        val outputHeight = sourceHeight * scale

        val tiles = ArrayList<TileRect>(cols * rows)
        for (row in 0 until rows) {
            val srcY = tileStart(row, stride, sourceHeight, config.tileSize)
            val srcH = min(config.tileSize, sourceHeight - srcY)
            val paddedH = PixelOps.ceilToMultiple(srcH, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
            val padBottom = (paddedH - srcH).coerceAtLeast(0)

            for (col in 0 until cols) {
                val srcX = tileStart(col, stride, sourceWidth, config.tileSize)
                val srcW = min(config.tileSize, sourceWidth - srcX)
                val paddedW = PixelOps.ceilToMultiple(srcW, MULTIPLE_OF_64).coerceAtLeast(MULTIPLE_OF_64)
                val padRight = (paddedW - srcW).coerceAtLeast(0)

                tiles.add(
                    TileRect(
                        id = TileId("r${row}_c$col"),
                        col = col,
                        row = row,
                        srcX = srcX,
                        srcY = srcY,
                        srcWidth = srcW,
                        srcHeight = srcH,
                        padLeft = 0,
                        padTop = 0,
                        padRight = padRight,
                        padBottom = padBottom,
                        targetX = srcX * scale,
                        targetY = srcY * scale,
                        targetWidth = srcW * scale,
                        targetHeight = srcH * scale,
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

    private fun validateModeLimits(tileSize: Int, scale: Int, mode: UpscaleModeConfig) {
        when (mode) {
            is UpscaleModeConfig.Img2Img -> {
                require(tileSize <= AppSettings.MAX_I2I_INPUT_DIMENSION) {
                    "i2i tile input size ($tileSize) exceeds AI Horde limit (${AppSettings.MAX_I2I_INPUT_DIMENSION})."
                }
                val outDim = tileSize * scale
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

    private fun axisTileCount(dimension: Int, tileSize: Int, stride: Int): Int {
        if (dimension <= tileSize) return 1
        return PixelOps.ceilDiv(dimension - tileSize, stride) + 1
    }

    private fun tileStart(index: Int, stride: Int, dimension: Int, tileSize: Int): Int {
        if (dimension <= tileSize) return 0
        val rawStart = index * stride
        return min(rawStart, dimension - tileSize)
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
