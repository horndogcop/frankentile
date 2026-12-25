// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.imaging

import net.hordeslop.frankentile.core.model.ColorMatchMode
import net.hordeslop.frankentile.core.model.EdgePaddingMode
import net.hordeslop.frankentile.core.model.FeatherCurve
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.platform.RawPixelImage

/**
 * Pure-Kotlin imaging contracts scheduled for full implementation in Stage 2.
 * EXIF orientation normalization is intentionally handled solely in :core-platform.
 */
interface TilePlanner {
    fun plan(
        sourceWidth: Int,
        sourceHeight: Int,
        config: TileConfig,
        mode: UpscaleModeConfig,
    ): TilePlan
}

interface TransparentPixelStripper {
    /** Zeroes RGB channels wherever alpha == 0 to avoid lossy WebP color bleed on upload. */
    fun stripHiddenRgb(image: RawPixelImage): RawPixelImage
}

interface EdgePadder {
    fun extractAndPad(source: RawPixelImage, tile: TileRect, mode: EdgePaddingMode): RawPixelImage
}

interface ImageResizer {
    fun resize(source: RawPixelImage, targetWidth: Int, targetHeight: Int): RawPixelImage
}

interface ColorMatcher {
    /** Anchors overlap color matching to the original source image to prevent neighbor-chain drift. */
    fun matchToSource(
        tile: RawPixelImage,
        sourceReference: RawPixelImage,
        mode: ColorMatchMode,
        clampStrength: Float,
    ): RawPixelImage
}

interface FeatherMask {
    fun weightAt(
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
    ): Float
}

interface StreamingStitcher {
    suspend fun stitch(
        plan: TilePlan,
        tileProvider: suspend (TileRect) -> RawPixelImage,
        sourceReference: RawPixelImage? = null,
    ): RawPixelImage
}

interface SeamHeatmapRenderer {
    fun render(plan: TilePlan): RawPixelImage
}

interface SyntheticSampleGenerator {
    fun generate(width: Int = 1024, height: Int = 768): RawPixelImage
}
