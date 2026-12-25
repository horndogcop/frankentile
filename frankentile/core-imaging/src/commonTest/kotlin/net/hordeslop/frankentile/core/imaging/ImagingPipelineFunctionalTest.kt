// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.imaging

import kotlinx.coroutines.test.runTest
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.ColorMatchMode
import net.hordeslop.frankentile.core.model.EdgePaddingMode
import net.hordeslop.frankentile.core.model.FeatherCurve
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.core.testing.PixelAssertions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ImagingPipelineFunctionalTest {
    private val planner = DefaultTilePlanner()
    private val stripper = DefaultTransparentPixelStripper()
    private val padder = DefaultEdgePadder()
    private val resizer = DefaultImageResizer()
    private val featherMask = DefaultFeatherMask()
    private val heatmap = DefaultSeamHeatmapRenderer()
    private val sampleGenerator = DefaultSyntheticSampleGenerator()

    @Test
    fun fullAlchemistPipeline_sliceStripPadUpscaleBlendStitch_preservesContentAndTransparency() = runTest {
        val sample = sampleGenerator.generate(width = 128, height = 112)
        val stripped = stripper.stripHiddenRgb(sample)

        // Confirm hidden magenta RGB inside the transparent center is zeroed before upload.
        val centerPixel = PixelAssertions.pixelAt(stripped, x = 64, y = 56)
        assertEquals(0, centerPixel[3], "Center pixel should be fully transparent")
        assertEquals(0, centerPixel[0], "Transparent pixel R channel must be stripped")
        assertEquals(0, centerPixel[1], "Transparent pixel G channel must be stripped")
        assertEquals(0, centerPixel[2], "Transparent pixel B channel must be stripped")

        val mode = UpscaleModeConfig.Alchemist(upscaler = AlchemistUpscaler.REAL_ESRGAN_X2_PLUS)
        val config = TileConfig(
            tileSize = 64,
            overlap = 16,
            scaleFactor = 2.0,
            edgePaddingMode = EdgePaddingMode.MIRROR_REFLECT,
            featherCurve = FeatherCurve.COSINE,
            featherWidthPx = 16,
            colorMatchMode = ColorMatchMode.LINEAR_GAIN_OFFSET,
        )
        val plan = planner.plan(stripped.width, stripped.height, config, mode)
        assertEquals(256, plan.outputWidth)
        assertEquals(224, plan.outputHeight)
        assertTrue(plan.totalTiles >= 4)

        // Use a small non-aligned row band (37px) to force multi-band streaming across tile seams.
        val stitcher = DefaultStreamingStitcher(bandHeightPx = 37)
        val stitched = stitcher.stitch(
            plan = plan,
            sourceReference = stripped,
            tileProvider = { tile ->
                val padded = padder.extractAndPad(stripped, tile, config.edgePaddingMode)
                resizer.resize(padded, padded.width * 2, padded.height * 2)
            },
        )

        assertEquals(256, stitched.width)
        assertEquals(224, stitched.height)
        assertTrue(stitched.hasAlpha)

        val directUpscale = resizer.resize(stripped, 256, 224)
        val meanDelta = PixelAssertions.meanAbsoluteDelta(stitched, directUpscale)
        assertTrue(
            meanDelta < 4.0,
            "Expected stitched pipeline output to closely match direct 2x resize, got meanDelta=$meanDelta",
        )

        val stitchedCenter = PixelAssertions.pixelAt(stitched, x = 128, y = 112)
        assertEquals(0, stitchedCenter[3])
        assertEquals(0, stitchedCenter[0])
    }

    @Test
    fun i2iPipeline_enforcesModeLimitsAndCorrectsDriftedTilesAgainstSource() = runTest {
        val i2i4x = UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 4.0)
        assertFailsWith<IllegalArgumentException> {
            planner.plan(
                sourceWidth = 2048,
                sourceHeight = 2048,
                config = TileConfig(tileSize = 2048, overlap = 0, scaleFactor = 4.0),
                mode = i2i4x,
            )
        }
        val accepted4x = planner.plan(
            sourceWidth = 1024,
            sourceHeight = 1024,
            config = TileConfig(tileSize = 1024, overlap = 0, scaleFactor = 4.0),
            mode = i2i4x,
        )
        assertEquals(4096, accepted4x.outputWidth)
        assertEquals(4096, accepted4x.tiles.single().requestWidth)

        // Build a uniform flat source and simulate brightness drift per tile.
        val source = RawPixelImage(
            width = 100,
            height = 100,
            rgba = ByteArray(100 * 100 * 4) { idx ->
                when (idx % 4) {
                    0 -> 120.toByte()
                    1 -> 130.toByte()
                    2 -> 140.toByte()
                    else -> 255.toByte()
                }
            },
            hasAlpha = false,
        )
        val config = TileConfig(
            tileSize = 64,
            overlap = 16,
            scaleFactor = 1.0,
            colorMatchMode = ColorMatchMode.LINEAR_GAIN_OFFSET,
            colorMatchClamp = 0.35f,
        )
        val plan = planner.plan(source.width, source.height, config, UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 1.0))

        val driftedProvider: suspend (net.hordeslop.frankentile.core.model.TileRect) -> RawPixelImage = { tile ->
            val extracted = padder.extractAndPad(source, tile, config.edgePaddingMode)
            val drift = (tile.col * 24) + (tile.row * 16)
            val shifted = extracted.rgba.copyOf()
            var i = 0
            while (i < shifted.size) {
                for (c in 0 until 3) {
                    shifted[i + c] = ((shifted[i + c].toInt() and 0xFF) + drift).coerceIn(0, 255).toByte()
                }
                i += 4
            }
            extracted.copy(rgba = shifted)
        }

        val unmatched = DefaultStreamingStitcher(bandHeightPx = 32).stitch(
            plan = plan.copy(config = config.copy(colorMatchMode = ColorMatchMode.NONE)),
            tileProvider = driftedProvider,
            sourceReference = null,
        )
        val matched = DefaultStreamingStitcher(bandHeightPx = 32).stitch(
            plan = plan,
            tileProvider = driftedProvider,
            sourceReference = source,
        )

        val unmatchedError = PixelAssertions.meanAbsoluteDelta(unmatched, source)
        val matchedError = PixelAssertions.meanAbsoluteDelta(matched, source)
        assertTrue(
            matchedError < unmatchedError,
            "Source-anchored color matching should reduce drift error ($matchedError vs $unmatchedError)",
        )
        assertTrue(matchedError < 5.0, "Matched flat image should stay close to source, got $matchedError")
    }

    @Test
    fun edgePadding_mirrorClampAndZeroTransparent_handleOutOfBoundsCorrectly() {
        val width = 70
        val height = 50
        val rgba = ByteArray(width * height * 4)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val o = (y * width + x) * 4
                rgba[o] = (x * 3).coerceAtMost(255).toByte()
                rgba[o + 1] = (y * 4).coerceAtMost(255).toByte()
                rgba[o + 2] = 100.toByte()
                rgba[o + 3] = 255.toByte()
            }
        }
        val source = RawPixelImage(width, height, rgba, hasAlpha = false)
        val plan = planner.plan(
            width,
            height,
            TileConfig(tileSize = 128, overlap = 0, scaleFactor = 1.0),
            UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 1.0),
        )
        val tile = plan.tiles.single()
        assertEquals(128, tile.paddedWidth)
        assertEquals(64, tile.paddedHeight)

        val mirrored = padder.extractAndPad(source, tile, EdgePaddingMode.MIRROR_REFLECT)
        assertEquals(PixelAssertions.pixelAt(source, 69, 10).toList(), PixelAssertions.pixelAt(mirrored, 70, 10).toList())
        assertEquals(PixelAssertions.pixelAt(source, 68, 10).toList(), PixelAssertions.pixelAt(mirrored, 71, 10).toList())

        val clamped = padder.extractAndPad(source, tile, EdgePaddingMode.CLAMP_EDGE)
        assertEquals(PixelAssertions.pixelAt(source, 69, 10).toList(), PixelAssertions.pixelAt(clamped, 75, 10).toList())

        val zeroed = padder.extractAndPad(source, tile, EdgePaddingMode.ZERO_TRANSPARENT)
        assertEquals(listOf(0, 0, 0, 0), PixelAssertions.pixelAt(zeroed, 75, 10).toList())
        assertTrue(zeroed.hasAlpha)
    }

    @Test
    fun seamHeatmap_marksInteriorTwoTileAndFourTileOverlaps() {
        val plan = planner.plan(
            sourceWidth = 100,
            sourceHeight = 100,
            config = TileConfig(tileSize = 64, overlap = 16, scaleFactor = 1.0),
            mode = UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 1.0),
        )
        val map = heatmap.render(plan)
        val interior = PixelAssertions.pixelAt(map, 10, 10)
        val edgeOverlap = PixelAssertions.pixelAt(map, 50, 10)
        val cornerOverlap = PixelAssertions.pixelAt(map, 50, 50)

        assertEquals(listOf(0x22, 0xC5, 0x5E, 0x90), interior.toList())
        assertEquals(listOf(0xF5, 0x9E, 0x0B, 0xC0), edgeOverlap.toList())
        assertEquals(listOf(0xEF, 0x44, 0x44, 0xE0), cornerOverlap.toList())
    }

    @Test
    fun featherMask_andAlchemistCeiling_behaveAsSpecified() {
        for (curve in FeatherCurve.entries) {
            val exterior = featherMask.weightAt(
                x = 0,
                y = 0,
                tileWidth = 64,
                tileHeight = 64,
                overlapPx = 16,
                curve = curve,
                hasLeftNeighbor = false,
                hasTopNeighbor = false,
                hasRightNeighbor = true,
                hasBottomNeighbor = true,
            )
            assertEquals(1f, exterior)

            val edge = featherMask.weightAt(
                x = 0,
                y = 32,
                tileWidth = 64,
                tileHeight = 64,
                overlapPx = 16,
                curve = curve,
                hasLeftNeighbor = true,
                hasTopNeighbor = false,
                hasRightNeighbor = false,
                hasBottomNeighbor = false,
            )
            val mid = featherMask.weightAt(
                x = 8,
                y = 32,
                tileWidth = 64,
                tileHeight = 64,
                overlapPx = 16,
                curve = curve,
                hasLeftNeighbor = true,
                hasTopNeighbor = false,
                hasRightNeighbor = false,
                hasBottomNeighbor = false,
            )
            assertTrue(edge > 0f && edge < mid && mid < 1f)
        }

        assertFailsWith<IllegalArgumentException> {
            planner.plan(
                sourceWidth = 3136,
                sourceHeight = 3136,
                config = TileConfig(tileSize = 3136, overlap = 0, scaleFactor = 4.0),
                mode = UpscaleModeConfig.Alchemist(),
            )
        }
    }

    @Test
    fun tilePlanner_producesEvenlySizedTilesWithEqualOverlap() {
        val samplePlan = planner.plan(
            sourceWidth = 640,
            sourceHeight = 480,
            config = TileConfig(tileSize = 512, overlap = 64, scaleFactor = 4.0),
            mode = UpscaleModeConfig.Alchemist(),
        )
        assertEquals(2, samplePlan.cols)
        assertEquals(1, samplePlan.rows)
        val left = samplePlan.tiles[0]
        val right = samplePlan.tiles[1]
        assertEquals(352, left.srcWidth)
        assertEquals(352, right.srcWidth)
        assertEquals(480, left.srcHeight)
        assertEquals(480, right.srcHeight)
        assertEquals(64, (left.srcX + left.srcWidth) - right.srcX, "Overlap must equal configured 64 px")
        assertEquals(640, right.srcX + right.srcWidth)

        val gridPlan = planner.plan(
            sourceWidth = 1000,
            sourceHeight = 750,
            config = TileConfig(tileSize = 512, overlap = 64, scaleFactor = 4.0),
            mode = UpscaleModeConfig.Alchemist(),
        )
        val widths = gridPlan.tiles.map { it.srcWidth }
        val heights = gridPlan.tiles.map { it.srcHeight }
        assertTrue(widths.max() - widths.min() <= 1, "Tile widths should differ by at most 1 px: $widths")
        assertTrue(heights.max() - heights.min() <= 1, "Tile heights should differ by at most 1 px: $heights")
        assertTrue(widths.all { it <= 512 } && heights.all { it <= 512 })
        for (row in 0 until gridPlan.rows) {
            val rowTiles = gridPlan.tiles.filter { it.row == row }.sortedBy { it.col }
            assertEquals(0, rowTiles.first().srcX)
            assertEquals(1000, rowTiles.last().srcX + rowTiles.last().srcWidth)
            for (c in 0 until rowTiles.lastIndex) {
                val overlapX = (rowTiles[c].srcX + rowTiles[c].srcWidth) - rowTiles[c + 1].srcX
                assertEquals(64, overlapX)
            }
        }
        for (col in 0 until gridPlan.cols) {
            val colTiles = gridPlan.tiles.filter { it.col == col }.sortedBy { it.row }
            assertEquals(0, colTiles.first().srcY)
            assertEquals(750, colTiles.last().srcY + colTiles.last().srcHeight)
            for (r in 0 until colTiles.lastIndex) {
                val overlapY = (colTiles[r].srcY + colTiles[r].srcHeight) - colTiles[r + 1].srcY
                assertEquals(64, overlapY)
            }
        }
    }

    @Test
    fun rowBandStress_largeMultiBandGrid_fetchesEachTileOnceAndMaintainsSmoothSeams() = runTest {
        val source = sampleGenerator.generate(width = 400, height = 300)
        val config = TileConfig(
            tileSize = 128,
            overlap = 32,
            scaleFactor = 4.0,
            edgePaddingMode = EdgePaddingMode.MIRROR_REFLECT,
            featherCurve = FeatherCurve.COSINE,
            featherWidthPx = 32,
            colorMatchMode = ColorMatchMode.LINEAR_GAIN_OFFSET,
        )
        val mode = UpscaleModeConfig.Alchemist(upscaler = AlchemistUpscaler.REAL_ESRGAN_X4_PLUS)
        val plan = planner.plan(source.width, source.height, config, mode)
        assertEquals(1600, plan.outputWidth)
        assertEquals(1200, plan.outputHeight)
        assertEquals(12, plan.totalTiles)

        val fetchCounts = LinkedHashMap<String, Int>()
        val stitcher = DefaultStreamingStitcher(bandHeightPx = 100)
        val stitched = stitcher.stitch(
            plan = plan,
            sourceReference = source,
            tileProvider = { tile ->
                fetchCounts[tile.id.value] = (fetchCounts[tile.id.value] ?: 0) + 1
                val padded = padder.extractAndPad(source, tile, config.edgePaddingMode)
                resizer.resize(padded, padded.width * 4, padded.height * 4)
            },
        )

        assertEquals(1600, stitched.width)
        assertEquals(1200, stitched.height)
        assertEquals(12, fetchCounts.size)
        assertTrue(
            fetchCounts.values.all { it == 1 },
            "Each tile must be decoded strictly once across 12 horizontal bands: $fetchCounts",
        )

        val directUpscale = resizer.resize(source, 1600, 1200)
        val meanDelta = PixelAssertions.meanAbsoluteDelta(stitched, directUpscale)
        assertTrue(
            meanDelta < 4.5,
            "Large row-band stitched output should stay close to direct 4x resize, got meanDelta=$meanDelta",
        )
    }

    @Test
    fun fractionalImg2ImgScaling_requestsExactOutputMultiplesOf64AndStitchesWithoutPostResampling() = runTest {
        assertFailsWith<IllegalArgumentException> {
            UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 0.1)
        }
        assertFailsWith<IllegalArgumentException> {
            UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 5.0)
        }
        assertFailsWith<IllegalArgumentException> {
            UpscaleModeConfig.Img2Img(inlineUpscaleFactor = Double.NaN)
        }

        val source = sampleGenerator.generate(width = 200, height = 150)
        val mode = UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 1.5)
        val config = TileConfig(
            tileSize = 128,
            overlap = 32,
            scaleFactor = 1.5,
            edgePaddingMode = EdgePaddingMode.MIRROR_REFLECT,
            featherCurve = FeatherCurve.COSINE,
            featherWidthPx = 32,
            colorMatchMode = ColorMatchMode.LINEAR_GAIN_OFFSET,
        )
        val plan = planner.plan(source.width, source.height, config, mode)
        assertEquals(300, plan.outputWidth)
        assertEquals(225, plan.outputHeight)
        assertEquals(2, plan.cols)
        assertEquals(2, plan.rows)
        plan.tiles.forEach { rect ->
            assertEquals(0, rect.requestWidth % 64, "i2i requestWidth must be multiple of 64: $rect")
            assertEquals(0, rect.requestHeight % 64, "i2i requestHeight must be multiple of 64: $rect")
            assertTrue(rect.requestWidth >= rect.targetWidth)
            assertTrue(rect.requestHeight >= rect.targetHeight)
        }

        // Verify exact fractional scaling with zero padding (512 * 1.5 = 768) requests exact 768x768.
        val exactPlan = planner.plan(512, 512, TileConfig(tileSize = 512, overlap = 0, scaleFactor = 1.5), mode)
        val exactTile = exactPlan.tiles.single()
        assertEquals(768, exactTile.targetWidth)
        assertEquals(768, exactTile.requestWidth)
        assertEquals(0, exactTile.padRight)
        assertEquals(0, exactTile.padBottom)

        // Track stitcher resizer calls: only color matching may resize reference; tile crop itself must NOT resize.
        val tileResizeCalls = mutableListOf<Pair<Int, Int>>()
        val countingResizer = object : ImageResizer {
            override fun resize(source: RawPixelImage, targetWidth: Int, targetHeight: Int): RawPixelImage {
                tileResizeCalls += targetWidth to targetHeight
                return resizer.resize(source, targetWidth, targetHeight)
            }
        }
        val stitcher = DefaultStreamingStitcher(
            colorMatcher = DefaultColorMatcher(resizer = resizer),
            resizer = countingResizer,
            bandHeightPx = 64,
        )
        val stitched = stitcher.stitch(
            plan = plan,
            sourceReference = source,
            tileProvider = { tile ->
                val padded = padder.extractAndPad(source, tile, config.edgePaddingMode)
                resizer.resize(padded, tile.requestWidth, tile.requestHeight)
            },
        )
        assertEquals(300, stitched.width)
        assertEquals(225, stitched.height)
        assertTrue(
            tileResizeCalls.isEmpty(),
            "Direct i2i outputs matching requestWidth/requestHeight must not be resampled after completion: $tileResizeCalls",
        )

        val directUpscale = resizer.resize(source, 300, 225)
        val meanDelta = PixelAssertions.meanAbsoluteDelta(stitched, directUpscale)
        assertTrue(meanDelta < 4.5, "Fractional 1.5x stitched output should match direct resize, got $meanDelta")

        // Also confirm downscaling (0.5x) works cleanly end-to-end.
        val downMode = UpscaleModeConfig.Img2Img(inlineUpscaleFactor = 0.5)
        val downPlan = planner.plan(512, 512, TileConfig(tileSize = 512, overlap = 0, scaleFactor = 0.5), downMode)
        assertEquals(256, downPlan.outputWidth)
        assertEquals(256, downPlan.tiles.single().requestWidth)
        assertEquals(0, downPlan.tiles.single().padRight)
    }

    @Test
    fun fractionalAlchemistScaling_keepsNativeRequestSizeAndResizesAfterUnpaddedCrop() = runTest {
        val source = sampleGenerator.generate(width = 100, height = 100)
        val mode = UpscaleModeConfig.Alchemist(
            upscaler = AlchemistUpscaler.REAL_ESRGAN_X4_PLUS,
            targetScaleFactor = 2.5,
        )
        val config = TileConfig(tileSize = 128, overlap = 0, scaleFactor = 2.5, colorMatchMode = ColorMatchMode.NONE)
        val plan = planner.plan(source.width, source.height, config, mode)
        val tile = plan.tiles.single()
        assertEquals(250, plan.outputWidth)
        assertEquals(250, plan.outputHeight)
        assertEquals(512, tile.requestWidth)
        assertEquals(512, tile.requestHeight)

        val stitched = DefaultStreamingStitcher().stitch(
            plan = plan,
            sourceReference = source,
            tileProvider = { rect ->
                val padded = padder.extractAndPad(source, rect, config.edgePaddingMode)
                resizer.resize(padded, padded.width * 4, padded.height * 4)
            },
        )
        assertEquals(250, stitched.width)
        assertEquals(250, stitched.height)
    }
}
