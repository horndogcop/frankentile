// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ExportFormat
import net.hordeslop.frankentile.core.model.UploadFormat
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlatformHelpersTest {

    @Test
    fun formatDetectionExportResolutionAndSafeNaming() {
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val jpegMagic = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webpMagic = "RIFF0000WEBP".encodeToByteArray()

        assertEquals(UploadFormat.PNG, PlatformCodecHelpers.detectUploadFormat(pngMagic))
        assertEquals(UploadFormat.JPEG, PlatformCodecHelpers.detectUploadFormat(jpegMagic))
        assertEquals(UploadFormat.WEBP, PlatformCodecHelpers.detectUploadFormat(webpMagic))

        assertEquals(UploadFormat.WEBP, PlatformCodecHelpers.resolveExportFormat(ExportConfig(ExportFormat.MATCH_SOURCE), UploadFormat.WEBP))
        assertEquals(UploadFormat.PNG, PlatformCodecHelpers.resolveExportFormat(ExportConfig(ExportFormat.PNG), UploadFormat.JPEG))

        assertEquals("evil.png", PlatformCodecHelpers.sanitizeFileName("../../etc/evil.png"))
        assertEquals("my_file.jpg", PlatformCodecHelpers.sanitizeFileName("folder\\my file.jpg"))
        assertEquals("frankentile-output.png", PlatformCodecHelpers.sanitizeFileName("..."))

        val trickyKey = "job/123/../tile r0:c1.webp"
        val encoded = PlatformCodecHelpers.encodeStorageKey(trickyKey)
        assertFalse(encoded.contains('/'))
        assertFalse(encoded.contains('.'))
        assertEquals(trickyKey, PlatformCodecHelpers.decodeStorageKey(encoded))
        assertNull(PlatformCodecHelpers.decodeStorageKey("not-hex!"))

        val sample = byteArrayOf(0, 1, 2, 127, -128, -1, 42)
        assertContentEquals(sample, PlatformCodecHelpers.base64Decode(PlatformCodecHelpers.base64Encode(sample)))
    }

    @Test
    fun exifOrientationParsesJpegApp1AndRotatesPixelsCorrectly() {
        // Minimal JPEG with APP1 Exif big-endian TIFF IFD0 orientation = 6 (90 deg CW).
        val jpegWithOrientation6 = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), // SOI
            0xFF.toByte(), 0xE1.toByte(), 0x00, 0x20, // APP1 length 32
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0x00, 0x00,
            'M'.code.toByte(), 'M'.code.toByte(), // Big-endian
            0x00, 0x2A, // TIFF magic
            0x00, 0x00, 0x00, 0x08, // IFD0 offset 8
            0x00, 0x01, // 1 entry
            0x01, 0x12, // tag Orientation
            0x00, 0x03, // SHORT
            0x00, 0x00, 0x00, 0x01, // count 1
            0x00, 0x06, 0x00, 0x00, // value 6
            0xFF.toByte(), 0xD9.toByte(), // EOI
        )
        assertEquals(6, ExifOrientation.parseJpeg(jpegWithOrientation6))

        // 2x1 image: left=red, right=blue
        val src = RawPixelImage(
            width = 2,
            height = 1,
            rgba = byteArrayOf(
                255.toByte(), 0, 0, 255.toByte(),
                0, 0, 255.toByte(), 255.toByte(),
            ),
            hasAlpha = false,
        )
        val rot90 = ExifOrientation.apply(src, 6)
        assertEquals(1, rot90.width)
        assertEquals(2, rot90.height)
        assertEquals(255, rot90.rgba[0].toInt() and 0xFF) // top = red
        assertEquals(255, rot90.rgba[6].toInt() and 0xFF) // bottom = blue

        val flipH = ExifOrientation.apply(src, 2)
        assertEquals(2, flipH.width)
        assertEquals(1, flipH.height)
        assertEquals(255, flipH.rgba[2].toInt() and 0xFF) // left = blue
        assertEquals(255, flipH.rgba[4].toInt() and 0xFF) // right = red
        assertTrue(ExifOrientation.parseJpeg(byteArrayOf(1, 2, 3)) == 1)
    }
}
